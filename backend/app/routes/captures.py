from fastapi import APIRouter, HTTPException, status
from app.models.job_record import CaptureRecord
from app.models.sync import OfflineBatchSyncRequest, OfflineBatchSyncResponse
from app.database import db_manager
import logging

logger = logging.getLogger("fieldcapture.captures")
router = APIRouter(prefix="/captures", tags=["Captures"])

_processed_idempotency_keys = set()


@router.post("", response_model=CaptureRecord, status_code=status.HTTP_201_CREATED)
async def create_capture(capture: CaptureRecord):
    try:
        saved = await db_manager.save_capture(capture.model_dump())
        if capture.job_id:
            job = await db_manager.get_job(capture.job_id)
            if job is not None:
                captures = job.get("captures", [])
                if not any(c.get("capture_id") == capture.capture_id for c in captures):
                    captures.append(saved)
                    job["captures"] = captures
                    await db_manager.save_job(job)
        logger.info(f"Persisted capture {capture.capture_id}")
        return saved
    except Exception as e:
        logger.error(f"Error persisting capture {capture.capture_id}: {e}")
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"Failed to persist capture: {str(e)}"
        )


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
