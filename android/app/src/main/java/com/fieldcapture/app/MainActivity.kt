package com.fieldcapture.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldcapture.app.dat.DatSessionManager
import com.fieldcapture.app.dat.MockDeviceKitController
import com.fieldcapture.app.extraction.FieldExtractor
import com.fieldcapture.app.extraction.LineItemEngine
import com.fieldcapture.app.quality.FrameQualityEvaluator
import com.fieldcapture.app.sync.OfflineCaptureQueue
import com.fieldcapture.app.voice.AudioSourceManager
import com.fieldcapture.app.voice.VoiceCommandParser

class MainActivity : ComponentActivity() {

    private lateinit var datSessionManager: DatSessionManager
    private lateinit var mockKitController: MockDeviceKitController
    private lateinit var audioManager: AudioSourceManager
    private lateinit var voiceParser: VoiceCommandParser
    private lateinit var qualityEvaluator: FrameQualityEvaluator
    private lateinit var fieldExtractor: FieldExtractor
    private lateinit var lineItemEngine: LineItemEngine
    private lateinit var captureQueue: OfflineCaptureQueue

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize core architecture components
        datSessionManager = DatSessionManager(this)
        mockKitController = MockDeviceKitController(this).apply {
            enableMockKit()
            pairVirtualGlasses()
            simulatePowerOn()
            simulateUnfold()
            simulateDon()
        }
        audioManager = AudioSourceManager(this)
        voiceParser = VoiceCommandParser()
        qualityEvaluator = FrameQualityEvaluator()
        fieldExtractor = FieldExtractor()
        lineItemEngine = LineItemEngine()
        captureQueue = OfflineCaptureQueue(this)

        datSessionManager.initialize()
        datSessionManager.startSession()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                FieldCaptureDashboard(
                    datSessionManager = datSessionManager,
                    mockKitController = mockKitController,
                    audioManager = audioManager,
                    captureQueue = captureQueue,
                    voiceParser = voiceParser,
                    fieldExtractor = fieldExtractor,
                    lineItemEngine = lineItemEngine
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FieldCaptureDashboard(
    datSessionManager: DatSessionManager,
    mockKitController: MockDeviceKitController,
    audioManager: AudioSourceManager,
    captureQueue: OfflineCaptureQueue,
    voiceParser: VoiceCommandParser,
    fieldExtractor: FieldExtractor,
    lineItemEngine: LineItemEngine
) {
    val sessionState by datSessionManager.sessionState.collectAsState()
    val isOnline by captureQueue.isOnline.collectAsState()
    val queueCount by captureQueue.pendingQueueCount.collectAsState()

    var lastVoiceTranscript by remember { mutableStateOf("Listening: 'capture nameplate', 'capture damage [room] [surface]', 'note: [text]'...") }
    var audioFeedback by remember { mutableStateOf("Ready for technician walk-through.") }
    val capturedItems = remember { mutableStateListOf<String>() }
    var totalEstimateUsd by remember { mutableStateOf(0.0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.RemoveRedEye, contentDescription = null, tint = Color(0xFF00E5FF))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("FieldCapture DAT 1.0", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                },
                actions = {
                    // Network Badge
                    Surface(
                        color = if (isOnline) Color(0xFF2E7D32) else Color(0xFFC62828),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (isOnline) "ONLINE" else "OFFLINE ($queueCount)",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(12.dp)
        ) {
            // Glasses / Hardware Status Banner
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Meta Ray-Ban (MockDeviceKit)", fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            "STATUS: $sessionState",
                            color = when (sessionState) {
                                DatSessionManager.SessionState.STARTED -> Color(0xFF00E676)
                                DatSessionManager.SessionState.PAUSED -> Color(0xFFFFD600)
                                DatSessionManager.SessionState.DISCONNECTED, DatSessionManager.SessionState.RECOVERING -> Color(0xFFFF5252)
                                else -> Color.Gray
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        "Audio: Phone Mic (Auto-Fallback from Mock PCM)",
                        fontSize = 11.sp,
                        color = Color(0xFFB0BEC5)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Simulated Viewport / Video Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(Color(0xFF263238), shape = RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(42.dp), tint = Color(0xFF80DEEA))
                    Text("Live POV Feed: Meta Glasses Camera", color = Color.White, fontWeight = FontWeight.Medium)
                    Text("Quality Gate: Laplacian > 120 | Lum 38-225", fontSize = 11.sp, color = Color(0xFF80CBC4))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Audio & Voice Command Panel
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1A237E)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Mic, contentDescription = null, tint = Color(0xFF40C4FF))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tech Voice Recognition", fontWeight = FontWeight.SemiBold, color = Color.White, fontSize = 13.sp)
                    }
                    Text(lastVoiceTranscript, fontSize = 12.sp, color = Color(0xFFE0E0E0), modifier = Modifier.padding(vertical = 4.dp))
                    Text("System Feedback: $audioFeedback", fontSize = 11.sp, color = Color(0xFF69F0AE), fontWeight = FontWeight.Medium)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Lifecycle Simulation Controls (Pause / Resume / Disconnect / Toggle Offline)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = {
                        if (sessionState == DatSessionManager.SessionState.STARTED) {
                            datSessionManager.pauseSession("Tech paused")
                        } else {
                            datSessionManager.resumeSession()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Text(if (sessionState == DatSessionManager.SessionState.STARTED) "Pause Walk" else "Resume Walk", fontSize = 11.sp)
                }

                Button(
                    onClick = { datSessionManager.handleDeviceDropOff("Simulated RF attenuation in crawlspace") },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C)),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Text("Drop Signal", fontSize = 11.sp)
                }

                Button(
                    onClick = { captureQueue.simulateOfflineMode(isOnline) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100)),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Text(if (isOnline) "Kill Internet" else "Restore Net", fontSize = 11.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Captures & Estimate Summary
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Job Evidence & Line Items", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
                Text("Est. Total: $${String.format("%.2f", totalEstimateUsd)}", fontWeight = FontWeight.Bold, color = Color(0xFF00E676), fontSize = 14.sp)
            }

            Spacer(modifier = Modifier.height(4.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(capturedItems) { itemText ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF212121)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(itemText, modifier = Modifier.padding(8.dp), fontSize = 11.sp, color = Color.White)
                    }
                }
            }
        }
    }
}
