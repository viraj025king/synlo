package com.synlo.app

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTED
}

class SynloCallManager(private val appContext: Context) {

    val eglBase: EglBase = EglBase.create()
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null

    var localVideoTrack by mutableStateOf<VideoTrack?>(null)
        private set
    var remoteVideoTrack by mutableStateOf<VideoTrack?>(null)
        private set

    var phase by mutableStateOf(CallPhase.IDLE)
        private set
    var peerUserId by mutableStateOf("")
        private set
    var peerName by mutableStateOf("")
        private set
    var isVideoCall by mutableStateOf(false)
        private set
    var isMuted by mutableStateOf(false)
        private set
    var isSpeakerOn by mutableStateOf(false)
        private set
    var isCameraOff by mutableStateOf(false)
        private set
    var connectedAtMillis by mutableLongStateOf(0L)
        private set

    private var ringtone: Ringtone? = null
    private val pendingRemoteIce = mutableListOf<IceCandidate>()

    private fun ensureFactory() {
        if (factory != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .createInitializationOptions()
        )
        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
    }

    private fun startRingtone() {
        stopRingtone()
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(appContext, uri)?.also { it.play() }
        }
    }

    private fun stopRingtone() {
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    private fun configureAudioMode(inCall: Boolean, speaker: Boolean) {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (inCall) {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.isSpeakerphoneOn = speaker
        } else {
            am.isSpeakerphoneOn = false
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    fun startOutgoingCall(targetId: String, targetName: String, video: Boolean) {
        if (phase != CallPhase.IDLE || targetId.isBlank()) return
        peerUserId = targetId
        peerName = targetName
        isVideoCall = video
        isMuted = false
        isCameraOff = false
        isSpeakerOn = video
        phase = CallPhase.OUTGOING_RINGING

        val invite = JSONObject()
            .put("type", "call_invite")
            .put("target_user_id", targetId)
            .put("is_video", video)
        SynloNotificationService.sendSignal(invite)
    }

    fun acceptIncomingCall() {
        if (phase != CallPhase.INCOMING_RINGING || peerUserId.isBlank()) return
        stopRingtone()
        isMuted = false
        isCameraOff = false
        isSpeakerOn = isVideoCall
        configureAudioMode(inCall = true, speaker = isSpeakerOn)
        setupPeerConnection(isVideoCall)

        val accept = JSONObject()
            .put("type", "call_accept")
            .put("target_user_id", peerUserId)
            .put("is_video", isVideoCall)
        SynloNotificationService.sendSignal(accept)
        phase = CallPhase.CONNECTED
        connectedAtMillis = System.currentTimeMillis()
    }

    fun rejectOrEndCall() {
        val target = peerUserId
        if (target.isNotBlank() && phase != CallPhase.IDLE) {
            val sigType = if (phase == CallPhase.INCOMING_RINGING) "call_reject" else "call_hangup"
            SynloNotificationService.sendSignal(
                JSONObject()
                    .put("type", sigType)
                    .put("target_user_id", target)
            )
        }
        cleanup()
    }

    fun handleSignal(msg: JSONObject) {
        val type = msg.optString("type", "")
        val fromId = msg.optString("from_user_id", "")
        val fromName = msg.optString("from_username", "Friend")

        when (type) {
            "call_invite" -> {
                if (phase != CallPhase.IDLE) {
                    SynloNotificationService.sendSignal(
                        JSONObject().put("type", "call_reject").put("target_user_id", fromId)
                    )
                    return
                }
                peerUserId = fromId
                peerName = fromName
                isVideoCall = msg.optBoolean("is_video", false)
                phase = CallPhase.INCOMING_RINGING
                startRingtone()
            }

            "call_accept" -> {
                if (phase == CallPhase.OUTGOING_RINGING && fromId == peerUserId) {
                    configureAudioMode(inCall = true, speaker = isSpeakerOn)
                    setupPeerConnection(isVideoCall)
                    phase = CallPhase.CONNECTED
                    connectedAtMillis = System.currentTimeMillis()
                    createAndSendOffer()
                }
            }

            "call_reject", "call_hangup" -> {
                if (fromId == peerUserId || peerUserId.isBlank()) {
                    cleanup()
                }
            }

            "webrtc_offer" -> {
                if (fromId != peerUserId) return
                val sdp = msg.optString("sdp", "")
                if (sdp.isBlank()) return
                if (peerConnection == null) setupPeerConnection(isVideoCall)
                peerConnection?.setRemoteDescription(
                    SimpleSdpObserver {
                        flushPendingIce()
                        createAndSendAnswer()
                    },
                    SessionDescription(SessionDescription.Type.OFFER, sdp)
                )
            }

            "webrtc_answer" -> {
                if (fromId != peerUserId) return
                val sdp = msg.optString("sdp", "")
                if (sdp.isBlank()) return
                peerConnection?.setRemoteDescription(
                    SimpleSdpObserver { flushPendingIce() },
                    SessionDescription(SessionDescription.Type.ANSWER, sdp)
                )
            }

            "webrtc_ice" -> {
                if (fromId != peerUserId) return
                val candidate = IceCandidate(
                    msg.optString("sdpMid", ""),
                    msg.optInt("sdpMLineIndex", 0),
                    msg.optString("candidate", "")
                )
                val pc = peerConnection
                if (pc != null && pc.remoteDescription != null) {
                    pc.addIceCandidate(candidate)
                } else {
                    pendingRemoteIce.add(candidate)
                }
            }
        }
    }

    private fun flushPendingIce() {
        val pc = peerConnection ?: return
        pendingRemoteIce.forEach { pc.addIceCandidate(it) }
        pendingRemoteIce.clear()
    }

    private fun setupPeerConnection(withVideo: Boolean) {
        ensureFactory()
        val f = factory ?: return

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        peerConnection = f.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", "webrtc_ice")
                        .put("target_user_id", peerUserId)
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                        .put("candidate", candidate.sdp)
                )
            }

            override fun onTrack(transceiver: org.webrtc.RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    remoteVideoTrack = track
                }
            }

            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { remoteVideoTrack = it }
            }

            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (newState == PeerConnection.IceConnectionState.DISCONNECTED ||
                    newState == PeerConnection.IceConnectionState.FAILED ||
                    newState == PeerConnection.IceConnectionState.CLOSED
                ) {
                    cleanup()
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
        })

        audioSource = f.createAudioSource(MediaConstraints())
        localAudioTrack = f.createAudioTrack("SYNLO_AUDIO", audioSource).apply { setEnabled(true) }
        peerConnection?.addTrack(localAudioTrack, listOf("SYNLO_STREAM"))

        if (withVideo) {
            val enumerator = Camera2Enumerator(appContext)
            val frontCam = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
            if (frontCam != null) {
                val capturer = enumerator.createCapturer(frontCam, null)
                if (capturer != null) {
                    videoCapturer = capturer
                    surfaceHelper = SurfaceTextureHelper.create("SynloCamThread", eglBase.eglBaseContext)
                    videoSource = f.createVideoSource(capturer.isScreencast)
                    capturer.initialize(surfaceHelper, appContext, videoSource!!.capturerObserver)
                    capturer.startCapture(640, 480, 24)
                    val vTrack = f.createVideoTrack("SYNLO_VIDEO", videoSource).apply { setEnabled(true) }
                    localVideoTrack = vTrack
                    peerConnection?.addTrack(vTrack, listOf("SYNLO_STREAM"))
                }
            }
        }
    }

    private fun createAndSendOffer() {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
        }
        pc.createOffer(object : SimpleSdpObserver({}) {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(SimpleSdpObserver({}), desc)
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", "webrtc_offer")
                        .put("target_user_id", peerUserId)
                        .put("sdp", desc.description)
                )
            }
        }, constraints)
    }

    private fun createAndSendAnswer() {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints()
        pc.createAnswer(object : SimpleSdpObserver({}) {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(SimpleSdpObserver({}), desc)
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", "webrtc_answer")
                        .put("target_user_id", peerUserId)
                        .put("sdp", desc.description)
                )
            }
        }, constraints)
    }

    fun toggleMute() {
        isMuted = !isMuted
        localAudioTrack?.setEnabled(!isMuted)
    }

    fun toggleSpeaker() {
        isSpeakerOn = !isSpeakerOn
        configureAudioMode(inCall = true, speaker = isSpeakerOn)
    }

    fun toggleCamera() {
        isCameraOff = !isCameraOff
        localVideoTrack?.setEnabled(!isCameraOff)
    }

    fun switchCamera() {
        runCatching { videoCapturer?.switchCamera(null) }
    }

    fun cleanup() {
        stopRingtone()
        configureAudioMode(inCall = false, speaker = false)
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceHelper?.dispose() }
        surfaceHelper = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        remoteVideoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { peerConnection?.close() }
        peerConnection = null
        pendingRemoteIce.clear()
        peerUserId = ""
        peerName = ""
        isVideoCall = false
        isMuted = false
        isSpeakerOn = false
        isCameraOff = false
        connectedAtMillis = 0L
        phase = CallPhase.IDLE
    }
}

private open class SimpleSdpObserver(
    private val onSet: () -> Unit
) : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription) {}
    override fun onSetSuccess() { onSet() }
    override fun onCreateFailure(err: String?) {}
    override fun onSetFailure(err: String?) {}
}
