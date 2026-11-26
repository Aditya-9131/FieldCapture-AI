package com.fieldcapture.app.ui

import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import com.fieldcapture.app.voice.VoiceCommandEngine
import com.fieldcapture.app.voice.AudioSourceManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.fieldcapture.app.camera.CameraManager
import com.fieldcapture.app.capture.CaptureManager
import com.fieldcapture.app.device.DeviceManager
import com.fieldcapture.app.session.SessionManager
import java.text.SimpleDateFormat
import java.util.*

// ── Design tokens ─────────────────────────────────────────────────────────────
private val DarkBg       = Color(0xFF0D1117)
private val SurfaceCard  = Color(0xFF161B22)
private val SurfaceCard2 = Color(0xFF1C2128)
private val AccentBlue   = Color(0xFF58A6FF)
private val AccentGreen  = Color(0xFF56D364)
private val AccentAmber  = Color(0xFFE3B341)
private val AccentRed    = Color(0xFFF85149)
private val AccentCyan   = Color(0xFF39C5CF)
private val TextPrimary  = Color(0xFFE6EDF3)
private val TextMuted    = Color(0xFF8B949E)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectionScreen(viewModel: InspectionViewModel) {

    // ── Observe all ViewModel state ───────────────────────────────────────────
    val phase           by viewModel.inspectionPhase.collectAsState()
    val connState       by viewModel.connectionState.collectAsState()
    val deviceInfo      by viewModel.deviceInfo.collectAsState()
    val elapsedSecs     by viewModel.elapsedSeconds.collectAsState()
    val isOnline        by viewModel.isOnline.collectAsState()
    val pendingSync     by viewModel.pendingSyncCount.collectAsState()
    val captureHistory  by viewModel.captureHistory.collectAsState()
    val pendingRetake   by viewModel.pendingRetake.collectAsState()
    val isStreaming     by viewModel.isStreaming.collectAsState()
    val cameraSource    by viewModel.cameraSource.collectAsState()
    val techFeedback    by viewModel.techFeedback.collectAsState()
    val errorBanner     by viewModel.errorBanner.collectAsState()
    // Voice-specific state
    val voiceState      by viewModel.voiceEngineState.collectAsState()
    val lastTranscript  by viewModel.lastTranscript.collectAsState()
    val audioRoute      by viewModel.audioRoute.collectAsState()

    // ── Voice command simulation state ────────────────────────────────────────
    var voiceInput by remember { mutableStateOf("") }
    var showJobRecord by remember { mutableStateOf(false) }
    var jobRecordJson by remember { mutableStateOf("") }

    // ── Camera setup ──────────────────────────────────────────────────────────
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // Start camera preview when inspection becomes ACTIVE
    LaunchedEffect(phase) {
        if (phase == SessionManager.InspectionPhase.ACTIVE && !isStreaming) {
            viewModel.cameraManager.startPreview(lifecycleOwner, previewView)
        }
        if (phase == SessionManager.InspectionPhase.COMPLETE ||
            phase == SessionManager.InspectionPhase.IDLE) {
            viewModel.cameraManager.stopCamera()
        }
    }

    // Auto-scroll capture list to newest item
    val listState = rememberLazyListState()
    LaunchedEffect(captureHistory.size) {
        if (captureHistory.isNotEmpty()) listState.animateScrollToItem(captureHistory.size - 1)
    }

    MaterialTheme(colorScheme = darkColorScheme().copy(background = DarkBg)) {
        Scaffold(
            containerColor = DarkBg,
            topBar = { TopBar(isOnline, pendingSync, connState) }
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .background(DarkBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                // ── Error banner ─────────────────────────────────────────────
                AnimatedVisibility(visible = errorBanner != null, enter = fadeIn(), exit = fadeOut()) {
                    errorBanner?.let {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF3D0000)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = AccentRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(it, color = AccentRed, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                IconButton(onClick = { viewModel.clearError() }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                // ── Device status bar ────────────────────────────────────────
                DeviceStatusCard(phase, connState, deviceInfo, elapsedSecs, cameraSource)

                // ── Camera preview ───────────────────────────────────────────
                CameraPreviewCard(
                    phase = phase,
                    isStreaming = isStreaming,
                    cameraSource = cameraSource,
                    previewView = previewView,
                    pendingRetake = pendingRetake
                )

                // ── Voice panel ──────────────────────────────────────────────
                VoicePanel(
                    feedback       = techFeedback,
                    voiceState     = voiceState,
                    lastTranscript = lastTranscript,
                    audioRoute     = audioRoute,
                    voiceInput     = voiceInput,
                    onVoiceInputChange = { voiceInput = it },
                    onManualSubmit = {
                        if (voiceInput.isNotBlank()) {
                            viewModel.onManualTranscript(voiceInput.trim())
                            voiceInput = ""
                        }
                    },
                    isActive = phase == SessionManager.InspectionPhase.ACTIVE
                )

                // ── Inspection controls ──────────────────────────────────────
                ControlRow(
                    phase = phase,
                    onStart   = { viewModel.onStartInspection() },
                    onPause   = { viewModel.onPauseInspection() },
                    onResume  = { viewModel.onResumeInspection() },
                    onStop    = {
                        viewModel.onStopInspection()
                        jobRecordJson = viewModel.buildJobRecord()
                        showJobRecord = true
                    },
                    onDropOff = { viewModel.onSimulateDropOff() },
                    onToggleNet = { viewModel.onToggleOffline() },
                    isOnline = isOnline
                )

                // ── Capture history list ─────────────────────────────────────
                val lineItemCount = remember(captureHistory) {
                    viewModel.getSessionSummary().lineItemCount
                }
                val estimateTotal = remember(captureHistory) {
                    viewModel.getSessionSummary().estimateTotalUsd
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Evidence Captures (${captureHistory.size})",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    if (lineItemCount > 0) {
                        Text(
                            "~${lineItemCount} items · \$${String.format("%.0f", estimateTotal)}",
                            color = AccentGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(captureHistory, key = { it.captureId }) { record ->
                        CaptureRecordCard(record)
                    }
                    if (captureHistory.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "No captures yet.\nStart inspection and use voice commands.",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Job Record Dialog ─────────────────────────────────────────────────────
    if (showJobRecord && jobRecordJson.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { showJobRecord = false },
            containerColor = SurfaceCard,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Description, contentDescription = null, tint = AccentGreen)
                    Spacer(Modifier.width(8.dp))
                    Text("Job Record Ready", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    item {
                        Text(
                            jobRecordJson.take(2000) + if (jobRecordJson.length > 2000) "\n…" else "",
                            color = AccentCyan,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showJobRecord = false }) {
                    Text("Close", color = AccentBlue)
                }
            }
        )
    }
}

// ── Top App Bar ───────────────────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    isOnline: Boolean,
    pendingSync: Int,
    connState: DeviceManager.ConnectionState
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0D1117)),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Visibility, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("FieldCapture", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 17.sp)
                Spacer(Modifier.width(6.dp))
                Text("DAT 1.0", color = TextMuted, fontSize = 11.sp)
            }
        },
        actions = {
            // Sync badge
            Surface(
                color = if (isOnline) Color(0xFF1A3A1A) else Color(0xFF3A1A1A),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = if (isOnline) AccentGreen else AccentRed,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isOnline) "SYNC" else "OFFLINE·$pendingSync",
                        color = if (isOnline) AccentGreen else AccentRed,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
        }
    )
}

// ── Device Status Card ────────────────────────────────────────────────────────
@Composable
private fun DeviceStatusCard(
    phase: SessionManager.InspectionPhase,
    connState: DeviceManager.ConnectionState,
    deviceInfo: DeviceManager.DeviceInfo?,
    elapsedSecs: Long,
    cameraSource: CameraManager.CameraSource
) {
    val phaseColor = when (phase) {
        SessionManager.InspectionPhase.ACTIVE    -> AccentGreen
        SessionManager.InspectionPhase.PAUSED    -> AccentAmber
        SessionManager.InspectionPhase.RECOVERING -> AccentRed
        SessionManager.InspectionPhase.COMPLETE  -> AccentBlue
        else                                     -> TextMuted
    }

    val connColor = when (connState) {
        DeviceManager.ConnectionState.CONNECTED_MOCK,
        DeviceManager.ConnectionState.CONNECTED_REAL -> AccentGreen
        DeviceManager.ConnectionState.RECOVERING     -> AccentAmber
        DeviceManager.ConnectionState.ERROR          -> AccentRed
        else                                         -> TextMuted
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(connColor)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        deviceInfo?.model ?: "No Device",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Audio: ${deviceInfo?.audioRoute ?: "—"} · Camera: ${cameraSource.name.lowercase().replace('_', ' ')}",
                    color = TextMuted,
                    fontSize = 10.sp
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    phase.name,
                    color = phaseColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                if (phase == SessionManager.InspectionPhase.ACTIVE ||
                    phase == SessionManager.InspectionPhase.PAUSED) {
                    val mins = elapsedSecs / 60
                    val secs = elapsedSecs % 60
                    Text(
                        "%02d:%02d".format(mins, secs),
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

// ── Camera Preview Card ───────────────────────────────────────────────────────
@Composable
private fun CameraPreviewCard(
    phase: SessionManager.InspectionPhase,
    isStreaming: Boolean,
    cameraSource: CameraManager.CameraSource,
    previewView: PreviewView,
    pendingRetake: CaptureManager.RetakeRequest?
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A0F14)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {

            if (phase == SessionManager.InspectionPhase.ACTIVE && isStreaming) {
                // Live CameraX preview surface
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Camera source badge
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                    color = Color(0xAA000000),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        when (cameraSource) {
                            CameraManager.CameraSource.GLASSES_MOCK_FEED   -> "🥽 Glasses Mock Feed"
                            CameraManager.CameraSource.GLASSES_REAL_STREAM -> "🥽 Glasses Live"
                            CameraManager.CameraSource.PHONE_CAMERA_FALLBACK -> "📱 Phone Camera Fallback"
                        },
                        color = Color.White,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                // Quality gate thresholds label
                Surface(
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                    color = Color(0xAA000000),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        "Quality gate: Laplacian ≥120 · Lum 38–225",
                        color = TextMuted,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

            } else {
                // Idle / paused placeholder
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        if (phase == SessionManager.InspectionPhase.IDLE) Icons.Default.Videocam
                        else Icons.Default.PauseCircle,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                        tint = TextMuted
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (phase) {
                            SessionManager.InspectionPhase.IDLE     -> "Start inspection to activate camera"
                            SessionManager.InspectionPhase.PAUSED   -> "Camera paused"
                            SessionManager.InspectionPhase.COMPLETE -> "Inspection complete"
                            SessionManager.InspectionPhase.RECOVERING -> "Reconnecting device…"
                            else                                    -> "Camera inactive"
                        },
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            // Retake alert overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = pendingRetake != null,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                pendingRetake?.let {
                    Surface(
                        color = Color(0xCCB71C1C),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(it.prompt, color = Color.White, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

// ── Voice Panel ───────────────────────────────────────────────────────────────
/**
 * Shows:
 *  1. Live SpeechRecognizer state pill (LISTENING / PROCESSING / PAUSED / ERROR)
 *  2. Last transcript heard (green when recognised, amber when unrecognised)
 *  3. TTS / system feedback line
 *  4. Audio route label (phone mic fallback vs glasses HFP)
 *  5. Manual text input as a mock/testing fallback when physical mic unavailable
 */
@Composable
private fun VoicePanel(
    feedback: String,
    voiceState: VoiceCommandEngine.EngineState,
    lastTranscript: String,
    audioRoute: AudioSourceManager.ActiveAudioRoute,
    voiceInput: String,
    onVoiceInputChange: (String) -> Unit,
    onManualSubmit: () -> Unit,
    isActive: Boolean
) {
    val stateColor = when (voiceState) {
        VoiceCommandEngine.EngineState.LISTENING   -> AccentGreen
        VoiceCommandEngine.EngineState.PROCESSING  -> AccentAmber
        VoiceCommandEngine.EngineState.PAUSED      -> TextMuted
        VoiceCommandEngine.EngineState.ERROR       -> AccentRed
        VoiceCommandEngine.EngineState.IDLE        -> TextMuted
    }
    val stateLabel = when (voiceState) {
        VoiceCommandEngine.EngineState.LISTENING  -> "● LISTENING"
        VoiceCommandEngine.EngineState.PROCESSING -> "⟳ PROCESSING"
        VoiceCommandEngine.EngineState.PAUSED     -> "⏸ PAUSED"
        VoiceCommandEngine.EngineState.ERROR      -> "✕ STT ERROR"
        VoiceCommandEngine.EngineState.IDLE       -> "○ IDLE"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard2),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {

            // ── Header row ───────────────────────────────────────────────────
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Mic, null, tint = AccentBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Voice Commands", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                // Live state pill
                Surface(
                    color = stateColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        stateLabel,
                        color = stateColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // ── Audio route label ─────────────────────────────────────────
            Text(
                "🎙 ${audioRoute.sourceType.name.lowercase().replace('_', ' ')} · ${audioRoute.sampleRateHz / 1000}kHz" +
                    if (audioRoute.isFallback) " (fallback)" else "",
                color = TextMuted,
                fontSize = 10.sp
            )

            // ── Last transcript ───────────────────────────────────────────
            if (lastTranscript.isNotBlank()) {
                Surface(
                    color = Color(0xFF0D1117),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "\"$lastTranscript\"",
                        color = AccentCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // ── System feedback ───────────────────────────────────────────
            Surface(
                color = Color(0xFF0D1117),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    feedback,
                    color = AccentGreen,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // ── Command hint chips ────────────────────────────────────────
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("capture nameplate", "capture damage …", "note: …").forEach { hint ->
                    Surface(
                        color = Color(0xFF161B22),
                        shape = RoundedCornerShape(4.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF30363D))
                    ) {
                        Text(
                            hint,
                            color = TextMuted,
                            fontSize = 9.sp,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // ── Manual input (mock / testing fallback) ────────────────────
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = voiceInput,
                    onValueChange = onVoiceInputChange,
                    placeholder = {
                        Text(
                            "Type command to simulate speech input…",
                            fontSize = 10.sp,
                            color = TextMuted
                        )
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = isActive,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentBlue,
                        unfocusedBorderColor = Color(0xFF30363D),
                        disabledBorderColor = Color(0xFF21262D)
                    ),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = onManualSubmit,
                    enabled = isActive && voiceInput.isNotBlank(),
                    modifier = Modifier
                        .size(42.dp)
                        .background(
                            if (isActive && voiceInput.isNotBlank()) AccentBlue else Color(0xFF21262D),
                            shape = RoundedCornerShape(8.dp)
                        )
                ) {
                    Icon(Icons.Default.Send, "Send", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}


// ── Control Row ───────────────────────────────────────────────────────────────
@Composable
private fun ControlRow(
    phase: SessionManager.InspectionPhase,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onDropOff: () -> Unit,
    onToggleNet: () -> Unit,
    isOnline: Boolean
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {

        // Start / Pause / Resume
        when (phase) {
            SessionManager.InspectionPhase.IDLE,
            SessionManager.InspectionPhase.COMPLETE,
            SessionManager.InspectionPhase.ERROR -> {
                Button(
                    onClick = onStart,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGreen),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            SessionManager.InspectionPhase.ACTIVE -> {
                Button(
                    onClick = onPause,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentAmber),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Pause, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pause", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            SessionManager.InspectionPhase.PAUSED,
            SessionManager.InspectionPhase.RECOVERING -> {
                Button(
                    onClick = onResume,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Resume", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            else -> Spacer(modifier = Modifier.weight(1f))
        }

        // Stop (enabled only when active or paused)
        Button(
            onClick = onStop,
            enabled = phase in listOf(
                SessionManager.InspectionPhase.ACTIVE,
                SessionManager.InspectionPhase.PAUSED
            ),
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            Icon(Icons.Default.Stop, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Stop", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        // Drop signal (simulate disconnect)
        OutlinedButton(
            onClick = onDropOff,
            enabled = phase == SessionManager.InspectionPhase.ACTIVE,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 6.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (phase == SessionManager.InspectionPhase.ACTIVE) AccentRed else TextMuted)
        ) {
            Icon(Icons.Default.SignalWifiBad, null, modifier = Modifier.size(14.dp), tint = AccentRed)
            Spacer(Modifier.width(3.dp))
            Text("Drop", fontSize = 11.sp, color = AccentRed)
        }

        // Toggle offline
        OutlinedButton(
            onClick = onToggleNet,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 6.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (isOnline) AccentAmber else AccentGreen)
        ) {
            Icon(
                if (isOnline) Icons.Default.CloudOff else Icons.Default.CloudDone,
                null,
                modifier = Modifier.size(14.dp),
                tint = if (isOnline) AccentAmber else AccentGreen
            )
            Spacer(Modifier.width(3.dp))
            Text(if (isOnline) "Kill" else "Net+", fontSize = 11.sp, color = if (isOnline) AccentAmber else AccentGreen)
        }
    }
}

// ── Capture Record Card ───────────────────────────────────────────────────────
@Composable
private fun CaptureRecordCard(record: CaptureManager.CaptureRecord) {
    val tsFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val ts = remember(record.timestampMs) { tsFormat.format(Date(record.timestampMs)) }

    val typeColor = when (record.commandType) {
        "CAPTURE_NAMEPLATE" -> AccentBlue
        "CAPTURE_DAMAGE"    -> AccentAmber
        "ADD_NOTE"          -> AccentCyan
        "CAPTURE_MOISTURE"  -> Color(0xFFBB86FC)
        else                -> TextMuted
    }

    val typeIcon = when (record.commandType) {
        "CAPTURE_NAMEPLATE" -> Icons.Default.Label
        "CAPTURE_DAMAGE"    -> Icons.Default.BrokenImage
        "ADD_NOTE"          -> Icons.Default.Notes
        "CAPTURE_MOISTURE"  -> Icons.Default.WaterDrop
        else                -> Icons.Default.Circle
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(typeIcon, contentDescription = null, tint = typeColor, modifier = Modifier.size(16.dp).padding(top = 1.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(record.summary, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ts, color = TextMuted, fontSize = 10.sp)
                    if (record.imagePath != null) {
                        Text("📷 img", color = TextMuted, fontSize = 10.sp)
                    }
                    Text(
                        "blur:${String.format("%.0f", record.blurVariance)} lum:${String.format("%.0f", record.meanLuminance)}",
                        color = if (record.qualityPassed) TextMuted else AccentRed,
                        fontSize = 10.sp
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Surface(
                color = when (record.syncStatus) {
                    "QUEUED" -> Color(0xFF1A2730)
                    "SYNCED" -> Color(0xFF1A3A1A)
                    else     -> Color(0xFF3A1A1A)
                },
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    record.syncStatus,
                    color = when (record.syncStatus) {
                        "QUEUED" -> AccentBlue
                        "SYNCED" -> AccentGreen
                        else     -> AccentRed
                    },
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
    }
}
