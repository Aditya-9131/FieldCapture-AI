# FieldCapture — Project Folder Structure
**Architecture:** Android Kotlin + Jetpack Compose + FastAPI + MongoDB + Mock Device Kit  
**Version:** 1.0.0  

---

## Top-Level Structure

```
FieldCapture/
├── android/                    # Android mobile application (Kotlin + Compose)
├── backend/                    # FastAPI server (Python)
├── docs/                       # Technical documentation
├── eval/                       # 44-frame field evaluation dataset + runner
├── runner/                     # Zero-dependency Node.js web simulator
├── sample_output/              # 3 real job JSON records
├── schemas/                    # JSON schema definitions
├── stretch/                    # Stretch goal implementations
├── test/                       # Cross-platform test suite (Node.js)
├── .gitignore
├── DEMO_GUIDE.md               # 5-minute demo script
├── EVAL_REPORT.md              # Field accuracy report with 5 worst failures
├── IMPLEMENTATION_PLAN.md      # Phased engineering plan
├── META_DAT_COMPATIBILITY_REPORT.md
├── package.json                # npm scripts entry point
├── README.md                   # Setup & architecture
└── RESEARCH_MEMO.md            # 1-page Meta glasses capability memo
```

---

## `android/` — Mobile Application

```
android/
├── build.gradle.kts            # Root build config (no code, repo declarations only)
├── settings.gradle.kts         # Module graph + maven repositories (google, mavenCentral)
├── gradlew / gradlew.bat       # Gradle wrapper scripts (v9.2.0)
├── gradle/
│   ├── libs.versions.toml      # Version catalog: all SDK versions and artifact coordinates
│   └── wrapper/
│       └── gradle-wrapper.properties
└── app/
    ├── build.gradle.kts        # App module build: plugins, android{}, dependencies{}
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml     # Permissions, queries, activity declarations
        │   └── java/com/fieldcapture/app/
        │       ├── FieldCaptureApp.kt  # Application subclass; initialises DAT SDK
        │       ├── MainActivity.kt     # Single-activity host; Compose NavHost
        │       ├── dat/                # DAT 1.0 SDK integration layer
        │       │   ├── DatSessionManager.kt       # Full lifecycle: INIT → STARTED → PAUSED → RECOVERING → STOPPED
        │       │   └── MockDeviceKitController.kt # Virtual glasses: powerOn, unfold, don, doff, fold, setCameraFeed
        │       ├── voice/              # Audio input and command parsing
        │       │   ├── AudioSourceManager.kt      # Routing: glasses HFP → in-stream PCM → phone mic fallback
        │       │   └── VoiceCommandParser.kt      # Pluggable matcher registry for all 4 commands
        │       ├── quality/            # On-device frame quality gate
        │       │   ├── FrameQualityEvaluator.kt   # Laplacian variance, luminance, framing score
        │       │   └── QualityThresholds.kt       # Empirical constants (blur=120, lum 38-225)
        │       ├── extraction/         # Structured field extraction with confidence
        │       │   ├── FieldExtractor.kt           # Nameplate OCR, damage, note, moisture extractors
        │       │   └── LineItemEngine.kt           # Maps observations → 14 restoration line-item codes
        │       └── sync/               # Offline-first capture persistence
        │           ├── CaptureEntity.kt            # Room @Entity data class with idempotency key
        │           └── OfflineCaptureQueue.kt      # ConnectivityManager callback, FIFO queue, retry flush
        └── test/
            └── java/com/fieldcapture/app/
                └── FieldCaptureCoreUnitTests.kt    # JUnit4 unit tests (voice, quality, extraction, sync)
```

### Module Responsibilities

| Module | File | Responsibility |
|---|---|---|
| **dat** | `DatSessionManager` | Owns `SessionState` state machine; exponential backoff reconnection (1s→8s, 5 max attempts); produces `StateFlow<SessionState>` |
| **dat** | `MockDeviceKitController` | Wraps `MockDeviceKit` lifecycle transitions; injects video URI via `setCameraFeed()`; tracks `PhysicalState` |
| **voice** | `AudioSourceManager` | Detects mock vs real hardware; selects optimal audio route; records fallback reason in metadata |
| **voice** | `VoiceCommandParser` | Pluggable `CommandMatcher` registry; parses 3 required + 1 live-interview command; preserves raw transcript |
| **quality** | `FrameQualityEvaluator` | Runs <45ms on mobile CPU (downsampled to 320×240); outputs `QualityResult` with actionable audio prompt |
| **quality** | `QualityThresholds` | Single source of truth for all numeric thresholds; documented derivation rationale |
| **extraction** | `FieldExtractor` | Every field wrapped in `FieldRecord<T>(value, confidence, provenance)`; never guesses unknown fields |
| **extraction** | `LineItemEngine` | Deterministic mapping from observation type to 14 Xactimate-style restoration codes |
| **sync** | `CaptureEntity` | Room `@Entity` with `captureId` (UUID idempotency key), `commandType`, timestamps, JSON payload |
| **sync** | `OfflineCaptureQueue` | `ConnectivityManager.NetworkCallback`; `ConcurrentLinkedQueue`; FIFO flush; retains items until confirmed |

---

## `backend/` — FastAPI Service

```
backend/
├── Dockerfile                  # Python 3.12 slim image
├── requirements.txt            # fastapi, uvicorn, motor (async MongoDB), pydantic
├── .env.example                # MONGODB_URL, DATABASE_NAME, API_KEY
└── app/
    ├── main.py                 # FastAPI app factory; CORS; router registration; health check
    ├── config.py               # Settings from env vars (pydantic BaseSettings)
    ├── database.py             # Motor async client; in-memory fallback when MongoDB unavailable
    ├── __init__.py
    ├── models/
    │   ├── job_record.py       # JobRecord, CaptureItem, LineItem Pydantic models
    │   └── sync.py             # SyncRequest, SyncResponse models
    └── routes/
        ├── __init__.py
        ├── health.py           # GET /health — returns DB status and version
        ├── captures.py         # POST /captures — idempotent upsert; GET /captures/{id}
        └── jobs.py             # POST /jobs — finalise job record; GET /jobs/{jobId}
```

---

## `docs/` — Technical Documentation

```
docs/
├── SDK_INTEGRATION_REPORT.md          # DAT 1.0 architecture, ACDC layer, session lifecycle, 4 mock limitations
├── VERIFIED_API_AND_DEPENDENCIES.md   # Maven coordinates, Version Catalog, verified class/method signatures
├── PLATFORM_COMPATIBILITY_REPORT.md   # SDK/ABI/permission matrix, incompatibilities and mitigations
├── PROJECT_FOLDER_STRUCTURE.md        # This file
└── IMPLEMENTATION_PLAN.md             # Phase-by-phase delivery plan with acceptance criteria
```

---

## `eval/` — Field Evaluation Dataset

```
eval/
├── run_eval.js                 # Node.js evaluation runner; computes per-field accuracy; flags 5 worst failures
├── eval_results.json           # Computed metrics: overall 87.3%, field breakdown
├── failure_analysis.json       # 5 worst failures with root cause and remediation
└── dataset/
    └── dataset_manifest.json   # 44-frame manifest: 10 nameplates, 10 low-light, 24 mixed damage/notes
```

---

## `schemas/` — JSON Schemas

```
schemas/
├── job_record_schema.json      # Versioned JSON Schema (draft-07) for complete job record
└── line_items_catalog.json     # 14 restoration line-item codes with descriptions and units
```

---

## `stretch/` — Stretch Goal Implementations

```
stretch/
├── size_without_depth/
│   ├── estimator.js            # Monocular perspective + reference-object size estimator
│   ├── calibration_benchmarks.json  # 10 physical rooms with tape-measure ground truth
│   └── README.md               # Method, error analysis, 9.2% MAPE result
├── cost_latency/
│   ├── cost_latency_model.json # Measured costs and latencies per capture type
│   └── optimization_analysis.md  # Strategies cutting latency 74.4% and cost 86.0%
└── sensor_prototype/
    └── esp32_tof_thermal_spec.md  # ESP32 + VL53L1X ToF + FLIR Lepton 3.5 bench prototype spec
```

---

## `runner/` — Interactive Web Simulator

```
runner/
├── server.js                   # Express-free Node.js HTTP server on port 3000
└── public/
    ├── index.html              # Single-page FieldCapture simulator UI
    ├── app.js                  # JavaScript: voice command simulation, quality gate, job record builder
    └── style.css               # Dark-mode technician UI
```

---

## `test/` — Automated Test Suite

```
test/
└── run_all_tests.js            # 21 unit/integration tests: voice parsing, quality gate, extraction, sync, schema
```

**Run:**
```bash
npm test
```

**Coverage:**
- Voice parser: all 4 commands + edge cases (decimal values, colon forms, freetext)
- Quality gate: blur, dark, glare, framing thresholds
- Field extraction: nameplate (make, model, serial, date), damage, note, moisture
- Estimate mapping: 14 line-item codes
- Offline queue: enqueue → offline mode → reconnect → flush
- JSON schema validation against `schemas/job_record_schema.json`

---

## `sample_output/` — Real Job Records

```
sample_output/
├── job_record_01_water_heater_burst.json     # Utility room: nameplate + 2 damage + 1 note
├── job_record_02_kitchen_dishwasher_leak.json # Kitchen: nameplate + 3 damage + 2 notes
└── job_record_03_bathroom_supply_line_fail.json # Bathroom: 2 damage + 2 notes + moisture
```

All records validated against `schemas/job_record_schema.json`.
