package com.fieldcapture.app.voice

import android.content.Context
import android.util.Log

/**
 * AudioSourceManager
 *
 * Determines the best available audio input route and provides the rationale
 * for the chosen source. The decision is surfaced in every CaptureRecord's
 * metadata as a provenance field.
 *
 * ── WHY PHONE MIC IS ALWAYS THE FALLBACK ────────────────────────────────────
 *
 *  DAT 1.0 supports two audio paths from real Ray-Ban Meta glasses:
 *
 *   Path A — Bluetooth HFP (8 kHz / 16 kHz mono)
 *     Available only when Meta View (com.facebook.stella) has established a
 *     Bluetooth HFP profile session. Requires physical glasses powered on,
 *     folded out, worn ("don" state confirmed by wear sensor). Delivers
 *     beamformed dual-mic signal — the best quality audio source available.
 *
 *   Path B — In-stream PCM (mwdat-speech, experimental)
 *     Delivers raw PCM frames from the glasses mic via the DAT ACDC layer.
 *     Marked EXPERIMENTAL in DAT 1.0. No noise-cancellation applied.
 *     High WER (> 40 %) in mechanical-room environments (air movers, water
 *     heaters, industrial fans).
 *
 *  MockDeviceKit Environment:
 *     Neither Path A nor Path B is available. MockDeviceKit does not emulate
 *     Bluetooth HFP audio endpoints or virtual PCM microphone streams.
 *
 *  Phone Microphone (Android SpeechRecognizer):
 *     Always available. Hardware AGC and AudioEffect.NoiseSuppressor reduce
 *     WER to < 15 % in the same field environments. This is the authoritative
 *     source for all mock and development sessions, and the automatic fallback
 *     on real hardware if HFP is not established.
 *
 * Production upgrade path:
 *   When DeviceManager reports CONNECTED_REAL and an HFP audio session is
 *   confirmed via BluetoothHeadset.isAudioConnected(), this manager switches
 *   automatically to GLASSES_HFP_BLUETOOTH without any app restart.
 */
class AudioSourceManager(private val context: Context) {

    enum class AudioSourceType {
        /** Android phone primary microphone via SpeechRecognizer (16 kHz, AGC). */
        PHONE_MIC_FALLBACK,
        /** Ray-Ban Meta glasses Bluetooth HFP beamformed dual-mic (real hardware only). */
        GLASSES_HFP_BLUETOOTH,
        /** DAT 1.0 mwdat-speech in-stream PCM (experimental, real hardware only). */
        GLASSES_IN_STREAM_PCM
    }

    data class ActiveAudioRoute(
        val sourceType: AudioSourceType,
        val isFallback: Boolean,
        val reason: String,
        val sampleRateHz: Int = 16000,
        val noiseSuppressionEnabled: Boolean = true
    )

    /**
     * Determine the best audio source given the current device state.
     *
     * @param isMockDeviceActive True when MockDeviceKit is the active device backend.
     * @param isHfpConnected     True when a Bluetooth HFP audio session is confirmed
     *                           (always false in mock environments).
     */
    fun determineBestAudioSource(
        isMockDeviceActive: Boolean,
        isHfpConnected: Boolean = false
    ): ActiveAudioRoute {

        if (!isMockDeviceActive && isHfpConnected) {
            Log.i(TAG, "[AUDIO] Real glasses HFP session confirmed. Using beamformed mic.")
            return ActiveAudioRoute(
                sourceType = AudioSourceType.GLASSES_HFP_BLUETOOTH,
                isFallback = false,
                reason = "Real Ray-Ban Meta glasses HFP session active. Dual-mic beamforming enabled.",
                sampleRateHz = 16000,
                noiseSuppressionEnabled = true
            )
        }

        // All other cases: phone mic
        val reason = when {
            isMockDeviceActive ->
                "MockDeviceKit active: glasses Bluetooth HFP and PCM audio are not emulated. " +
                "Phone microphone provides stable 16 kHz input with hardware AGC."
            else ->
                "Real glasses connected but HFP audio session not yet established. " +
                "Phone microphone used as fallback until HFP audio confirmed."
        }

        Log.w(TAG, "[AUDIO-FALLBACK] $reason")
        return ActiveAudioRoute(
            sourceType = AudioSourceType.PHONE_MIC_FALLBACK,
            isFallback = true,
            reason = reason,
            sampleRateHz = 16000,
            noiseSuppressionEnabled = true
        )
    }

    companion object {
        const val TAG = "AudioSourceManager"
    }
}
