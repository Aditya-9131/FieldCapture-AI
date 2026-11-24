package com.fieldcapture.app

import android.app.Application
import android.util.Log

class FieldCaptureApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "FieldCapture Application initialized. Initializing Meta DAT 1.0 subsystem.")
    }

    companion object {
        const val TAG = "FieldCaptureApp"
    }
}
