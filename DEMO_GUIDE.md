# FieldCapture: 5-Minute Demo Video Walkthrough Guide

This guide details the complete 5-minute walk-through script, screen choreography, and failure recovery demonstration required for the evaluation.

---

## 🎬 Video Timeline & Script (5 Minutes Max)

### [0:00 - 0:45] Introduction & Clean Machine Setup
- **Visual:** Terminal screen showing clean clone: `git clone <repo> && npm start`.
- **Narration:**  
  *"Welcome to FieldCapture. We've built an end-to-end hands-free field estimation app for technicians wearing Meta AI glasses on DAT 1.0. Setup takes under 10 seconds with zero external dependencies. The app initializes MockDeviceKit, simulates glasses pairing and donning, and handles audio routing. Notice our audio status badge: because MockDeviceKit does not synthesize real-time Bluetooth HFP or PCM audio streams, the app automatically and cleanly falls back to the mobile phone's microphone with full provenance logged."*

---

### [0:45 - 2:00] Walk-in & Failure Catch/Recovery Demonstration
- **Visual:** Technician point-of-view looking at a residential Rheem water heater.
- **Action:** Technician says: *"capture nameplate"*.
- **System Action:** Viewfinder captures frame, runs quality check (Laplacian: 412.5, Lum: 135.2 $\to$ PASS). Extracts `Rheem`, `PROG50-38N RH67`, `RH1119A45892`, `11/2019` with $> 92\%$ confidence.
- **⚡ INTENTIONAL FAILURE DEMONSTRATION:**
  - **Action:** Technician rapidly walks across the room while saying *"capture nameplate"*.
  - **System Reaction:** The device-side `FrameQualityEvaluator` computes Laplacian variance in 28ms. Variance drops to **68.4** (below the 120.0 threshold).
  - **Audio Feedback:** The app speaks: **"Blurry - hold still for one second."** HUD displays a pulsing red banner.
  - **Recovery:** The technician pauses and holds still for one second. The frame stabilizes (variance $> 300$), the capture auto-resumes, passes quality gate, and records the clean nameplate. Zero bad evidence sent to the back office.

---

### [2:00 - 3:15] Damaged Surface & Hands-Free Voice Note
- **Visual:** POV turns to water-stained drywall along the kitchen north wall.
- **Action:** Technician says: *"capture damage, kitchen, north wall"*.
- **System Action:**
  - Voice parser extracts `room: kitchen`, `surface: north wall`.
  - Monocular size estimator uses the baseboard and electrical outlet anchor references to compute `16 linear ft` and `32 sq ft` ($\pm 5.2\%$ error vs tape measure).
  - Draft line items automatically appear: `DRY-TEAR-01` ($236.00), `BASE-REM-01` ($31.20), `DRY-INST-01` ($246.40), `PT-SEAL-PRM` ($73.60).
- **Visual:** POV inspects flooring near the sink base cabinet.
- **Action:** Technician says: *"note: subfloor soft by the cabinet"*.
- **System Action:**
  - Parser detects note and turns free text into structured fields: `observation_type: soft_subfloor`, `material: 3/4" OSB`, `severity: severe_structural`.
  - Line item engine automatically adds `FLR-SUB-REP` ($537.60).

---

### [3:15 - 4:15] Bad Connectivity & Bluetooth Drop-Off Recovery
- **Visual:** Technician clicks **"Toggle Attic Dead-Zone (Offline)"** to simulate entering an unconditioned dead-zone attic or basement crawlspace.
- **System Action:**
  - Network pill turns RED: `OFFLINE (0)`.
  - Technician triggers *"capture damage basement concrete floor"*.
  - Capture is immediately written to local disk storage (`CaptureEntity`). Haptic confirmation triggers instantly; counter increments to `OFFLINE (1)`.
- **⚡ HARDWARE DROP-OFF SIMULATION:**
  - Technician clicks **"Simulate Drop-off & Recovery"** to simulate Bluetooth connection drop.
  - System shows recovery overlay: *"Bluetooth RF dropped in crawlspace. MockDeviceKit initiating automatic exponential backoff recovery..."*.
  - On attempt #2 (1.8s), connection re-establishes, session continuity is preserved without rebooting the app.
- **Network Return:**
  - Technician clicks **"Restore Cellular 5G"**.
  - Background `OfflineCaptureQueue` automatically flushes queued captures to the back office. Network pill turns GREEN. Zero data lost!

---

### [4:15 - 5:00] Reviewing the Final Job Record JSON & Back Office Export
- **Visual:** Clicking **"Export JSON Job Record"** and inspecting the JSON preview tab.
- **Narration:**
  - *"When the walk-through ends, the back office immediately receives a complete, schema-validated JSON job record (`JOB-2026-XXXX`)."*
  - Showcases all 11 auto-generated restoration line items, derived captures, unit costs, and the calibrated confidence score breakdown.
  - *"In under five minutes, a technician with zero phone touches has documented the property, survived connectivity and hardware drops, caught and corrected image blur, and produced a draft estimate ready for adjuster review."*
