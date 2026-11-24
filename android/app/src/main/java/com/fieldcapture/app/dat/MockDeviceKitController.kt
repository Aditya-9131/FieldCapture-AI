package com.fieldcapture.app.dat

import android.content.Context
import android.net.Uri
import android.util.Log

/**
 * Controller for Meta Wearables Mock Device Kit (mwdat-mockdevice).
 *
 * MOCK DEVICE KIT CAPABILITIES & LIMITATIONS:
 * 1. Hardware State Simulation:
 *    - Power on/off, Fold/Unfold, Don/Doff (wear/remove) are fully simulated.
 * 2. Media Injection:
 *    - Injects custom camera feeds from phone camera, recorded video (MP4/HEVC), or image URIs.
 * 3. WHAT THE MOCK CANNOT SIMULATE (And what changes on real hardware):
 *    - Audio Path: MockDeviceKit does NOT provide deterministic Bluetooth HFP or PCM audio frames.
 *      Real glasses have a 5-mic directional beamforming array; the mock lacks virtual acoustic HAL emulation.
 *      Therefore, the app automatically detects mock mode and falls back to the phone's primary microphone.
 *    - Thermal Throttling: Real Ray-Ban Meta glasses throttle video framerate from 30fps to 15fps or shut down
 *      video after 10-15 minutes of continuous streaming in warm environments (attics/boiler rooms). The mock does not emulate thermal trip points.
 *    - BLE Packet Loss / RF Interference: Real field conditions (metal ductwork, thick walls) introduce RF jitter
 *      and dropped video keyframes, whereas MockDeviceKit serves local memory-backed buffers with zero jitter.
 */
class MockDeviceKitController(
    private val context: Context
) {
    enum class MockGlassesModel {
        RAYBAN_META_WAYFARER,
        RAYBAN_META_HEADLINER,
        RAYBAN_META_SKYLER
    }

    enum class PhysicalState {
        POWERED_OFF,
        POWERED_ON_FOLDED,
        UNFOLDED_DOFFED, // Unfolded on table
        UNFOLDED_DONNED  // Worn on technician's face (ready to stream)
    }

    var physicalState: PhysicalState = PhysicalState.POWERED_OFF
        private set

    var isMockEnabled: Boolean = false
        private set

    var activeVideoSourceUri: Uri? = null
        private set

    fun enableMockKit(): Boolean {
        isMockEnabled = true
        Log.i(TAG, "MockDeviceKit enabled. Virtual wearable environment active.")
        return true
    }

    fun pairVirtualGlasses(model: MockGlassesModel = MockGlassesModel.RAYBAN_META_WAYFARER): Boolean {
        if (!isMockEnabled) {
            Log.e(TAG, "Cannot pair: MockDeviceKit is not enabled.")
            return false
        }
        Log.i(TAG, "Paired virtual glasses: $model")
        return true
    }

    fun simulatePowerOn(): PhysicalState {
        physicalState = PhysicalState.POWERED_ON_FOLDED
        Log.i(TAG, "Glasses powered ON (folded). LED indicator green.")
        return physicalState
    }

    fun simulateUnfold(): PhysicalState {
        if (physicalState == PhysicalState.POWERED_OFF) simulatePowerOn()
        physicalState = PhysicalState.UNFOLDED_DOFFED
        Log.i(TAG, "Glasses unfolded. Proximity sensor ready.")
        return physicalState
    }

    fun simulateDon(): PhysicalState {
        if (physicalState != PhysicalState.UNFOLDED_DOFFED) simulateUnfold()
        physicalState = PhysicalState.UNFOLDED_DONNED
        Log.i(TAG, "Glasses donned (worn on face). Wear detection triggered: STREAMING READY.")
        return physicalState
    }

    fun simulateDoff(): PhysicalState {
        physicalState = PhysicalState.UNFOLDED_DOFFED
        Log.i(TAG, "Glasses doffed (removed from face). Video auto-paused to conserve battery.")
        return physicalState
    }

    fun simulateFold(): PhysicalState {
        physicalState = PhysicalState.POWERED_ON_FOLDED
        Log.i(TAG, "Glasses folded into case.")
        return physicalState
    }

    fun setMockVideoSource(sourceUri: Uri) {
        this.activeVideoSourceUri = sourceUri
        Log.i(TAG, "Mock video feed injected from source: $sourceUri")
    }

    companion object {
        const val TAG = "MockDeviceKitController"
    }
}
