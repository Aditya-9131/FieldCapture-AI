import logging
from typing import Optional, Dict, Any, List
from motor.motor_asyncio import AsyncIOMotorClient, AsyncIOMotorDatabase
from app.config import settings

logger = logging.getLogger("fieldcapture.database")

class DatabaseManager:
    client: Optional[AsyncIOMotorClient] = None
    db: Optional[AsyncIOMotorDatabase] = None
    is_connected: bool = False

    # In-memory storage fallback when MongoDB is unreachable (offline local mode)
    _memory_jobs: Dict[str, Dict[str, Any]] = {}
    _memory_captures: Dict[str, Dict[str, Any]] = {}

    async def connect(self):
        try:
            logger.info(f"Connecting to MongoDB at {settings.MONGODB_URI}...")
            self.client = AsyncIOMotorClient(
                settings.MONGODB_URI,
                serverSelectionTimeoutMS=settings.MONGODB_TIMEOUT_MS
            )
            # Verify ping
            await self.client.admin.command('ping')
            self.db = self.client[settings.MONGODB_DB_NAME]
            self.is_connected = True
            logger.info("MongoDB connection established successfully.")
            await self.ensure_indexes()
        except Exception as e:
            logger.warning(
                f"MongoDB connection failed: {e}. "
                "Engaging resilient in-memory local persistence fallback. (Local offline operation nominal)"
            )
            self.is_connected = False

    async def disconnect(self):
        if self.client:
            self.client.close()
            logger.info("MongoDB connection closed.")

    async def ensure_indexes(self):
        if self.db is not None:
            try:
                await self.db.jobs.create_index("job_id", unique=True)
                await self.db.jobs.create_index("metadata.technician_id")
                await self.db.jobs.create_index("metadata.created_at")
                await self.db.captures.create_index("capture_id", unique=True)
                await self.db.captures.create_index("job_id")
                logger.info("MongoDB indexes verified.")
            except Exception as e:
                logger.warning(f"Could not create indexes: {e}")

    # Data Access Layer Methods with Local Fallback
    async def save_job(self, job_data: Dict[str, Any]) -> Dict[str, Any]:
        job_id = job_data["job_id"]
        if self.is_connected and self.db is not None:
            await self.db.jobs.update_one(
                {"job_id": job_id},
                {"$set": job_data},
                upsert=True
            )
        else:
            self._memory_jobs[job_id] = job_data
            logger.debug(f"[MEMORY-STORE] Saved job {job_id} locally.")
        return job_data

    async def get_job(self, job_id: str) -> Optional[Dict[str, Any]]:
        if self.is_connected and self.db is not None:
            job = await self.db.jobs.find_one({"job_id": job_id}, {"_id": 0})
            return job
        return self._memory_jobs.get(job_id)

    async def list_jobs(self, limit: int = 50) -> List[Dict[str, Any]]:
        if self.is_connected and self.db is not None:
            cursor = self.db.jobs.find({}, {"_id": 0}).sort("metadata.created_at", -1).limit(limit)
            return await cursor.to_list(length=limit)
        return list(self._memory_jobs.values())[:limit]

    async def batch_save_captures(self, captures: List[Dict[str, Any]]) -> int:
        saved_count = 0
        for cap in captures:
            cap_id = cap["capture_id"]
            if self.is_connected and self.db is not None:
                await self.db.captures.update_one(
                    {"capture_id": cap_id},
                    {"$set": cap},
                    upsert=True
                )
            else:
                self._memory_captures[cap_id] = cap
            saved_count += 1
        return saved_count

db_manager = DatabaseManager()
