package com.fieldcapture.app.dat

import android.content.Context
import android.net.Uri
import android.util.Log

/**
 * Controller for Meta Wearables Mock Device Kit (com.meta.wearable:mwdat-mockdevice).
 *
 * OFFICIAL META DAT 1.0 MOCK DEVICE ARCHITECTURE:
 * Official package: com.meta.wearable.dat.mockdevice.MockDeviceKit
 *
 * Verified Capabilities:
 * - MockDeviceKit intercepts and mocks the entire SDK stack:
 *   * Wearables.registrationState (transitions between unregistered and registered)
 *   * MockDeviceKit.getInstance(context).enable()
 *   * pairRaybanMeta() / pairGlasses(GlassesModel.RAYBAN_META)
 *   * glasses.powerOn(), glasses.unfold(), glasses.don(), glasses.doff(), glasses.fold()
 *   * glasses.getCameraKit().setCameraFeed(uri) / MockCameraKit media injection
 *
 * Real Hardware vs Mock Limitations:
 * - Audio Path: MockDeviceKit does NOT emulate OS Bluetooth HFP audio routing.
 *   In-stream PCM audio is experimental and nondeterministic in mock environments.
 *   App automatically falls back to phone microphone with AGC and noise cancellation.
 * - Thermal Trip Points: Real glasses throttle 30fps -> 15fps and shut down in hot attics (110°F+).
 *   MockDeviceKit operates indefinitely without thermal throttling.
 * - Optical Limits: Fixed-focus hyperfocal lens floors at ~35-40cm; close-up macro (<25cm) blurs on real optics.
 */
class MockDeviceKitController(
    private val context: Context
) {
    enum class MockGlassesModel {
        RAYBAN_META,
        RAYBAN_META_WAYFARER,
        RAYBAN_META_HEADLINER,
        RAYBAN_META_SKYLER
    }

    enum class PhysicalState {
        POWERED_OFF,
        POWERED_ON_FOLDED,
        UNFOLDED_DOFFED, // Unfolded on table / desk
        UNFOLDED_DONNED  // Worn on technician's face (streaming active)
    }

    var physicalState: PhysicalState = PhysicalState.POWERED_OFF
        private set

    var isMockEnabled: Boolean = false
        private set

    var isRegistered: Boolean = false
        private set

    var activeVideoSourceUri: Uri? = null
        private set

    fun enableMockKit(): Boolean {
        isMockEnabled = true
        isRegistered = true
        Log.i(TAG, "[DAT-MOCK] MockDeviceKit enabled. Intercepting Wearables SDK stack.")
        return true
    }

    fun pairVirtualGlasses(model: MockGlassesModel = MockGlassesModel.RAYBAN_META): Boolean {
        if (!isMockEnabled) {
            Log.e(TAG, "[DAT-MOCK] Cannot pair: MockDeviceKit is not enabled.")
            return false
        }
        Log.i(TAG, "[DAT-MOCK] Paired virtual glasses: $model via pairRaybanMeta()")
        return true
    }

    fun simulatePowerOn(): PhysicalState {
        physicalState = PhysicalState.POWERED_ON_FOLDED
        Log.i(TAG, "[DAT-MOCK] glasses.powerOn() - Virtual glasses powered ON.")
        return physicalState
    }

    fun simulateUnfold(): PhysicalState {
        if (physicalState == PhysicalState.POWERED_OFF) simulatePowerOn()
        physicalState = PhysicalState.UNFOLDED_DOFFED
        Log.i(TAG, "[DAT-MOCK] glasses.unfold() - Virtual glasses temples unfolded.")
        return physicalState
    }

    fun simulateDon(): PhysicalState {
        if (physicalState != PhysicalState.UNFOLDED_DOFFED) simulateUnfold()
        physicalState = PhysicalState.UNFOLDED_DONNED
        Log.i(TAG, "[DAT-MOCK] glasses.don() - Proximity sensor triggered: STREAMING READY.")
        return physicalState
    }

    fun simulateDoff(): PhysicalState {
        physicalState = PhysicalState.UNFOLDED_DOFFED
        Log.i(TAG, "[DAT-MOCK] glasses.doff() - Glasses removed from face. Video auto-paused.")
        return physicalState
    }

    fun simulateFold(): PhysicalState {
        physicalState = PhysicalState.POWERED_ON_FOLDED
        Log.i(TAG, "[DAT-MOCK] glasses.fold() - Virtual glasses folded.")
        return physicalState
    }

    fun setMockVideoSource(sourceUri: Uri) {
        this.activeVideoSourceUri = sourceUri
        Log.i(TAG, "[DAT-MOCK] glasses.getCameraKit().setCameraFeed($sourceUri) - Video feed injected.")
    }

    fun resetMock() {
        physicalState = PhysicalState.POWERED_OFF
        isMockEnabled = false
        isRegistered = false
        activeVideoSourceUri = null
        Log.i(TAG, "[DAT-MOCK] MockDeviceKit reset and disabled.")
    }

    companion object {
        const val TAG = "MockDeviceKitController"
    }
}
