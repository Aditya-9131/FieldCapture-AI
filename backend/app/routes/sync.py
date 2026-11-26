from fastapi import APIRouter
from app.models.sync import OfflineBatchSyncRequest, OfflineBatchSyncResponse
from app.routes.captures import sync_offline_batch

router = APIRouter(prefix="/sync", tags=["Sync"])


@router.post("", response_model=OfflineBatchSyncResponse)
async def sync_offline_queue(request: OfflineBatchSyncRequest):
    return await sync_offline_batch(request)
