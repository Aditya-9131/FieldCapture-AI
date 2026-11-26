from fastapi import APIRouter, HTTPException, status
from pydantic import BaseModel, Field
from typing import Optional, Literal
import re
import uuid

from app.models.job_record import (
    FieldValue,
    NameplateExtraction,
    DamageExtraction,
    NoteExtraction,
)
from app.database import db_manager

router = APIRouter(prefix="/extractions", tags=["Extractions"])

KNOWN_MAKES = {
    "RHEEM": "Rheem",
    "BRADFORD WHITE": "Bradford White",
    "A.O. SMITH": "A.O. Smith",
    "AO SMITH": "A.O. Smith",
    "WHIRLPOOL": "Whirlpool",
    "CARRIER": "Carrier",
    "LENNOX": "Lennox",
    "BOSCH": "Bosch",
    "GE APPLIANCES": "GE Appliances",
    "KENMORE": "Kenmore",
    "MAYTAG": "Maytag",
}


class ExtractionRequest(BaseModel):
    capture_id: Optional[str] = None
    extraction_type: Literal["nameplate", "damage", "note"]
    raw_ocr_text: Optional[str] = None
    image_quality_score: float = Field(default=1.0, ge=0.0, le=1.0)
    room: Optional[str] = None
    surface: Optional[str] = None
    visual_clues: Optional[str] = None
    estimated_sqft: Optional[float] = None
    voice_note_text: Optional[str] = None


class ExtractionResponse(BaseModel):
    extraction_id: str
    capture_id: Optional[str] = None
    extraction_type: str
    nameplate: Optional[NameplateExtraction] = None
    damage: Optional[DamageExtraction] = None
    note: Optional[NoteExtraction] = None


def _extract_nameplate(raw_ocr: str, quality: float) -> NameplateExtraction:
    upper = raw_ocr.upper()

    make_field = FieldValue(value=None, confidence=0.0, provenance="unresolved", status="UNRESOLVED")
    for key, canonical in KNOWN_MAKES.items():
        if key in upper:
            make_field = FieldValue(
                value=canonical,
                confidence=round(min(0.98, max(0.3, 0.96 * quality)), 3),
                provenance="ocr_brand_dictionary_match",
                status="EXTRACTED",
            )
            break

    model_match = re.search(r"(?:MOD(?:EL)?|M/N|MODEL NO)[.:\s]*([A-Z0-9*?.-]{4,20})", upper)
    if model_match:
        tok = model_match.group(1).strip(".")
        partial = "?" in tok or "*" in tok or len(tok) < 6
        model_field = FieldValue(
            value=tok,
            confidence=round(0.94 * quality * (0.65 if partial else 1.0), 3),
            provenance="ocr_partial_model_label" if partial else "ocr_regex_model_label",
            status="PARTIAL" if partial else "EXTRACTED",
        )
    else:
        model_field = FieldValue(value=None, confidence=0.0, provenance="unresolved", status="UNRESOLVED")

    serial_match = re.search(r"(?:SER(?:IAL)?|S/N|SERIAL NO)[.:\s]*([A-Z0-9*?]{5,20})", upper)
    if serial_match:
        tok = serial_match.group(1).strip()
        partial = "?" in tok or "*" in tok or len(tok) < 8
        serial_field = FieldValue(
            value=tok,
            confidence=round(0.95 * quality * (0.65 if partial else 1.0), 3),
            provenance="ocr_partial_serial_label" if partial else "ocr_regex_serial_label",
            status="PARTIAL" if partial else "EXTRACTED",
        )
    else:
        serial_field = FieldValue(value=None, confidence=0.0, provenance="unresolved", status="UNRESOLVED")

    date_match = re.search(r"(?:DATE|MFG(?: DATE)?|MANUFACTURED)[.:\s]*([0-9]{2}/[0-9]{4}|[0-9]{2}/[0-9]{2}|[0-9]{4})", upper)
    if date_match:
        date_field = FieldValue(
            value=date_match.group(1).strip(),
            confidence=round(0.92 * quality, 3),
            provenance="ocr_regex_date_label",
            status="EXTRACTED",
        )
    else:
        date_field = FieldValue(value=None, confidence=0.0, provenance="unresolved", status="UNRESOLVED")

    return NameplateExtraction(
        raw_ocr_text=raw_ocr,
        make=make_field,
        model=model_field,
        serial_number=serial_field,
        manufacture_date=date_field,
    )


def _extract_damage(req: ExtractionRequest) -> DamageExtraction:
    room = req.room.strip().lower() if req.room and req.room.strip() else None
    surface = req.surface.strip().lower() if req.surface and req.surface.strip() else None
    clues = (req.visual_clues or "").lower()

    dmg_type = None
    if "mold" in clues:
        dmg_type = "mold_growth"
    elif "sagging" in clues or "bulge" in clues:
        dmg_type = "sagging"
    elif "pooling" in clues or "standing" in clues:
        dmg_type = "water_pooling"
    elif "stain" in clues or "wet" in clues or "discoloration" in clues:
        dmg_type = "water_stain"

    sqft = req.estimated_sqft if (req.estimated_sqft is not None and req.estimated_sqft > 0) else None
    size_str = f"{sqft:.1f} sq ft" if sqft is not None else None

    return DamageExtraction(
        room=FieldValue(value=room, confidence=0.95 if room else 0.0, provenance="voice_command_room_token" if room else "unresolved", status="EXTRACTED" if room else "UNRESOLVED"),
        surface=FieldValue(value=surface, confidence=0.95 if surface else 0.0, provenance="voice_command_surface_token" if surface else "unresolved", status="EXTRACTED" if surface else "UNRESOLVED"),
        damage_type=FieldValue(value=dmg_type, confidence=0.90 if dmg_type else 0.0, provenance="visual_color_gradient" if dmg_type else "unresolved", status="EXTRACTED" if dmg_type else "UNRESOLVED"),
        rough_size=FieldValue(value=size_str, confidence=0.85 if size_str else 0.0, provenance="monocular_estimate" if size_str else "unresolved", status="EXTRACTED" if size_str else "UNRESOLVED"),
        estimated_sqft=sqft,
    )


def _extract_note(free_text: str) -> NoteExtraction:
    lower = free_text.lower()
    comp = "subfloor" if "subfloor" in lower else ("baseboard" if "baseboard" in lower else ("drywall" if "wall" in lower else None))
    loc = "by the cabinet" if "cabinet" in lower else ("under sink" if "sink" in lower else None)
    if "subfloor" in lower and ("soft" in lower or "spongy" in lower):
        obs, cond, rep = "soft_subfloor", "severe_structural", "FLR-002"
    elif "mold" in lower or "mildew" in lower:
        obs, cond, rep = "mold_growth", "high_containment_required", "MLD-001"
    else:
        obs, cond, rep = "general_observation", "moderate", "CLN-001"

    return NoteExtraction(
        free_text=free_text,
        location=FieldValue(value=loc, confidence=0.90 if loc else 0.0, provenance="voice_nlp" if loc else "unresolved", status="EXTRACTED" if loc else "UNRESOLVED"),
        component=FieldValue(value=comp, confidence=0.92 if comp else 0.0, provenance="voice_nlp" if comp else "unresolved", status="EXTRACTED" if comp else "UNRESOLVED"),
        observation=FieldValue(value=obs, confidence=0.90, provenance="voice_nlp", status="EXTRACTED"),
        condition=FieldValue(value=cond, confidence=0.90, provenance="voice_nlp", status="EXTRACTED"),
        repair_category=FieldValue(value=rep, confidence=0.90, provenance="deterministic_catalog", status="EXTRACTED"),
        observation_type=FieldValue(value=obs, confidence=0.90, provenance="voice_nlp", status="EXTRACTED"),
        affected_material=FieldValue(value=comp or "building_material", confidence=0.85, provenance="voice_nlp", status="EXTRACTED"),
        severity=FieldValue(value=cond, confidence=0.90, provenance="voice_nlp", status="EXTRACTED"),
        recommended_action=FieldValue(value=rep, confidence=0.90, provenance="deterministic_catalog", status="EXTRACTED"),
    )


@router.post("", response_model=ExtractionResponse, status_code=status.HTTP_201_CREATED)
async def run_extraction(req: ExtractionRequest):
    ext_id = f"EXT-{uuid.uuid4().hex[:10].upper()}"
    resp = ExtractionResponse(
        extraction_id=ext_id,
        capture_id=req.capture_id,
        extraction_type=req.extraction_type,
    )

    if req.extraction_type == "nameplate":
        if req.raw_ocr_text is None:
            raise HTTPException(status_code=422, detail="raw_ocr_text is required for nameplate extraction")
        resp.nameplate = _extract_nameplate(req.raw_ocr_text, req.image_quality_score)
    elif req.extraction_type == "damage":
        resp.damage = _extract_damage(req)
    elif req.extraction_type == "note":
        if not req.voice_note_text or not req.voice_note_text.strip():
            raise HTTPException(status_code=422, detail="voice_note_text is required for note extraction")
        resp.note = _extract_note(req.voice_note_text.strip())

    await db_manager.save_extraction(resp.model_dump())
    return resp
