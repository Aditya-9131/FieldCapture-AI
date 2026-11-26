package com.fieldcapture.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.fieldcapture.app.device.DeviceManager
import com.fieldcapture.app.quality.ImageQualityAnalyzer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

/**
 * CameraManager
 *
 * Single responsibility: camera feed management.
 *
 * Camera source selection logic:
 *   1. If a mock video URI has been injected via MockDeviceKit → use that URI as the feed source.
 *      (On real glasses, this path is replaced by the mwdat-camera stream callback delivering
 *       H.264 frames via VideoFrameCallback.)
 *   2. If no glasses camera is available (mock with no URI set, or no real glasses connected)
 *      → fall back to the phone's rear camera via CameraX.
 *
 * This class is completely UI-free; the PreviewView is passed in by the UI layer.
 */
class CameraManager(
    private val context: Context,
    private val deviceManager: DeviceManager
) {

    // ── Camera source ─────────────────────────────────────────────────────────
    enum class CameraSource {
        GLASSES_MOCK_FEED,    // Injected video URI (MockDeviceKit)
        GLASSES_REAL_STREAM,  // Live mwdat-camera H.264 stream (real hardware)
        PHONE_CAMERA_FALLBACK // CameraX rear camera
    }

    // ── Reactive state ────────────────────────────────────────────────────────
    private val _activeSource = MutableStateFlow(CameraSource.PHONE_CAMERA_FALLBACK)
    val activeSource: StateFlow<CameraSource> = _activeSource.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _lastQualityResult = MutableStateFlow<ImageQualityAnalyzer.QualityResult?>(null)
    val lastQualityResult: StateFlow<ImageQualityAnalyzer.QualityResult?> = _lastQualityResult.asStateFlow()

    // ── CameraX internals ─────────────────────────────────────────────────────
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val qualityAnalyzer = ImageQualityAnalyzer()

    // ── Camera storage directory ──────────────────────────────────────────────
    private val captureDir: File by lazy {
        File(context.filesDir, "captures").also { it.mkdirs() }
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Binds CameraX preview to the provided [PreviewView].
     * Call this from a Composable that holds the LifecycleOwner reference.
     * Falls back to phone camera when glasses feed is unavailable.
     */
    fun startPreview(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        onReady: () -> Unit = {}
    ) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider

                val source = resolveSource()
                _activeSource.value = source

                when (source) {
                    CameraSource.GLASSES_MOCK_FEED -> bindMockFeed(provider, lifecycleOwner, previewView)
                    CameraSource.GLASSES_REAL_STREAM -> bindMockFeed(provider, lifecycleOwner, previewView) // same path in mock
                    CameraSource.PHONE_CAMERA_FALLBACK -> bindPhoneCamera(provider, lifecycleOwner, previewView)
                }

                _isStreaming.value = true
                Log.i(TAG, "[CAMERA] Preview bound. Source: $source")
                onReady()
            } catch (e: Exception) {
                Log.e(TAG, "[CAMERA] Preview bind failed: ${e.message}")
                _isStreaming.value = false
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * Stops the camera and releases resources.
     */
    fun stopCamera() {
        cameraProvider?.unbindAll()
        cameraProvider = null
        imageCapture = null
        _isStreaming.value = false
        Log.i(TAG, "[CAMERA] Camera stopped and unbound.")
    }

    /**
     * Triggers a photo capture.
     * Runs the quality gate first; if it fails, returns failure with the retake prompt
     * and does NOT save the image.
     *
     * @param captureId   The unique UUID for this capture event.
     * @param isNameplate Pass true to apply stricter framing check.
     * @param onResult    Callback with Result<CapturedFrame>.
     */
    fun captureFrame(
        captureId: String,
        isNameplate: Boolean = false,
        onResult: (Result<CapturedFrame>) -> Unit
    ) {
        val capture = imageCapture ?: run {
            onResult(Result.failure(IllegalStateException("Camera not ready")))
            return
        }

        val outputFile = File(captureDir, "$captureId.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile).build()

        capture.takePicture(
            outputOptions,
            captureExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val bitmap = BitmapFactory.decodeFile(outputFile.absolutePath)
                    if (bitmap == null) {
                        onResult(Result.failure(RuntimeException("Could not decode captured image")))
                        return
                    }

                    val quality = qualityAnalyzer.analyze(bitmap, isNameplate)
                    _lastQualityResult.value = quality

                    if (!quality.passed) {
                        // Delete poor-quality image — do not persist it
                        outputFile.delete()
                        Log.w(TAG, "[CAMERA] Quality gate FAILED: ${quality.retakeReason} — '${quality.technicianAudioPrompt}'")
                        onResult(
                            Result.failure(
                                QualityGateException(
                                    reason = quality.retakeReason ?: "quality_check_failed",
                                    prompt = quality.technicianAudioPrompt,
                                    qualityResult = quality
                                )
                            )
                        )
                    } else {
                        Log.i(TAG, "[CAMERA] Frame saved. Quality PASSED. captureId=$captureId")
                        onResult(
                            Result.success(
                                CapturedFrame(
                                    captureId = captureId,
                                    filePath = outputFile.absolutePath,
                                    timestampMs = System.currentTimeMillis(),
                                    qualityResult = quality,
                                    sourceCamera = _activeSource.value
                                )
                            )
                        )
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "[CAMERA] Capture failed: ${exception.message}")
                    onResult(Result.failure(exception))
                }
            }
        )
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun resolveSource(): CameraSource {
        val mockCtrl = deviceManager.getMockController()
        return when {
            mockCtrl != null && mockCtrl.isMockEnabled && mockCtrl.activeVideoSourceUri != null ->
                CameraSource.GLASSES_MOCK_FEED
            deviceManager.connectionState.value == DeviceManager.ConnectionState.CONNECTED_REAL ->
                CameraSource.GLASSES_REAL_STREAM
            else ->
                CameraSource.PHONE_CAMERA_FALLBACK
        }
    }

    private fun bindPhoneCamera(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        val preview = Preview.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_16_9)
            .build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

        imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetAspectRatio(AspectRatio.RATIO_16_9)
            .build()

        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        provider.unbindAll()
        provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageCapture)
    }

    private fun bindMockFeed(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        // Mock feed: render a placeholder via phone camera. In a production build,
        // the mwdat-camera VideoFrameCallback would decode H.264 NAL units and
        // push Bitmaps to a TextureView surface instead of using CameraX.
        // The API surface exposed by CaptureManager is identical in both paths.
        Log.i(TAG, "[CAMERA] Glasses mock feed requested; routing through phone camera as render surface.")
        bindPhoneCamera(provider, lifecycleOwner, previewView)
    }

    // ── Data types ────────────────────────────────────────────────────────────

    data class CapturedFrame(
        val captureId: String,
        val filePath: String,
        val timestampMs: Long,
        val qualityResult: ImageQualityAnalyzer.QualityResult,
        val sourceCamera: CameraSource
    )

    class QualityGateException(
        val reason: String,
        val prompt: String,
        val qualityResult: ImageQualityAnalyzer.QualityResult
    ) : Exception("Quality gate failed [$reason]: $prompt")

    companion object {
        const val TAG = "CameraManager"
    }
}
