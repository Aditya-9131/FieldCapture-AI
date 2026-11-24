from pydantic import BaseModel, Field
from typing import List, Optional
from app.models.job_record import CaptureRecord

class OfflineBatchSyncRequest(BaseModel):
    idempotency_key: str = Field(description="Client-generated UUID to prevent duplicate uploads")
    job_id: str
    technician_id: str
    flushed_at: str
    captures: List[CaptureRecord]

class OfflineBatchSyncResponse(BaseModel):
    success: bool
    processed_count: int
    idempotency_key: str
    message: str
    recalculated_estimate_usd: Optional[float] = None
