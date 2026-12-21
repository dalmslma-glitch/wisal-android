package com.wisal.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import org.webrtc.EglBase
import org.webrtc.SurfaceViewRenderer

class WisalWebRtcCallActivity : ComponentActivity() {
    private var engine: WisalWebRtcCallEngine? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var egl: EglBase? = null
    private var callId: String = ""
    private var video: Boolean = false
    private var peerName: String = "مكالمة وصال"
    private var caller: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        video = intent.getBooleanExtra(EXTRA_VIDEO, false)
        caller = intent.getBooleanExtra(EXTRA_CALLER, false)
        peerName = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "مكالمة وصال" }
        val permissions = if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else arrayOf(Manifest.permission.RECORD_AUDIO)
        if (callId.isBlank() || permissions.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            finish()
            return
        }
        WisalCalls.markActiveCall(callId)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        egl = EglBase.create()
        localRenderer = SurfaceViewRenderer(this).apply {
            init(egl!!.eglBaseContext, null)
            setEnableHardwareScaler(true)
            setMirror(true)
        }
        remoteRenderer = SurfaceViewRenderer(this).apply {
            init(egl!!.eglBaseContext, null)
            setEnableHardwareScaler(true)
            setMirror(false)
        }
        setContent {
            var state by remember { mutableStateOf("جارٍ تجهيز الاتصال…") }
            var micOn by remember { mutableStateOf(true) }
            var cameraOn by remember { mutableStateOf(video) }
            var speakerOn by remember { mutableStateOf(true) }
            var engineReady by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                engine = WisalWebRtcCallEngine(
                    this@WisalWebRtcCallActivity, callId, caller, video,
                    localRenderer!!, remoteRenderer!!,
                    onState = { state = it },
                    onError = { state = it }
                ).also { it.start(); engineReady = true }
            }
            DisposableEffect(Unit) {
                onDispose { engine?.finish() }
            }
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF25B86A), background = Color(0xFF07140D), surface = Color(0xFF10251A))) {
                Box(Modifier.fillMaxSize().background(Color(0xFF07140D))) {
                    if (video) {
                        AndroidView(factory = { remoteRenderer!! }, modifier = Modifier.fillMaxSize())
                    } else {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(shape = CircleShape, color = Color(0xFF1D7544), modifier = Modifier.size(148.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.CallEnd, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Text("وصال", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                    if (video) {
                        AndroidView(
                            factory = { localRenderer!! },
                            modifier = Modifier.align(Alignment.TopEnd).padding(top = 54.dp, end = 18.dp).size(width = 112.dp, height = 160.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(peerName, color = Color.White, style = MaterialTheme.typography.titleLarge)
                        Text(state, color = Color(0xFFD2E6D8), style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 42.dp, start = 20.dp, end = 20.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallControl(if (micOn) Icons.Default.Mic else Icons.Default.MicOff, if (micOn) "كتم" else "تشغيل الصوت") {
                            micOn = !micOn; engine?.setMicrophone(micOn)
                        }
                        if (video) {
                            CallControl(if (cameraOn) Icons.Default.Videocam else Icons.Default.VideocamOff, "الكاميرا") {
                                cameraOn = !cameraOn; engine?.setCamera(cameraOn)
                            }
                            CallControl(Icons.Default.Cameraswitch, "تبديل الكاميرا") { engine?.switchCamera() }
                        }
                        CallControl(Icons.Default.VolumeUp, if (speakerOn) "مكبر الصوت" else "السماعة") {
                            speakerOn = !speakerOn; engine?.setSpeaker(speakerOn)
                        }
                        FloatingActionButton(
                            onClick = { WisalCalls.updateStatus(callId, "ended"); engine?.finish(); finish() },
                            containerColor = Color(0xFFE53935),
                            contentColor = Color.White,
                            shape = CircleShape
                        ) { Icon(Icons.Default.CallEnd, contentDescription = "إنهاء المكالمة") }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        engine?.finish()
        localRenderer?.release()
        remoteRenderer?.release()
        egl?.release()
        super.onDestroy()
    }

    @Composable
    private fun CallControl(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FilledIconButton(onClick = onClick, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF244B35), contentColor = Color.White)) {
                Icon(icon, contentDescription = label)
            }
            Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }

    companion object {
        const val EXTRA_CALL_ID = "wisal_call_id"
        const val EXTRA_VIDEO = "wisal_call_video"
        const val EXTRA_CALLER = "wisal_call_caller"
        const val EXTRA_PEER_NAME = "wisal_call_peer_name"
    }
}
