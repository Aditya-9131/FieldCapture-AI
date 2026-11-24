from fastapi import APIRouter, HTTPException, status
from app.models.sync import OfflineBatchSyncRequest, OfflineBatchSyncResponse
from app.database import db_manager
import logging

logger = logging.getLogger("fieldcapture.sync")
router = APIRouter(prefix="/captures", tags=["Captures"])

# Set of already processed idempotency keys to prevent duplicate syncs
_processed_idempotency_keys = set()

@router.post("/batch", response_model=OfflineBatchSyncResponse)
async def sync_offline_batch(request: OfflineBatchSyncRequest):
    if request.idempotency_key in _processed_idempotency_keys:
        logger.info(f"Duplicate batch sync ignored (idempotency key: {request.idempotency_key})")
        return OfflineBatchSyncResponse(
            success=True,
            processed_count=len(request.captures),
            idempotency_key=request.idempotency_key,
            message="Batch previously processed (idempotent no-op)."
        )

    try:
        captures_dicts = [c.model_dump() for c in request.captures]
        saved_count = await db_manager.batch_save_captures(captures_dicts)
        _processed_idempotency_keys.add(request.idempotency_key)

        logger.info(f"Successfully processed offline batch: {saved_count} captures for job {request.job_id}")
        return OfflineBatchSyncResponse(
            success=True,
            processed_count=saved_count,
            idempotency_key=request.idempotency_key,
            message=f"Successfully synced {saved_count} deferred captures from dead-zone queue."
        )
    except Exception as e:
        logger.error(f"Batch sync failed: {e}")
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"Batch sync failure: {str(e)}"
        )
