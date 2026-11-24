# Platform Compatibility Report — Meta DAT 1.0 / FieldCapture
**Reference:** `wearables.developer.meta.com/docs/develop/dat`  
**Target Platform:** Android Native (Kotlin)  
**Prepared by:** Senior Android & Wearables Engineer  

---

## 1. Android API Level Requirements

| Attribute | Value | Rationale |
|---|---|---|
| `minSdk` | 28 (Android 9.0 Pie) | DAT 1.0 `mwdat-core:1.1.0` minimum; Bluetooth LE 5.0 stack |
| `targetSdk` / `compileSdk` | 35 (Android 15) | Latest stable; full predictive back, granular media permissions |
| Java Toolchain | 17 (JVM LTS) | Kotlin 2.0 + Compose compiler require JVM 17+ |
| Gradle | 9.2.0 | Current wrapper version in project |
| AGP | 8.5.0 | Full Kotlin 2.0 + Compose 1.6 support |

---

## 2. ABI (CPU Architecture) Compatibility

| ABI | Real Ray-Ban Meta Glasses | Android Emulator (Mock) |
|---|---|---|
| `arm64-v8a` | ✅ Primary ABI | ✅ Supported |
| `x86_64` | ❌ Not on glasses | ✅ Required for AVD (emulator) |
| `armeabi-v7a` | ❌ Dropped | ❌ Not supported by DAT 1.0 |

**Gradle ABI splits configured:**
```kotlin
android {
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }
}
```

---

## 3. Required Permissions Matrix

| Permission | Android API | Purpose | Required in Mock? |
|---|---|---|---|
| `CAMERA` | All | Phone camera fallback capture | ✅ |
| `RECORD_AUDIO` | All | Phone mic speech recognition | ✅ |
| `INTERNET` | All | Backend upload, vision API | ✅ |
| `ACCESS_NETWORK_STATE` | All | Connectivity monitoring for offline queue | ✅ |
| `BLUETOOTH` | ≤ 30 | Legacy BLE communication | Declared (not exercised) |
| `BLUETOOTH_ADMIN` | ≤ 30 | Legacy BLE scanning | Declared (not exercised) |
| `BLUETOOTH_SCAN` | ≥ 31 | Android 12+ BLE scan | Declared (not exercised) |
| `BLUETOOTH_CONNECT` | ≥ 31 | Android 12+ BLE connection | Declared (not exercised) |
| `ACCESS_FINE_LOCATION` | ≤ 30 | Required for BLE scan on Android < 12 | Declared |
| `FOREGROUND_SERVICE` | All | Long-running capture sessions | Recommended |

**Package query for Meta View companion app** (required Android 11+):
```xml
<queries>
    <package android:name="com.facebook.stella" />
</queries>
```

---

## 4. Bluetooth LE Requirements

- **BLE version:** Bluetooth 5.0 LE (required for sustained video-data streaming via GATT)
- **Hardware feature declaration:**
  ```xml
  <uses-feature android:name="android.hardware.bluetooth_le" android:required="true" />
  ```
- **Background BLE:** Requires `FOREGROUND_SERVICE` + `foregroundServiceType="connectedDevice"` for persistent background operation during job walk-throughs
- **Battery optimisation:** App should request exemption from Doze via `PowerManager.isIgnoringBatteryOptimizations()` for uninterrupted sessions in attics/basements

---

## 5. Camera API Compatibility

| Scenario | API | Notes |
|---|---|---|
| Mock glasses feed | `MockCameraKit.setCameraFeed(uri)` | Injected via VideoURI |
| Real glasses feed | `mwdat-camera` stream callback | H.264 video frames over DAT |
| Phone camera fallback | CameraX `camera-camera2:1.3.4` | Used when mock/glasses unavailable |

**CameraX minSdk:** 21 — compatible with project `minSdk 28`.

---

## 6. Speech Recognition / Audio Compatibility

| Path | Availability in Mock | Notes |
|---|---|---|
| Glasses BLE HFP audio | ❌ Not available in MockDeviceKit | Only real hardware supports |
| Glasses in-stream PCM | ❌ Experimental — not emulated | Nondeterministic even on hardware |
| Phone microphone | ✅ Fully available | Auto-fallback with AGC + noise suppression |
| Android SpeechRecognizer | ✅ Fully available | Requires `RECORD_AUDIO` permission |

**Decision:** `AudioSourceManager.kt` automatically falls back to phone mic with explicit provenance logging. This is the correct and documented behaviour for MockDeviceKit environments.

---

## 7. Room Database Compatibility

| Library | Version | minSdk | Notes |
|---|---|---|---|
| `room-runtime` | 2.6.1 | 14 | Full KSP annotation processing |
| `room-ktx` | 2.6.1 | 14 | Kotlin coroutines + Flow support |
| `room-compiler` (KSP) | 2.6.1 | — | KSP preferred over KAPT |

---

## 8. Network / Connectivity Requirements

| Feature | Library | Version |
|---|---|---|
| HTTP client (upload queue) | `okhttp3` | 4.12.0 |
| JSON serialisation | `gson` | 2.10.1 |
| Connectivity monitor | `ConnectivityManager.NetworkCallback` | Android 21+ |

---

## 9. Known Incompatibilities & Mitigations

| Issue | Impact | Mitigation |
|---|---|---|
| MockDeviceKit HFP audio | No glasses mic | Phone mic fallback (implemented) |
| Thermal throttling absent in mock | Mock runs indefinitely at 30fps | Note in RESEARCH_MEMO.md; simulate throttle flag in `DatSessionManager` |
| Close-up macro (<25cm) blur on real optics | OCR failure rate spikes | Laplacian threshold = 120 rejects these frames automatically |
| Android 15 predictive back | Minor lifecycle interruption | `configChanges="orientation|screenSize"` already declared |
| Doze mode in attic/basement | Background sync killed | Foreground service + battery opt exemption recommendation documented |

---

## 10. Development Environment Compatibility

| Tool | Minimum Version | Recommended | Status in Project |
|---|---|---|---|
| Android Studio | Ladybug 2024.2 | Meerkat 2025.1 | Configured |
| JDK | 17 | JDK 21 | JDK 26 detected on host |
| Kotlin | 1.9.0 | 2.0.0 | 2.0.0 configured |
| Gradle | 8.4 | 9.2.0 | 9.2.0 configured |
| AGP | 8.3.0 | 8.5.0 | 8.5.0 configured |

> [!NOTE]
> JDK 26 is installed on the host machine (`C:\Program Files\Java\jdk-26.0.2.1`). Although `toolchain { languageVersion = JavaLanguageVersion.of(17) }` is specified in `build.gradle.kts`, JDK 26 is fully backward-compatible and does not break compilation.
