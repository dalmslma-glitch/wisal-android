package com.wisal.app

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native WebRTC media engine for WISAL one-to-one calls.
 * Uses STUN by default and short-lived TURN credentials supplied by the WISAL Worker when configured.
 */
class WisalWebRtcCallEngine(
    private val context: Context,
    private val callId: String,
    private val isCaller: Boolean,
    private val videoEnabled: Boolean,
    private val localRenderer: SurfaceViewRenderer,
    private val remoteRenderer: SurfaceViewRenderer,
    private val onState: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)
    private val localUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var cameraEglBase: EglBase? = null
    private var callListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var candidateListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var remoteDescriptionReady = false
    private val queuedCandidates = mutableListOf<IceCandidate>()
    private var microphoneEnabled = true
    private var cameraEnabled = videoEnabled
    private var speakerEnabled = true

    fun start() {
        onState("جارٍ تجهيز الاتصال…")
        WisalCallSignaling.loadIceServers(context) { iceServers, turnAvailable ->
            if (closed.get()) return@loadIceServers
            if (!turnAvailable) onState("جارٍ الاتصال؛ قد يحتاج الاتصال إلى TURN لتحسين الوصول عبر بعض الشبكات.")
            initializePeer(iceServers)
        }
    }

    private fun initializePeer(iceServers: List<PeerConnection.IceServer>) {
        try {
            val options = PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()
            PeerConnectionFactory.initialize(options)
            factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
            val configuration = PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }
            peer = factory?.createPeerConnection(configuration, observer())
                ?: throw IllegalStateException("تعذر إنشاء قناة الاتصال.")
            prepareLocalMedia()
            observeSignaling()
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeaker(true)
            if (isCaller) createOffer()
            onState("بانتظار الطرف الآخر…")
        } catch (error: Exception) {
            onError(error.localizedMessage ?: "تعذر تهيئة مكالمة وصال.")
        }
    }

    private fun prepareLocalMedia() {
        val f = factory ?: return
        audioSource = f.createAudioSource(MediaConstraints())
        audioTrack = f.createAudioTrack("wisal-audio-$callId", audioSource).also {
            peer?.addTrack(it, listOf("wisal-stream-$callId"))
        }
        if (videoEnabled) {
            val enumerator = Camera2Enumerator(context)
            val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
            if (cameraName != null) {
                capturer = enumerator.createCapturer(cameraName, null) as? CameraVideoCapturer
                cameraEglBase = EglBase.create()
                textureHelper = SurfaceTextureHelper.create("WISAL-Camera", cameraEglBase!!.eglBaseContext)
                videoSource = f.createVideoSource(false)
                capturer?.initialize(textureHelper, context, videoSource?.capturerObserver)
                capturer?.startCapture(1280, 720, 24)
                videoTrack = f.createVideoTrack("wisal-video-$callId", videoSource).also {
                    it.addSink(localRenderer)
                    peer?.addTrack(it, listOf("wisal-stream-$callId"))
                }
                cameraEnabled = true
            }
        }
    }

    private fun observeSignaling() {
        callListener = WisalCallSignaling.observeCall(callId) { data ->
            if (closed.get() || data == null) return@observeCall
            val status = data["status"] as? String ?: "ringing"
            if (status in listOf("rejected", "missed", "ended")) {
                onState(if (status == "rejected") "تم رفض المكالمة" else if (status == "missed") "مكالمة فائتة" else "انتهت المكالمة")
                main.postDelayed({ if (!closed.get()) finish() }, 700)
                return@observeCall
            }
            if (isCaller) {
                val answer = data["answerSdp"] as? String
                if (!answer.isNullOrBlank() && peer?.remoteDescription == null) {
                    setRemoteDescription(SessionDescription.Type.ANSWER, answer)
                }
            } else {
                val offer = data["offerSdp"] as? String
                if (!offer.isNullOrBlank() && peer?.remoteDescription == null) {
                    setRemoteDescription(SessionDescription.Type.OFFER, offer) { createAnswer() }
                }
            }
        }
        candidateListener = WisalCallSignaling.observeRemoteCandidates(callId, localUid) { candidate, mid, index ->
            val ice = IceCandidate(mid, index, candidate)
            if (remoteDescriptionReady) peer?.addIceCandidate(ice) else queuedCandidates.add(ice)
        }
    }

    private fun createOffer() {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", videoEnabled.toString()))
        }
        peer?.createOffer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null) { onError("تعذر إنشاء عرض المكالمة."); return }
                peer?.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        WisalCallSignaling.publishDescription(callId, "offerSdp", description.description) { ok, error ->
                            if (!ok) onError(error ?: "تعذر إرسال عرض المكالمة.")
                        }
                    }
                    override fun onSetFailure(error: String?) { onError(error ?: "تعذر حفظ عرض المكالمة.") }
                    override fun onCreateSuccess(description: SessionDescription?) {}
                    override fun onCreateFailure(error: String?) {}
                }, description)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) { onError(error ?: "تعذر إنشاء عرض المكالمة.") }
            override fun onSetFailure(error: String?) {}
        }, constraints)
    }

    private fun createAnswer() {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", videoEnabled.toString()))
        }
        peer?.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null) { onError("تعذر إنشاء رد المكالمة."); return }
                peer?.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        WisalCallSignaling.publishDescription(callId, "answerSdp", description.description) { ok, error ->
                            if (!ok) onError(error ?: "تعذر إرسال رد المكالمة.")
                        }
                    }
                    override fun onSetFailure(error: String?) { onError(error ?: "تعذر حفظ رد المكالمة.") }
                    override fun onCreateSuccess(description: SessionDescription?) {}
                    override fun onCreateFailure(error: String?) {}
                }, description)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) { onError(error ?: "تعذر إنشاء رد المكالمة.") }
            override fun onSetFailure(error: String?) {}
        }, constraints)
    }

    private fun setRemoteDescription(type: SessionDescription.Type, sdp: String, afterSet: () -> Unit = {}) {
        peer?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteDescriptionReady = true
                queuedCandidates.toList().forEach { peer?.addIceCandidate(it) }
                queuedCandidates.clear()
                afterSet()
            }
            override fun onSetFailure(error: String?) { onError(error ?: "تعذر استقبال بيانات الطرف الآخر.") }
            override fun onCreateSuccess(description: SessionDescription?) {}
            override fun onCreateFailure(error: String?) {}
        }, SessionDescription(type, sdp))
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> main.post { onState("متصل") }
                PeerConnection.IceConnectionState.CHECKING -> main.post { onState("جارٍ ربط الصوت والفيديو…") }
                PeerConnection.IceConnectionState.FAILED -> main.post { onError("تعذر إنشاء الاتصال. قد تحتاج الشبكة إلى خادم TURN.") }
                PeerConnection.IceConnectionState.DISCONNECTED -> main.post { onState("انقطع الاتصال مؤقتًا؛ جارٍ إعادة المحاولة…") }
                else -> Unit
            }
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(candidate: IceCandidate?) {
            candidate ?: return
            WisalCallSignaling.addCandidate(callId, candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)
        }
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {
            stream?.videoTracks?.firstOrNull()?.let { main.post { it.addSink(remoteRenderer) } }
        }
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(channel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
            (receiver?.track() as? VideoTrack)?.let { track -> main.post { track.addSink(remoteRenderer) } }
        }
        override fun onTrack(transceiver: RtpTransceiver?) {
            (transceiver?.receiver?.track() as? VideoTrack)?.let { track -> main.post { track.addSink(remoteRenderer) } }
        }
        override fun onStandardizedIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState?) {}
    }

    fun setMicrophone(enabled: Boolean) {
        microphoneEnabled = enabled
        audioTrack?.setEnabled(enabled)
    }

    fun setCamera(enabled: Boolean) {
        cameraEnabled = enabled
        videoTrack?.setEnabled(enabled)
    }

    fun setSpeaker(enabled: Boolean) {
        speakerEnabled = enabled
        audioManager.isSpeakerphoneOn = enabled
    }

    fun switchCamera() {
        capturer?.switchCamera(null)
    }

    fun finish() {
        if (!closed.compareAndSet(false, true)) return
        callListener?.remove()
        candidateListener?.remove()
        runCatching { capturer?.stopCapture() }
        runCatching { videoTrack?.removeSink(localRenderer) }
        runCatching { videoTrack?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { capturer?.dispose() }
        runCatching { textureHelper?.dispose() }
        runCatching { cameraEglBase?.release() }
        runCatching { peer?.close(); peer?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { audioManager.isSpeakerphoneOn = false; audioManager.mode = AudioManager.MODE_NORMAL }
    }
}
