"""
Deterministic Repair Line-Item Catalog & Mapping Rules.

Catalog defines 12 standardized restoration repair codes:
  DRY-001: Remove damaged drywall
  DRY-002: Replace drywall
  PNT-001: Apply primer
  PNT-002: Paint affected surface
  FLR-001: Remove damaged flooring
  FLR-002: Replace subfloor
  WTR-001: Water extraction
  WTR-002: Drying equipment
  INS-001: Replace insulation
  CLN-001: Surface cleaning
  APP-001: Disconnect & inspect appliance
  MLD-001: Mold containment & remediation

Strict Rule:
  Do NOT invent quantities or prices. If a capture lacks a verified measurement,
  set quantity=None, unit_price_usd=None, total_price_usd=None, and
  needs_human_review=True with an explicit review_reason.
"""

from typing import List, Dict, Any, Optional
from app.models.job_record import LineItem

REPAIR_CATALOG: Dict[str, Dict[str, str]] = {
    "DRY-001": {"description": "Remove damaged drywall", "unit": "sq ft"},
    "DRY-002": {"description": "Replace drywall", "unit": "sq ft"},
    "PNT-001": {"description": "Apply primer", "unit": "sq ft"},
    "PNT-002": {"description": "Paint affected surface", "unit": "sq ft"},
    "FLR-001": {"description": "Remove damaged flooring", "unit": "sq ft"},
    "FLR-002": {"description": "Replace subfloor", "unit": "sq ft"},
    "WTR-001": {"description": "Water extraction", "unit": "sq ft"},
    "WTR-002": {"description": "Drying equipment", "unit": "unit-day"},
    "INS-001": {"description": "Replace insulation", "unit": "sq ft"},
    "CLN-001": {"description": "Surface cleaning", "unit": "sq ft"},
    "APP-001": {"description": "Disconnect and inspect appliance", "unit": "unit"},
    "MLD-001": {"description": "Mold containment and remediation", "unit": "room"},
}


def _make_item(
    idx: int,
    code: str,
    quantity: Optional[float],
    capture_ids: List[str],
    rationale: str,
    uncertain: bool = False,
    review_reason: Optional[str] = None,
) -> LineItem:
    meta = REPAIR_CATALOG[code]
    needs_review = uncertain or (quantity is None or quantity <= 0)
    reason = review_reason
    if needs_review and not reason:
        reason = "Uncertain quantity: field measurement missing or unverified; requires human review."

    return LineItem(
        line_item_id=f"LINE-{idx:03d}",
        code=code,
        description=meta["description"],
        quantity=quantity if (quantity is not None and quantity > 0) else None,
        unit=meta["unit"],
        unit_price_usd=None,   # Never invent prices
        total_price_usd=None,  # Never invent totals
        needs_human_review=needs_review,
        review_reason=reason,
        derived_from_captures=capture_ids,
        rationale=rationale,
    )


def map_captures_to_line_items(captures: List[Dict[str, Any]]) -> List[LineItem]:
    """Deterministically maps captures (damage, notes, nameplates) to draft repair line items."""
    items: List[LineItem] = []
    idx = 1

    wall_sqft: float = 0.0
    wall_uncertain = False
    wall_caps: List[str] = []

    floor_sqft: float = 0.0
    floor_uncertain = False
    floor_caps: List[str] = []

    pooling_sqft: float = 0.0
    pooling_uncertain = False
    pooling_caps: List[str] = []

    all_damage_caps: List[str] = []

    for cap in captures:
        cap_id = cap.get("capture_id", "unknown")
        extracted = cap.get("extracted_data") or {}

        # 1. Nameplate -> Appliance inspection
        np_data = extracted.get("nameplate")
        if np_data:
            eq = (np_data.get("equipment_type") or {}).get("value") or "appliance"
            items.append(
                _make_item(
                    idx=idx,
                    code="APP-001",
                    quantity=1.0,
                    capture_ids=[cap_id],
                    rationale=f"Appliance nameplate captured ({eq}); disconnect & diagnostic inspection required.",
                    uncertain=False,
                )
            )
            idx += 1

        # 2. Damage observation -> Deterministic surface/type mapping
        dmg = extracted.get("damage")
        if dmg:
            all_damage_caps.append(cap_id)
            surface = ((dmg.get("surface") or {}).get("value") or "").lower()
            dmg_type = ((dmg.get("damage_type") or {}).get("value") or "").lower()
            sqft = dmg.get("estimated_sqft")
            has_valid_sqft = isinstance(sqft, (int, float)) and sqft > 0

            if "wall" in surface or "drywall" in surface or "ceiling" in surface:
                wall_caps.append(cap_id)
                if has_valid_sqft:
                    wall_sqft += float(sqft)
                else:
                    wall_uncertain = True

            if "floor" in surface or "subfloor" in surface:
                floor_caps.append(cap_id)
                if has_valid_sqft:
                    floor_sqft += float(sqft)
                else:
                    floor_uncertain = True

            if "pooling" in dmg_type or "standing" in dmg_type or "water" in dmg_type:
                pooling_caps.append(cap_id)
                if has_valid_sqft:
                    pooling_sqft += float(sqft)
                else:
                    pooling_uncertain = True

        # 3. Voice note -> Structural / mold / trim rules
        note = extracted.get("note")
        if note:
            obs = ((note.get("observation_type") or {}).get("value") or "").lower()
            free_text = (note.get("free_text") or "").lower()

            if "subfloor" in obs or ("subfloor" in free_text and "soft" in free_text):
                items.append(
                    _make_item(
                        idx=idx,
                        code="FLR-002",
                        quantity=None,
                        capture_ids=[cap_id],
                        rationale="Voice note indicates soft/compromised subfloor.",
                        uncertain=True,
                        review_reason="Subfloor area not measured; estimator must verify sq ft on site.",
                    )
                )
                idx += 1

            if "mold" in obs or "mold" in free_text or "mildew" in free_text:
                items.append(
                    _make_item(
                        idx=idx,
                        code="MLD-001",
                        quantity=1.0,
                        capture_ids=[cap_id],
                        rationale="Voice note indicates suspected mold/microbial growth.",
                        uncertain=True,
                        review_reason="Containment scope requires certified hygienist/estimator review.",
                    )
                )
                idx += 1

    # Emit wall/drywall/insulation/paint/primer rules
    if wall_caps:
        qty = wall_sqft if (wall_sqft > 0 and not wall_uncertain) else None
        for code, rationale in [
            ("DRY-001", "Water-damaged wall/ceiling drywall requires tear-out."),
            ("INS-001", "Wet wall/ceiling cavity insulation must be replaced."),
            ("DRY-002", "Replace removed drywall after drying."),
            ("PNT-001", "Prime newly installed/stained drywall."),
            ("PNT-002", "Paint affected wall/ceiling surface to match."),
        ]:
            items.append(_make_item(idx, code, qty, wall_caps, rationale, uncertain=wall_uncertain))
            idx += 1

    # Emit flooring rules
    if floor_caps:
        qty = floor_sqft if (floor_sqft > 0 and not floor_uncertain) else None
        items.append(_make_item(idx, "FLR-001", qty, floor_caps, "Remove water-damaged flooring.", uncertain=floor_uncertain))
        idx += 1

    # Emit water extraction & cleaning & drying equipment
    if pooling_caps:
        qty = pooling_sqft if (pooling_sqft > 0 and not pooling_uncertain) else None
        items.append(_make_item(idx, "WTR-001", qty, pooling_caps, "Extract standing/pooled water.", uncertain=pooling_uncertain))
        idx += 1

    if all_damage_caps:
        items.append(
            _make_item(
                idx,
                "CLN-001",
                None,
                all_damage_caps,
                "Sanitize and clean affected surfaces.",
                uncertain=True,
                review_reason="Affected cleaning surface area requires estimator confirmation.",
            )
        )
        idx += 1
        items.append(
            _make_item(
                idx,
                "WTR-002",
                None,
                all_damage_caps,
                "Deploy commercial drying equipment (dehumidifier/air movers).",
                uncertain=True,
                review_reason="Equipment runtime days depend on daily moisture readings.",
            )
        )
        idx += 1

    return items
