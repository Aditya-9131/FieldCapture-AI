import pytest
from httpx import AsyncClient
from app.main import app
from app.database import db_manager


@pytest.fixture(autouse=True)
async def setup_db():
    await db_manager.connect()
    yield
    await db_manager.disconnect()


def _sample_job_payload(job_id: str = "JOB-2026-TST001"):
    return {
        "schema_version": "1.0.0",
        "job_id": job_id,
        "session_id": "SESSION-TST-001",
        "sync_status": "synced",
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
            "estimated_total_usd": None
        }
    }


@pytest.mark.asyncio
async def test_health_check():
    async with AsyncClient(app=app, base_url="http://test") as ac:
        response = await ac.get("/api/health")
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "healthy"
    assert "database" in data


@pytest.mark.asyncio
async def test_create_list_and_get_job():
    payload = _sample_job_payload()
    async with AsyncClient(app=app, base_url="http://test") as ac:
        create_res = await ac.post("/api/jobs", json=payload)
        assert create_res.status_code == 201
        created = create_res.json()
        assert created["job_id"] == "JOB-2026-TST001"
        assert created["schema_version"] == "1.0.0"

        list_res = await ac.get("/api/jobs")
        assert list_res.status_code == 200
        assert any(j["job_id"] == "JOB-2026-TST001" for j in list_res.json())

        get_res = await ac.get("/api/jobs/JOB-2026-TST001")
        assert get_res.status_code == 200
        assert get_res.json()["session_id"] == "SESSION-TST-001"

        missing = await ac.get("/api/jobs/JOB-2026-NOPE99")
        assert missing.status_code == 404


@pytest.mark.asyncio
async def test_create_capture_and_generate_line_items_with_review_flag():
    async with AsyncClient(app=app, base_url="http://test") as ac:
        await ac.post("/api/jobs", json=_sample_job_payload("JOB-2026-TST002"))

        cap_payload = {
            "capture_id": "CAP-DMG-01",
            "job_id": "JOB-2026-TST002",
            "session_id": "SESSION-TST-001",
            "timestamp": "2026-11-24T10:05:00Z",
            "command_type": "CAPTURE_DAMAGE",
            "voice_transcript": "capture damage kitchen north wall",
            "quality_check": {
                "passed": True,
                "blur_variance": 320.0,
                "mean_luminance": 115.0,
                "framing_score": 0.72,
                "retake_required": False,
                "technician_audio_feedback": "Capture saved."
            },
            "extracted_data": {
                "damage": {
                    "room": {"value": "kitchen", "confidence": 0.95, "provenance": "voice", "status": "EXTRACTED"},
                    "surface": {"value": "north wall", "confidence": 0.95, "provenance": "voice", "status": "EXTRACTED"},
                    "damage_type": {"value": "water_stain", "confidence": 0.90, "provenance": "vision", "status": "EXTRACTED"},
                    "rough_size": {"value": None, "confidence": 0.0, "provenance": "unresolved", "status": "UNRESOLVED"},
                    "estimated_sqft": None
                }
            }
        }
        cap_res = await ac.post("/api/captures", json=cap_payload)
        assert cap_res.status_code == 201

        li_res = await ac.post("/api/jobs/JOB-2026-TST002/line-items")
        assert li_res.status_code == 200
        data = li_res.json()
        assert data["line_items_count"] >= 5
        codes = {item["code"] for item in data["draft_line_items"]}
        assert {"DRY-001", "DRY-002", "PNT-001", "PNT-002", "INS-001", "CLN-001", "WTR-002"}.issubset(codes)
        # Uncertain quantity must never invent quantity or price
        dry_item = next(i for i in data["draft_line_items"] if i["code"] == "DRY-001")
        assert dry_item["quantity"] is None
        assert dry_item["unit_price_usd"] is None
        assert dry_item["needs_human_review"] is True


@pytest.mark.asyncio
async def test_extractions_endpoint_preserves_null_unknowns():
    async with AsyncClient(app=app, base_url="http://test") as ac:
        res = await ac.post("/api/extractions", json={
            "extraction_type": "nameplate",
            "raw_ocr_text": "RHEEM WATER HEATER 50 GALLONS",
            "image_quality_score": 0.9
        })
        assert res.status_code == 201
        data = res.json()
        assert data["nameplate"]["make"]["value"] == "Rheem"
        assert data["nameplate"]["serial_number"]["value"] is None
        assert data["nameplate"]["serial_number"]["status"] == "UNRESOLVED"


@pytest.mark.asyncio
async def test_sync_idempotency():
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
                "command_type": "CAPTURE_NAMEPLATE",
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
                        "make": {"value": "Rheem", "confidence": 0.96, "provenance": "ocr_brand", "status": "EXTRACTED"},
                        "model": {"value": "PROG50", "confidence": 0.92, "provenance": "ocr_model", "status": "EXTRACTED"},
                        "serial_number": {"value": "RH1119A", "confidence": 0.94, "provenance": "ocr_serial", "status": "EXTRACTED"},
                        "manufacture_date": {"value": "11/2019", "confidence": 0.90, "provenance": "ocr_date", "status": "EXTRACTED"}
                    }
                },
                "sync_status": "synced_online"
            }
        ]
    }

    async with AsyncClient(app=app, base_url="http://test") as ac:
        res1 = await ac.post("/api/sync", json=sync_payload)
        assert res1.status_code == 200
        assert res1.json()["processed_count"] == 1

        res2 = await ac.post("/api/sync", json=sync_payload)
        assert res2.status_code == 200
        assert "previously processed" in res2.json()["message"]
