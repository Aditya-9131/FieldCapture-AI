package com.fieldcapture.app

import android.app.Application
import android.util.Log

/**
 * Application class — initialises global singletons.
 * Business logic stays out of here; delegates to ViewModel layer via MVVM.
 */
class FieldCaptureApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "FieldCapture started. Meta DAT 1.0 SDK ready for MockDeviceKit.")
    }

    companion object {
        const val TAG = "FieldCaptureApp"
    }
}
