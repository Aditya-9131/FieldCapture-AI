from fastapi import APIRouter, HTTPException, status
from typing import List
from app.models.job_record import JobRecord
from app.database import db_manager
import logging

logger = logging.getLogger("fieldcapture.jobs")
router = APIRouter(prefix="/jobs", tags=["Jobs"])

@router.post("", response_model=JobRecord, status_code=status.HTTP_201_CREATED)
async def create_or_update_job(job: JobRecord):
    try:
        saved = await db_manager.save_job(job.model_dump())
        logger.info(f"Persisted job record {job.job_id}")
        return saved
    except Exception as e:
        logger.error(f"Error persisting job {job.job_id}: {e}")
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail=f"Failed to persist job record: {str(e)}"
        )

@router.get("/{job_id}", response_model=JobRecord)
async def get_job(job_id: str):
    job = await db_manager.get_job(job_id)
    if not job:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Job record '{job_id}' not found."
        )
    return job

@router.get("", response_model=List[JobRecord])
async def list_jobs(limit: int = 50):
    jobs = await db_manager.list_jobs(limit=limit)
    return jobs
