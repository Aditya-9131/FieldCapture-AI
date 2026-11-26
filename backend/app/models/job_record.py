from pydantic import BaseModel, Field
from typing import Optional, List, Any


class FieldValue(BaseModel):
    value: Optional[Any] = None
    confidence: float = Field(ge=0.0, le=1.0)
    provenance: str = "unresolved"
    status: str = "EXTRACTED"


class QualityCheck(BaseModel):
    passed: bool
    blur_variance: float
    mean_luminance: float
    framing_score: float
    retake_required: bool
    retake_reason: Optional[str] = None
    technician_audio_feedback: str


class NameplateExtraction(BaseModel):
    raw_ocr_text: Optional[str] = None
    make: FieldValue
    model: FieldValue
    serial_number: FieldValue
    manufacture_date: FieldValue
    equipment_type: Optional[FieldValue] = None
    electrical_rating: Optional[FieldValue] = None


class DamageExtraction(BaseModel):
    room: FieldValue
    surface: FieldValue
    damage_type: FieldValue
    rough_size: FieldValue
    estimated_sqft: Optional[float] = None
    width_ft: Optional[float] = None
    height_ft: Optional[float] = None


class NoteExtraction(BaseModel):
    free_text: str
    location: Optional[FieldValue] = None
    component: Optional[FieldValue] = None
    observation: Optional[FieldValue] = None
    condition: Optional[FieldValue] = None
    repair_category: Optional[FieldValue] = None
    observation_type: FieldValue
    affected_material: FieldValue
    severity: FieldValue
    recommended_action: FieldValue


class ExtractedData(BaseModel):
    nameplate: Optional[NameplateExtraction] = None
    damage: Optional[DamageExtraction] = None
    note: Optional[NoteExtraction] = None


class CaptureRecord(BaseModel):
    capture_id: str
    job_id: Optional[str] = None
    session_id: Optional[str] = None
    timestamp: str
    command_type: str
    voice_transcript: str
    audio_confidence: float = Field(default=0.95, ge=0.0, le=1.0)
    frame_uri: str = "mock_frame.jpg"
    quality_check: QualityCheck
    extracted_data: ExtractedData
    sync_status: str = "synced_online"


class LineItem(BaseModel):
    line_item_id: str
    code: str
    description: str
    quantity: Optional[float] = None
    unit: str
    unit_price_usd: Optional[float] = None
    total_price_usd: Optional[float] = None
    needs_human_review: bool = False
    review_reason: Optional[str] = None
    derived_from_captures: List[str]
    rationale: str


class DeviceInfo(BaseModel):
    device_model: str = "Meta Ray-Ban Wayfarer Gen 2"
    sdk_version: str = "DAT 1.0"
    mock_device_kit_active: bool = True
    audio_source: str = "phone_mic_fallback"
    audio_fallback_reason: Optional[str] = None


class ConnectivityEvent(BaseModel):
    timestamp: str
    event: str
    details: Optional[str] = None


class JobMetadata(BaseModel):
    created_at: str
    completed_at: Optional[str] = None
    technician_id: str
    property_address: str
    device_info: DeviceInfo
    connectivity_events: List[ConnectivityEvent] = []


class SessionPause(BaseModel):
    paused_at: str
    resumed_at: Optional[str] = None
    reason: Optional[str] = None


class SessionLifecycle(BaseModel):
    status: str
    started_at: str
    ended_at: Optional[str] = None
    pauses: List[SessionPause] = []
    disconnect_recoveries: int = 0


class JobSummary(BaseModel):
    total_captures: int
    retakes_triggered: int
    nameplates_captured: int
    damage_areas_captured: int
    notes_recorded: int
    quality_pass_rate_pct: float
    estimated_total_usd: Optional[float] = None


class JobRecord(BaseModel):
    schema_version: str = "1.0.0"
    job_id: str = Field(pattern=r"^JOB-[0-9]{4}-[A-Z0-9]{6}$")
    session_id: str = "SESSION-DEFAULT"
    sync_status: str = "synced"
    metadata: JobMetadata
    session_lifecycle: SessionLifecycle
    captures: List[CaptureRecord]
    draft_line_items: List[LineItem]
    summary: JobSummary
    disclaimer: str = "Draft scope estimate based on non-destructive visual walk-through; not a binding contractor quote."
