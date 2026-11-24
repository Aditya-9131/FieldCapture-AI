import pytest
from httpx import AsyncClient
from app.main import app
from app.database import db_manager

@pytest.fixture(autouse=True)
async def setup_db():
    await db_manager.connect()
    yield
    await db_manager.disconnect()

@pytest.mark.asyncio
async def test_health_check():
    async with AsyncClient(app=app, base_url="http://test") as ac:
        response = await ac.get("/api/v1/health")
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "healthy"
    assert "database" in data

@pytest.mark.asyncio
async def test_create_and_get_job():
    payload = {
        "job_id": "JOB-2026-TST001",
        "metadata": {
            "created_at": "2026-11-24T10:00:00Z",
            "technician_id": "TECH-TEST",
            "property_address": "123 Inspection Way",
            "device_info": {
                "device_model": "Meta Ray-Ban Wayfarer Gen 2",
                "sdk_version": "DAT 1.0",
                "mock_device_kit_active": True,
                "audio_source": "phone_mic_fallback"
            },
            "connectivity_events": []
        },
        "session_lifecycle": {
            "status": "completed",
            "started_at": "2026-11-24T10:00:00Z",
            "pauses": [],
            "disconnect_recoveries": 0
        },
        "captures": [],
        "draft_line_items": [],
        "summary": {
            "total_captures": 0,
            "retakes_triggered": 0,
            "nameplates_captured": 0,
            "damage_areas_captured": 0,
            "notes_recorded": 0,
            "quality_pass_rate_pct": 100.0,
            "estimated_total_usd": 0.0
        }
    }

    async with AsyncClient(app=app, base_url="http://test") as ac:
        create_res = await ac.post("/api/v1/jobs", json=payload)
        assert create_res.status_code == 201
        created = create_res.json()
        assert created["job_id"] == "JOB-2026-TST001"

        get_res = await ac.get("/api/v1/jobs/JOB-2026-TST001")
        assert get_res.status_code == 200
        fetched = get_res.json()
        assert fetched["metadata"]["technician_id"] == "TECH-TEST"

@pytest.mark.asyncio
async def test_offline_batch_sync_idempotency():
    sync_payload = {
        "idempotency_key": "IDEM-UUID-998877",
        "job_id": "JOB-2026-TST001",
        "technician_id": "TECH-TEST",
        "flushed_at": "2026-11-24T10:30:00Z",
        "captures": [
            {
                "capture_id": "CAP-TEST-01",
                "job_id": "JOB-2026-TST001",
                "timestamp": "2026-11-24T10:25:00Z",
                "command_type": "capture_nameplate",
                "voice_transcript": "capture nameplate",
                "audio_confidence": 0.95,
                "frame_uri": "test.jpg",
                "quality_check": {
                    "passed": True,
                    "blur_variance": 380.0,
                    "mean_luminance": 120.0,
                    "framing_score": 0.85,
                    "retake_required": False,
                    "technician_audio_feedback": "Capture saved."
                },
                "extracted_data": {
                    "nameplate": {
                        "make": {"value": "Rheem", "confidence": 0.96, "provenance": "ocr_brand"},
                        "model": {"value": "PROG50", "confidence": 0.92, "provenance": "ocr_model"},
                        "serial_number": {"value": "RH1119A", "confidence": 0.94, "provenance": "ocr_serial"},
                        "manufacture_date": {"value": "11/2019", "confidence": 0.90, "provenance": "ocr_date"}
                    }
                },
                "sync_status": "synced_online"
            }
        ]
    }

    async with AsyncClient(app=app, base_url="http://test") as ac:
        # First sync
        res1 = await ac.post("/api/v1/captures/batch", json=sync_payload)
        assert res1.status_code == 200
        data1 = res1.json()
        assert data1["processed_count"] == 1

        # Duplicate sync with same idempotency key
        res2 = await ac.post("/api/v1/captures/batch", json=sync_payload)
        assert res2.status_code == 200
        data2 = res2.json()
        assert "previously processed" in data2["message"]
