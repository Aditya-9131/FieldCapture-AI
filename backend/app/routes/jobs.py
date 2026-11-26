from fastapi import APIRouter, HTTPException, status
from pydantic import BaseModel
from typing import List, Optional, Dict, Any
from app.models.job_record import JobRecord, LineItem
from app.database import db_manager
from app.services.line_item_mapper import map_captures_to_line_items
import logging

logger = logging.getLogger("fieldcapture.jobs")
router = APIRouter(prefix="/jobs", tags=["Jobs"])


class GenerateLineItemsRequest(BaseModel):
    captures: Optional[List[Dict[str, Any]]] = None


class GenerateLineItemsResponse(BaseModel):
    job_id: str
    line_items_count: int
    human_review_count: int
    draft_line_items: List[LineItem]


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
    return await db_manager.list_jobs(limit=limit)


@router.post("/{job_id}/line-items", response_model=GenerateLineItemsResponse)
async def generate_job_line_items(job_id: str, body: Optional[GenerateLineItemsRequest] = None):
    job = await db_manager.get_job(job_id)
    if not job:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Job record '{job_id}' not found."
        )

    captures = (body.captures if body and body.captures is not None else None)
    if captures is None:
        captures = job.get("captures") or await db_manager.get_captures_for_job(job_id)

    items = map_captures_to_line_items(captures)
    job["draft_line_items"] = [item.model_dump() for item in items]
    await db_manager.save_job(job)

    review_count = sum(1 for item in items if item.needs_human_review)
    logger.info(f"Generated {len(items)} line items for job {job_id} ({review_count} flagged for review)")
    return GenerateLineItemsResponse(
        job_id=job_id,
        line_items_count=len(items),
        human_review_count=review_count,
        draft_line_items=items
    )
