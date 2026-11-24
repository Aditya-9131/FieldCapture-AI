# Verified API & Dependency List (Meta DAT 1.0)
**Reference:** Official Meta Wearables Developer Platform (`wearables.developer.meta.com/docs/develop/dat`)  
**Package Group:** `com.meta.wearable`  
**Distribution Host:** Maven Central (`mavenCentral()`)  

---

## 1. Gradle Version Catalog (`gradle/libs.versions.toml`)

```toml
[versions]
agp = "8.5.0"
kotlin = "2.0.0"
mwdat = "1.1.0"
androidx-core = "1.13.1"
androidx-lifecycle = "2.8.2"
compose-bom = "2024.06.00"
room = "2.6.1"
camerax = "1.3.4"
coroutines = "1.8.1"
okhttp = "4.12.0"
gson = "2.10.1"

[libraries]
# Meta Wearables Device Access Toolkit (DAT 1.0)
mwdat-core = { group = "com.meta.wearable", name = "mwdat-core", version.ref = "mwdat" }
mwdat-camera = { group = "com.meta.wearable", name = "mwdat-camera", version.ref = "mwdat" }
mwdat-speech = { group = "com.meta.wearable", name = "mwdat-speech", version.ref = "mwdat" }
mwdat-mockdevice = { group = "com.meta.wearable", name = "mwdat-mockdevice", version.ref = "mwdat" }

# AndroidX Architecture & Jetpack Compose
androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "androidx-core" }
androidx-lifecycle-runtime-ktx = { group = "androidx.lifecycle", name = "lifecycle-runtime-ktx", version.ref = "androidx-lifecycle" }
compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "compose-bom" }
compose-ui = { group = "androidx.compose.ui", name = "ui" }
compose-ui-graphics = { group = "androidx.compose.ui", name = "ui-graphics" }
compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }
compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
compose-material3 = { group = "androidx.compose.material3", name = "material3" }

# CameraX Fallback
camerax-core = { group = "androidx.camera", name = "camera-core", version.ref = "camerax" }
camerax-camera2 = { group = "androidx.camera", name = "camera-camera2", version.ref = "camerax" }
camerax-lifecycle = { group = "androidx.camera", name = "camera-lifecycle", version.ref = "camerax" }
camerax-view = { group = "androidx.camera", name = "camera-view", version.ref = "camerax" }

# Room Offline Persistence Database
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }

# Coroutines, Networking & JSON
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
okhttp = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }
gson = { group = "com.google.code.gson", name = "gson", version.ref = "gson" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
```

---

## 2. Verified Meta DAT 1.0 Classes & Method Signatures

### Core SDK Classes (`com.meta.wearable.dat.core`):
- `com.meta.wearable.Wearables`
  - `fun initialize(context: Context): DatResult<Unit>`
  - `fun startRegistration(activity: Activity): DatResult<Unit>`
  - `val registrationState: StateFlow<RegistrationState>`
  - `val devices: StateFlow<List<WearableDevice>>`
  - `fun createSession(selector: DeviceSelector): DeviceSession`
- `com.meta.wearable.dat.core.selector.AutoDeviceSelector`
  - Default constructor selects first available paired Ray-Ban Meta device.

### Camera & Media Classes (`com.meta.wearable.dat.camera`):
- `com.meta.wearable.dat.camera.api.StreamConfiguration`
  - `class Builder()`
  - `fun setVideoCodec(codec: VideoCodec): Builder` (e.g. `VideoCodec.H264`)
  - `fun setAudioCodec(codec: AudioCodec): Builder` (e.g. `AudioCodec.PCM`)
  - `fun setResolution(width: Int, height: Int): Builder` (1440 x 1920)
  - `fun build(): StreamConfiguration`
- `com.meta.wearable.dat.camera.api.CameraStream`
  - `fun subscribe(callback: (VideoFrame) -> Unit): Subscription`

### Mock Device Kit Classes (`com.meta.wearable.dat.mockdevice`):
- `com.meta.wearable.dat.mockdevice.MockDeviceKit`
  - `fun getInstance(context: Context): MockDeviceKit`
  - `fun enable()`
  - `fun disable()`
  - `fun reset()`
  - `fun pairGlasses(model: GlassesModel): MockGlasses`
  - `fun pairRaybanMeta(): MockGlasses`
- `com.meta.wearable.dat.mockdevice.api.MockGlasses`
  - `fun powerOn()`
  - `fun powerOff()`
  - `fun unfold()`
  - `fun fold()`
  - `fun don()` (wear detection trigger)
  - `fun doff()` (remove from face trigger)
  - `fun getCameraKit(): MockCameraKit`
- `com.meta.wearable.dat.mockdevice.api.MockCameraKit`
  - `fun setCameraFeed(uri: Uri)`
