# Research Memo: Meta Ray-Ban Glasses for Field Estimation

**TO:** Engineering / Product Team  
**FROM:** FieldCapture Engineering  
**DATE:** November 2024  
**SUBJECT:** Hardware Capabilities, DAT 1.0 SDK Discoveries, and Future Recommendations  

---

## 1. What Today’s Meta Glasses CAN Do for Field Estimation

The current generation of Meta Ray-Ban glasses serves as an exceptional **hands-free documentation and telemetry device** for property restoration and insurance adjustment:
*   **Point-of-View (POV) Documentation:** The ultra-wide camera accurately captures the technician's exact line of sight, which is invaluable for remote adjusters verifying field conditions.
*   **High-Fidelity OCR (Under Right Conditions):** When combined with Google ML Kit, the 12MP sensor provides sufficient resolution to read standard appliance nameplates (Make, Model, Serial) provided the text is >10pt and the viewing distance is >35cm.
*   **Seamless Voice Activation:** When operating in standard residential environments, the microphone array successfully captures natural language intents, allowing technicians to keep their wet/soiled hands entirely off their mobile devices.

## 2. What Today’s Meta Glasses CAN'T Do

While excellent for documentation, the hardware is not yet a standalone "estimation" device due to several physical constraints:
*   **True Volumetric / Dimensional Measurement:** The glasses lack a depth sensor (LiDAR/ToF). Any "rough size" estimation relies entirely on monocular perspective geometry and architectural anchor heuristics (e.g., standard baseboard heights), which introduces a 10-15% margin of error—too high for precise financial quoting (Xactimate/Symbility).
*   **Close-Up Macro Photography:** The camera utilizes a fixed-focus, hyperfocal lens. Moving closer than ~30cm to a faded, tiny serial number on a water heater results in severe optical blur that software sharpening cannot fix.
*   **Low-Light Operation:** Restoration happens in dark, flooded basements or unlit attics after power cuts. Without a built-in LED floodlight, the glasses capture extreme shot noise in these environments, rendering CV and OCR models useless unless the technician wears a secondary headlamp.

## 3. Undocumented Discoveries in the DAT 1.0 SDK

Working directly with the Meta Wearables Device Access Toolkit (DAT 1.0) revealed several quirks omitted from the official documentation:
*   **Experimental PCM Audio Lacks Hardware Processing:** The `mwdat-speech` package exposes an experimental in-stream PCM audio pipeline. However, this raw stream bypasses the hardware's dual-mic beamforming and noise-cancellation arrays. In a noisy field environment (e.g., commercial air movers running), this results in a Word Error Rate (WER) exceeding 40%. **Workaround:** We had to implement a phone-mic fallback utilizing Android's hardware Automatic Gain Control (AGC) and Noise Suppressor to achieve a sub-15% WER.
*   **Thermal Throttling Fails Silently:** The documentation does not detail high-heat behavior. In simulated high-heat environments (e.g., summer attics), the glasses aggressively thermally throttle. The video stream will drop from 30 FPS to 15 FPS, and eventually freeze, *without* throwing a catchable `DatSessionException` to the client app.
*   **MockDeviceKit Limitations:** `MockDeviceKit` successfully mocks the `Wearables` lifecycle but completely fails to emulate Bluetooth HFP audio routing constraints. Audio logic that passes in the emulator will break on physical hardware if OS-level Bluetooth routing isn't manually managed.

## 4. Primary Hardware Recommendation: Time-of-Flight (ToF) Sensor

If I could dictate the first hardware change for the next generation of enterprise smart glasses, it would be the inclusion of a **Time-of-Flight (ToF) Depth Sensor** (similar to the LiDAR scanner on iPad Pros). 

**Business Impact:**
Currently, FieldCapture can identify *what* is damaged (e.g., "Water stain on Drywall"), but calculating *how much* drywall to tear out requires the technician to pull out a laser tape measure, defeating the hands-free premise. 

A ToF sensor would instantly generate an active depth map alongside the RGB feed. This would allow the software to automatically calculate the exact square footage of a damaged wall or the volume of a flooded room with sub-inch accuracy. Bridging the gap between "visual documentation" and "automated, mathematically sound financial estimates" unlocks the true enterprise value of the hardware.
