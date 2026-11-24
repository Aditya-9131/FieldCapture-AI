from fastapi import APIRouter
from app.database import db_manager
from app.config import settings

router = APIRouter(prefix="/health", tags=["Health"])

@router.get("")
async def get_health():
    return {
        "status": "healthy",
        "service": "FieldCapture Backend API",
        "version": "1.0.0",
        "environment": settings.ENVIRONMENT,
        "database": {
            "type": "MongoDB" if db_manager.is_connected else "Local-Memory-Fallback",
            "connected": db_manager.is_connected
        }
    }
