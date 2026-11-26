package com.fieldcapture.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.fieldcapture.app.ui.InspectionScreen
import com.fieldcapture.app.ui.InspectionViewModel

/**
 * MainActivity
 *
 * Single responsibility: Android entry point.
 * - Requests runtime permissions (CAMERA, RECORD_AUDIO)
 * - Hosts the Compose navigation root
 * - Creates InspectionViewModel (owns lifecycle)
 *
 * Contains zero business logic. All logic lives in InspectionViewModel
 * and the domain layer managers.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: InspectionViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.all { it.value }
        if (allGranted) {
            Log.i(TAG, "All permissions granted.")
        } else {
            val denied = results.filterValues { !it }.keys
            Log.w(TAG, "Permissions denied: $denied")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestRequiredPermissions()

        setContent {
            InspectionScreen(viewModel = viewModel)
        }
    }

    private fun requestRequiredPermissions() {
        val required = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        val notGranted = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (notGranted.isNotEmpty()) {
            permissionLauncher.launch(notGranted.toTypedArray())
        }
    }

    companion object {
        const val TAG = "MainActivity"
    }
}
