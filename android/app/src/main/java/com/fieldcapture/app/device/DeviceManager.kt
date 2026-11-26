package com.fieldcapture.app.device

import android.content.Context
import android.util.Log
import com.fieldcapture.app.dat.MockDeviceKitController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * DeviceManager
 *
 * Single responsibility: owns the hardware / mock device connection lifecycle.
 * Completely separate from UI and session business logic.
 *
 * On real hardware this would call Wearables.initialize() and bind to Meta View
 * via the ACDC communication layer. On MockDeviceKit it drives the virtual glasses
 * through the same state machine, transparently.
 *
 * Separation of concerns:
 *   DeviceManager  → hardware state only
 *   SessionManager → inspection session state only
 *   CameraManager  → camera feed only
 *   CaptureManager → evidence capture only
 */
class DeviceManager(private val context: Context) {

    // ── Device connection states ──────────────────────────────────────────────
    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED_MOCK,      // MockDeviceKit active — physical glasses absent
        CONNECTED_REAL,      // Real Ray-Ban Meta via Bluetooth LE
        RECOVERING,          // Bluetooth drop detected; exponential-backoff reconnect in progress
        ERROR
    }

    data class DeviceInfo(
        val model: String,
        val connectionMode: String,  // "mock" | "bluetooth_le"
        val audioRoute: String,      // "phone_mic_fallback" | "glasses_hfp"
        val firmwareVersion: String = "DAT-1.0-Mock"
    )

    // ── Reactive state ────────────────────────────────────────────────────────
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _deviceInfo = MutableStateFlow<DeviceInfo?>(null)
    val deviceInfo: StateFlow<DeviceInfo?> = _deviceInfo.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // ── Internal backing ──────────────────────────────────────────────────────
    private var mockController: MockDeviceKitController? = null

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Connect to available device.
     * Attempts real Bluetooth first; falls back to MockDeviceKit automatically.
     * Returns true on success.
     */
    fun connect(): Boolean {
        _connectionState.value = ConnectionState.CONNECTING
        Log.i(TAG, "[DEVICE] Initiating connection sequence…")

        return try {
            // On a real device: check Wearables.registrationState first.
            // If Meta View (com.facebook.stella) is reachable and glasses are paired,
            // connect via ACDC layer. Since we are in development (no physical glasses),
            // fall through to MockDeviceKit unconditionally.
            connectViaMockKit()
        } catch (e: Exception) {
            _connectionState.value = ConnectionState.ERROR
            _errorMessage.value = "Device connect failed: ${e.message}"
            Log.e(TAG, "[DEVICE] Connect exception: ${e.message}")
            false
        }
    }

    /**
     * Graceful disconnect — stop mock streaming, clean up resources.
     */
    fun disconnect() {
        mockController?.resetMock()
        mockController = null
        _connectionState.value = ConnectionState.DISCONNECTED
        _deviceInfo.value = null
        Log.i(TAG, "[DEVICE] Disconnected.")
    }

    /**
     * Called by SessionManager when a Bluetooth drop is detected mid-walk.
     * Marks the device as recovering without destroying session state.
     */
    fun signalDropOff(reason: String = "Bluetooth LE signal lost") {
        _connectionState.value = ConnectionState.RECOVERING
        _errorMessage.value = reason
        Log.w(TAG, "[DEVICE] Drop-off: $reason")
    }

    /**
     * Called when reconnection succeeds after a drop.
     */
    fun signalRecovered() {
        _connectionState.value =
            if (mockController?.isMockEnabled == true) ConnectionState.CONNECTED_MOCK
            else ConnectionState.CONNECTED_REAL
        _errorMessage.value = null
        Log.i(TAG, "[DEVICE] Recovered → ${_connectionState.value}")
    }

    fun getMockController(): MockDeviceKitController? = mockController

    fun isConnected(): Boolean = _connectionState.value in listOf(
        ConnectionState.CONNECTED_MOCK,
        ConnectionState.CONNECTED_REAL
    )

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun connectViaMockKit(): Boolean {
        val ctrl = MockDeviceKitController(context)
        val enabled = ctrl.enableMockKit()
        if (!enabled) {
            _connectionState.value = ConnectionState.ERROR
            _errorMessage.value = "MockDeviceKit failed to enable"
            return false
        }

        ctrl.pairVirtualGlasses(MockDeviceKitController.MockGlassesModel.RAYBAN_META)
        ctrl.simulatePowerOn()
        ctrl.simulateUnfold()
        ctrl.simulateDon()

        mockController = ctrl
        _connectionState.value = ConnectionState.CONNECTED_MOCK
        _deviceInfo.value = DeviceInfo(
            model = "Ray-Ban Meta (MockDeviceKit)",
            connectionMode = "mock",
            audioRoute = "phone_mic_fallback"
        )
        Log.i(TAG, "[DEVICE] MockDeviceKit connected. Physical state: ${ctrl.physicalState}")
        return true
    }

    companion object {
        const val TAG = "DeviceManager"
    }
}
