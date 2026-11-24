# FieldCapture: Detailed Engineering Implementation Plan

This implementation plan outlines the architectural milestones, design patterns, and validation gates for FieldCapture.

---

## Milestone Roadmap

### Phase 1: SDK Environment & Compatibility Verification
- [x] Inspect workspace and local toolchains.
- [x] Audit Meta Wearables DAT 1.0 SDK specifications and Mock Device Kit capabilities.
- [x] Author `META_DAT_COMPATIBILITY_REPORT.md` documenting verified APIs and mock limitations.

### Phase 2: Mobile Project Setup & DAT 1.0 Session Lifecycle
- [x] Configure Gradle dependencies for `mwdat-core`, `mwdat-camera`, `mwdat-mockdevice`.
- [x] Implement `DatSessionManager.kt` managing:
  - `Wearables.initialize(context)` (with singleton guard)
  - `Wearables.createSession(AutoDeviceSelector())`
  - Lifecycle state machine: `CONNECTING`, `STARTED`, `PAUSED`, `STOPPED`, `DISCONNECTED`, `RECOVERING`.
- [x] Implement `MockDeviceKitController.kt` for virtual pairing, don/doff simulation, and video feed injection.
- [x] Implement exponential backoff drop-off recovery algorithm (1s, 2s, 4s, 8s retries).

### Phase 3: Modular Voice Command System & Live Extensibility
- [x] Implement `VoiceCommandParser.kt` parsing the 3 core commands:
  1. `"capture nameplate"`
  2. `"capture damage [room] [surface]"`
  3. `"note: [free text]"`
- [x] **Live Interview Extensibility Design:** Add a pluggable `CommandRegistry` allowing the addition of a 4th command during the live interview:
  - `"capture moisture reading [value] [location]"` (e.g. *"capture moisture reading 34% kitchen subfloor"*).
- [x] Implement `AudioSourceManager.kt` with automatic fallback to phone microphone.

### Phase 4: Device-Side Image Quality Gate & Retake Workflow
- [x] Implement `FrameQualityEvaluator.kt`:
  - Laplacian variance blur detection ($\text{variance} < 120.0 \to \text{Reject}$).
  - Mean luminance exposure check ($\text{lum} < 38.0 \to \text{Underexposed}$, $\text{lum} > 225.0 \to \text{Glare}$).
  - Subject framing and edge margin safety ratios.
- [x] Implement concise technician audio cues (< 1 second spoken prompts).

### Phase 5: Field Extraction, Provenance, & Unknown Preservation
- [x] Implement `FieldExtractor.kt`:
  - Nameplate: `make`, `model`, `serial_number`, `manufacture_date`.
  - Damage: `room`, `surface`, `damage_type`, `rough_size`.
  - Note: `observation_type`, `affected_material`, `severity`, `recommended_action`.
- [x] **Preserve Unknowns Rule:** Never guess or hallucinate unreadable fields. If a serial number or model is unreadable, it is explicitly tagged as `"UNKNOWN"` with confidence $\le 0.35$.
- [x] Include provenance metadata: `{ value, confidence, provenance: "ocr_regex" | "voice_transcript" | "pinhole_geometry" }`.

### Phase 6: Job Record Schema & Deterministic Repair Estimates
- [x] Design versioned JSON job schema (`schemas/job_record_schema.json`).
- [x] Define 14 Xactimate-compatible line items (`schemas/line_items_catalog.json`).
- [x] Implement `LineItemEngine.kt` to map observed damages and nameplates to deterministic line items.
- [x] Include clear disclaimer: *"Draft estimate based on initial non-destructive visual walk-through; not a finalized contractor bid."*

### Phase 7: Offline-First Persistence & Background Sync
- [x] Implement SQLite / Room persistence (`CaptureEntity.kt`, `OfflineCaptureQueue.kt`).
- [x] Implement network state listener with automatic background upload queue flushing upon reconnect.
- [x] Add idempotency key tracking to guarantee zero duplicate line items or lost frames.

### Phase 8: FastAPI Backend & MongoDB Persistence
- [x] Build `backend/app/main.py`, `backend/app/models.py`, `backend/app/database.py`.
- [x] Validate REST API endpoints:
  - `POST /api/v1/jobs`: Create or update job record.
  - `POST /api/v1/captures/batch`: Sync offline queued captures.
  - `GET /api/v1/jobs/{job_id}`: Retrieve job record and draft line items.
  - `GET /api/v1/health`: System health and MongoDB connectivity status.
- [x] Add MongoDB collection schemas, indexes, and `.env.example`.

### Phase 9: Evaluation Suite, Stretch Goals, & Deliverables
- [x] Curate 44-frame field test set (`eval/dataset/dataset_manifest.json`).
- [x] Run automated evaluation script (`eval/run_eval.js`) and generate `eval_results.json`.
- [x] Document the Five Worst Failures in `failure_analysis.json` and `EVAL_REPORT.md`.
- [x] Complete Stretch Goal: Monocular Size Estimation without Depth (`stretch/size_without_depth/`).
- [x] Write `RESEARCH_MEMO.md`, `DEMO_GUIDE.md`, and comprehensive `README.md`.
