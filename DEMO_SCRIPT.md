# FieldCapture Demo Script (5-Minute Walkthrough)

**Target Duration:** ~4:30 (Max 5:00)  
**Environment:** FieldCapture Web Runner (`npm start` -> `http://localhost:3000`) or Android App (`MockDeviceKit` + Phone Camera/Mic Fallback)

---

### 0:00 – 0:45 | Introduction & Hands-Free Session Start
1. Open the FieldCapture dashboard. Point out the device status bar (`MockDeviceKit`, `PHONE_MIC_FALLBACK` with rationale, `SYNC` online badge).
2. Tap **Start** once to enter `ACTIVE` inspection phase (only screen touch needed).
3. Explain that the technician now keeps both hands free for tools/ladders.

### 0:45 – 1:30 | Image Quality Failure & Recovery
1. Point the camera at a dark cupboard or shake the camera while saying: **`"capture nameplate"`**.
2. Show the on-device `ImageQualityAnalyzer` rejecting the frame immediately (<45ms) without saving or calling cloud extraction:
   - Blur: `"Image is blurry. Hold camera steady."`
   - Dark: `"Image is too dark. Improve lighting."`
3. Hold steady in good lighting and repeat **`"capture nameplate"`** -> TTS confirms `"Nameplate saved."` and the record appears with `blurVariance`, `meanLuminance`, and `framingScore`.

### 1:30 – 2:30 | Nameplate Capture & Structured Extraction
1. Inspect the captured nameplate card:
   - Shows `make`, `model`, `serialNumber`, `manufactureDate`, each with `value`, `confidence` `[0..1]`, `provenance`, and `status`.
   - Note that unreadable/missing fields remain `null` (`UNRESOLVED`) — never hallucinated.

### 2:30 – 3:15 | Damage Capture & Voice Note
1. Aim at a stained wall and say: **`"capture damage kitchen north wall"`**.
   - TTS confirms `"Damage logged."` -> extracts `room: "kitchen"`, `surface: "north wall"`, `damageType`, `roughSize`.
2. Speak a free-text observation: **`"note: subfloor soft by the cabinet"`**.
   - TTS confirms `"Note saved."` -> extracts `location: "by the cabinet"`, `component: "subfloor"`, `observation`, `condition: "severe_structural"`, `repairCategory: "subfloor_replacement"`.

### 3:15 – 4:10 | Offline Mode & Automatic Sync Recovery
1. Toggle **Kill** (simulate basement/attic cellular dead-zone).
2. Issue another voice command (`"note: baseboard swollen near sink"`).
   - Capture succeeds instantly and is persisted locally in Room (`PENDING` state; `OFFLINE·1` badge updates).
3. Restore connectivity (**Net+**).
   - `OfflineCaptureQueue` / `SyncManager` automatically flushes the queue with idempotency keys (`PENDING -> SYNCING -> SYNCED`).

### 4:10 – 4:45 | Stop Inspection & Final Job Record
1. Tap **Stop** to complete the session.
2. Review the generated versioned JSON **Job Record** (`schema_version: "1.0.0"`, `job_id`, `session_id`, timestamps, captures with quality metrics, and deterministic draft line items with `needs_human_review` flags where quantities are uncertain).
