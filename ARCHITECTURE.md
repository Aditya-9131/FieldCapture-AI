# FieldCapture System Architecture

## 1. System Architecture

FieldCapture separates hardware/SDK adaptation, on-device computer vision & voice processing, offline-first persistence, and cloud estimation into cleanly decoupled layers:

```
┌────────────────────────────────────────────────────────────────────────────┐
│                        TECHNICIAN (HANDS-FREE)                             │
│   Meta AI Glasses / MockDeviceKit          Phone Mic (SpeechRecognizer)    │
└───────────────────┬──────────────────────────────────┬─────────────────────┘
                    │ Video / CameraX                  │ Audio / Transcript
                    ▼                                  ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                         ANDROID CLIENT (MVVM)                              │
│                                                                            │
│  DeviceManager ──► SessionManager ──► InspectionViewModel ◄── UI (Compose) │
│  CameraManager ──► ImageQualityAnalyzer (Laplacian, Luminance, Framing)    │
│  VoiceCommandEngine ──► VoiceCommandParser (ParseResult + Noise Guard)     │
│  CaptureManager ──► FieldExtractor (Nameplate / Damage / Note / Validator) │
│  OfflineCaptureQueue ──► SyncManager ──► Room (FieldCaptureDatabase)       │
│                                      └──► WorkManager (SyncWorker)         │
└──────────────────────────────────────┬─────────────────────────────────────┘
                                       │ HTTPS / JSON (Idempotency Key)
                                       ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                    PYTHON FASTAPI BACKEND + MONGODB                        │
│                                                                            │
│  POST /api/jobs          GET /api/jobs         GET /api/jobs/{job_id}      │
│  POST /api/captures      POST /api/extractions POST /api/sync              │
│  POST /api/jobs/{job_id}/line-items ──► Deterministic LineItemMapper       │
│  DatabaseManager (Motor AsyncIO MongoDB + In-Memory Fallback)              │
└────────────────────────────────────────────────────────────────────────────┘
```

## 2. Component Responsibilities

### Android Client (`android/app/src/main/java/com/fieldcapture/app/`)
- **`device/DeviceManager.kt`**: Manages Meta DAT 1.0 SDK connection state (`DISCONNECTED`, `CONNECTING`, `CONNECTED_MOCK`, `CONNECTED_REAL`, `RECOVERING`, `ERROR`) and MockDeviceKit pairing.
- **`session/SessionManager.kt`**: Manages inspection lifecycle (`IDLE`, `ACTIVE`, `PAUSED`, `RECOVERING`, `COMPLETE`) with elapsed timer and exponential-backoff disconnect recovery.
- **`camera/CameraManager.kt`**: Selects between glasses mock/real video feed and CameraX `PHONE_CAMERA_FALLBACK`, running `ImageQualityAnalyzer` before persisting any frame.
- **`quality/ImageQualityAnalyzer.kt` & `QualityThresholds.kt`**: Computes 3x3 Laplacian variance (blur), ITU-R BT.601 mean grayscale intensity + saturation ratio (exposure/glare), and central saliency + border clipping (framing) using configurable `QualityConfig`.
- **`voice/VoiceCommandEngine.kt`, `VoiceCommandParser.kt`, `AudioSourceManager.kt`**: Continuous Android `SpeechRecognizer` loop with TTS confirmation, noise guard, and structured `ParseResult` (`CaptureNameplate`, `CaptureDamage`, `AddNote`, `CaptureMoisture`, `Unrecognized`).
- **`extraction/`**: `NameplateExtractor`, `DamageExtractor`, `NoteExtractor`, `ConfidenceEvaluator`, `ExtractionValidator`, `FieldExtractor`, and `LineItemEngine`.
- **`sync/`**: `FieldCaptureDatabase` (Room), `CaptureDao`, `CaptureEntity`, `SyncManager`, `SyncWorker` (WorkManager), and `OfflineCaptureQueue`.
- **`repository/InspectionRepository.kt` & `ui/`**: Assembles versioned JSON job records and exposes reactive `StateFlow`s to Jetpack Compose `InspectionScreen`.

### Backend (`backend/app/`)
- **`routes/jobs.py`, `captures.py`, `extractions.py`, `sync.py`, `health.py`**: FastAPI endpoints under `/api` (and `/api/v1`).
- **`services/line_item_mapper.py`**: Deterministic mapping from damage observations, voice notes, and nameplates to 12 standardized repair codes (`DRY-001`..`MLD-001`), flagging uncertain quantities for human review without inventing prices.
- **`database.py`**: Async MongoDB persistence via Motor with automatic in-memory fallback when MongoDB is unreachable.

## 3. Data Flow
1. Technician speaks a command (`"capture nameplate"`, `"capture damage kitchen north wall"`, `"note: subfloor soft by the cabinet"`).
2. `VoiceCommandEngine` converts speech to text and passes it to `VoiceCommandParser`. Unrecognized/noisy speech is ignored without triggering capture.
3. For visual commands, `CameraManager` captures a frame and runs `ImageQualityAnalyzer`. Poor frames are deleted immediately and the technician receives an audio/visual retake prompt.
4. Valid frames pass to `CaptureManager` -> `FieldExtractor` (`NameplateExtractor` / `DamageExtractor` / `NoteExtractor` + `ExtractionValidator`).
5. `CaptureRecord` is emitted to the UI and `CaptureEntity` is persisted immediately in Room (`SyncStatus.PENDING`).
6. When connectivity is available, `SyncManager` (or `SyncWorker`) uploads captures with `idempotencyKey`, transitions `PENDING -> SYNCING -> SYNCED`, stores `serverAckId`, and retains local data until `retentionExpiresAt`.

## 4. Session Lifecycle
- **IDLE -> ACTIVE**: Connects device, starts camera preview, starts `VoiceCommandEngine`.
- **ACTIVE <-> PAUSED**: Pauses camera/STT cleanly while retaining all captures.
- **ACTIVE -> RECOVERING -> ACTIVE**: Triggered on unexpected device disconnect; preserves session state and retries reconnection with exponential backoff.
- **ACTIVE/PAUSED -> COMPLETE**: Stops camera/STT and assembles final versioned `JobRecord` JSON.

## 5. Offline Synchronization
- Captures are saved to Room (`offline_captures` table) before any network call.
- `ConnectivityManager.NetworkCallback` detects connectivity loss/restoration.
- `SyncManager` retries failed uploads with exponential backoff (`baseBackoffMs * 2^(attempt-1)`).
- Duplicate uploads are prevented client-side (`OnConflictStrategy.IGNORE` + `serverAckId` check) and server-side (`idempotency_key` tracking in `POST /api/sync`).
- Local records are deleted only when `syncStatus == 'SYNCED'`, `serverAckId != null`, and `retentionExpiresAt <= nowMs`.

## 6. Extraction Pipeline
- **Nameplate**: Extracts `make`, `model`, `serialNumber`, `manufactureDate`; preserves `rawOcrText`; marks partial/occluded tokens as `PARTIAL`; uses `null` (`UNRESOLVED`) for unknowns; falls back on API timeout (`TIMEOUT_FALLBACK`).
- **Damage**: Extracts `room`, `surface`, `damageType`, `roughSize`.
- **Voice Note**: Extracts `location`, `component`, `observation`, `condition`, `repairCategory`.
- Every field carries `{ value, confidence, provenance, status }` and is validated by `ExtractionValidator` against strict schema rules.
