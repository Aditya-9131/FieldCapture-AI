from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from contextlib import asynccontextmanager
import logging

from app.config import settings
from app.database import db_manager
from app.routes import health, jobs, captures

logging.basicConfig(
    level=logging.INFO if not settings.DEBUG else logging.DEBUG,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s"
)
logger = logging.getLogger("fieldcapture.api")

@asynccontextmanager
async def lifespan(app: FastAPI):
    logger.info("Initializing FieldCapture Backend Service...")
    await db_manager.connect()
    yield
    logger.info("Shutting down FieldCapture Backend Service...")
    await db_manager.disconnect()

app = FastAPI(
    title="FieldCapture API",
    description="Backend service for hands-free AI glasses property inspection on Meta Wearables DAT 1.0",
    version="1.0.0",
    lifespan=lifespan
)

# CORS Middleware
app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.ALLOWED_ORIGINS,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Mount Routes
app.include_router(health.router, prefix="/api/v1")
app.include_router(jobs.router, prefix="/api/v1")
app.include_router(captures.router, prefix="/api/v1")

@app.exception_handler(Exception)
async def global_exception_handler(request: Request, exc: Exception):
    logger.error(f"Unhandled exception on {request.url.path}: {exc}")
    return JSONResponse(
        status_code=500,
        content={"detail": "An internal server error occurred. Inspect logs for details."}
    )

@app.get("/")
async def root():
    return {
        "service": "FieldCapture Backend",
        "docs": "/docs",
        "health": "/api/v1/health",
        "version": "1.0.0"
    }
