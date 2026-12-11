package com.synlo.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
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
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,   // Invite sent ("Calling..." -> "Ringing..." when peer acknowledges)
    INCOMING_RINGING,   // Incoming call on this device
    CONNECTING,         // Call accepted, negotiating WebRTC SDP/ICE
    CONNECTED,          // Active WebRTC media session with live timer
    ENDED               // Terminal state before resetting to IDLE
}

data class CallLogEntry(
    val id: String,
    val peerId: String,
    val peerName: String,
    val isVideo: Boolean,
    val direction: String, // "outgoing", "incoming", "missed"
    val timestampMs: Long,
    val durationSec: Long
)

object SynloCallHolder {
    @Volatile
    private var instance: SynloCallManager? = null

    fun get(context: Context): SynloCallManager {
        return instance ?: synchronized(this) {
            instance ?: SynloCallManager(context.applicationContext).also { instance = it }
        }
    }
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
    var isPeerDeviceRinging by mutableStateOf(false)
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
    var isPeerCameraOff by mutableStateOf(false)
        private set
    var incomingVideoUpgradePending by mutableStateOf(false)
        private set
    var outgoingVideoUpgradePending by mutableStateOf(false)
        private set
    var isMinimized by mutableStateOf(false)
        private set
    var connectedAtMillis by mutableLongStateOf(0L)
        private set

    val callHistory = mutableStateListOf<CallLogEntry>()

    private var currentDirection = "outgoing"
    private var ringtone: Ringtone? = null
    private val pendingRemoteIce = mutableListOf<IceCandidate>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ringTimeoutRunnable: Runnable? = null
    private var ringbackRunnable: Runnable? = null
    private var iceDisconnectRunnable: Runnable? = null
    private var endedResetRunnable: Runnable? = null
    private var isCleaningUp = false

    init {
        SynloSfx.init(appContext)
    }

    private val callScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var cachedIceServers: List<PeerConnection.IceServer> = defaultStunIceServers()
    @Volatile
    private var iceServersFetchedAtMs: Long = 0L

    private fun defaultStunIceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
    )

    private fun toWebRtcIceServers(configs: List<IceServerConfig>): List<PeerConnection.IceServer> {
        val list = configs.mapNotNull { cfg ->
            if (cfg.urls.isBlank()) null
            else PeerConnection.IceServer.builder(cfg.urls).apply {
                if (cfg.username.isNotBlank()) setUsername(cfg.username)
                if (cfg.credential.isNotBlank()) setPassword(cfg.credential)
            }.createIceServer()
        }
        return list.ifEmpty { defaultStunIceServers() }
    }

    private fun prefetchIceServers() {
        val now = System.currentTimeMillis()
        if ((now - iceServersFetchedAtMs) < 5 * 60_000L && cachedIceServers.size > 2) return
        val tok = appContext.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            .getString("token", "").orEmpty()
        callScope.launch {
            val fetched = SynloApi.fetchIceServers(tok)
            cachedIceServers = toWebRtcIceServers(fetched)
            iceServersFetchedAtMs = System.currentTimeMillis()
        }
    }

    private suspend fun fetchFreshIceServers(): List<PeerConnection.IceServer> {
        val now = System.currentTimeMillis()
        if ((now - iceServersFetchedAtMs) < 5 * 60_000L && iceServersFetchedAtMs > 0L) {
            return cachedIceServers
        }
        val tok = appContext.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            .getString("token", "").orEmpty()
        val fetched = withTimeoutOrNull(2500L) {
            SynloApi.fetchIceServers(tok)
        }
        if (fetched != null) {
            cachedIceServers = toWebRtcIceServers(fetched)
            iceServersFetchedAtMs = System.currentTimeMillis()
        }
        return cachedIceServers
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    private fun cancelEndedReset() {
        endedResetRunnable?.let { mainHandler.removeCallbacks(it) }
        endedResetRunnable = null
    }

    private fun scheduleEndedReset() {
        cancelEndedReset()
        val r = Runnable {
            if (phase == CallPhase.ENDED) {
                phase = CallPhase.IDLE
            }
            if (!SynloApplication.isAppInForeground) {
                SynloNotificationService.disconnectForBackground(appContext)
            }
        }
        endedResetRunnable = r
        mainHandler.postDelayed(r, 750L)
    }

    private fun scheduleRingTimeout(timeoutMs: Long = 45_000L) {
        cancelRingTimeout()
        val r = Runnable {
            if (phase == CallPhase.OUTGOING_RINGING) {
                rejectOrEndCall()
            } else if (phase == CallPhase.INCOMING_RINGING || phase == CallPhase.CONNECTING) {
                cleanup(saveLog = true)
            }
        }
        ringTimeoutRunnable = r
        mainHandler.postDelayed(r, timeoutMs)
    }

    private fun cancelRingTimeout() {
        ringTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        ringTimeoutRunnable = null
    }

    private fun scheduleIceDisconnectGrace() {
        cancelIceDisconnectGrace()
        val r = Runnable {
            if (phase == CallPhase.CONNECTED || phase == CallPhase.CONNECTING) {
                cleanup(saveLog = true)
            }
        }
        iceDisconnectRunnable = r
        mainHandler.postDelayed(r, 6_000L)
    }

    private fun cancelIceDisconnectGrace() {
        iceDisconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        iceDisconnectRunnable = null
    }

    init {
        loadCallHistory()
    }

    private fun persistCallHistory() {
        runCatching {
            val arr = JSONArray()
            callHistory.forEach { item ->
                arr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("peerId", item.peerId)
                        .put("peerName", item.peerName)
                        .put("isVideo", item.isVideo)
                        .put("direction", item.direction)
                        .put("timestampMs", item.timestampMs)
                        .put("durationSec", item.durationSec)
                )
            }
            appContext.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("call_history_json", arr.toString())
                .apply()
        }
    }

    private fun loadCallHistory() {
        runCatching {
            val sp = appContext.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            val arr = JSONArray(sp.getString("call_history_json", "[]") ?: "[]")
            callHistory.clear()
            val seenIds = HashSet<String>()
            var cleaned = false
            for (i in 0 until arr.length()) {
                runCatching {
                    val o = arr.getJSONObject(i)
                    val rawId = o.optString("id", "").trim()
                    val peerId = o.optString("peerId", "")
                    val direction = o.optString("direction", "outgoing")
                    val ts = o.optLong("timestampMs", System.currentTimeMillis())
                    val dur = o.optLong("durationSec", 0L)
                    // Skip exact duplicate double-logged entries created by earlier builds
                    val isExactDup = callHistory.any {
                        it.peerId == peerId &&
                            it.direction == direction &&
                            it.durationSec == dur &&
                            kotlin.math.abs(it.timestampMs - ts) < 1500L
                    }
                    if (isExactDup) {
                        cleaned = true
                        return@runCatching
                    }
                    var uniqueId = rawId.ifBlank { "call_${ts}_$i" }
                    if (!seenIds.add(uniqueId)) {
                        uniqueId = "${uniqueId}_$i"
                        seenIds.add(uniqueId)
                        cleaned = true
                    }
                    callHistory.add(
                        CallLogEntry(
                            id = uniqueId,
                            peerId = peerId,
                            peerName = o.optString("peerName", "Friend"),
                            isVideo = o.optBoolean("isVideo", false),
                            direction = direction,
                            timestampMs = ts,
                            durationSec = dur
                        )
                    )
                }
            }
            if (cleaned) {
                persistCallHistory()
            }
        }
    }

    private fun recordCallLog(direction: String, durationSec: Long) {
        if (peerUserId.isBlank()) return
        val entry = CallLogEntry(
            id = "call_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}",
            peerId = peerUserId,
            peerName = peerName.ifBlank { "Friend" },
            isVideo = isVideoCall,
            direction = direction,
            timestampMs = System.currentTimeMillis(),
            durationSec = durationSec
        )
        callHistory.add(0, entry)
        while (callHistory.size > 50) {
            callHistory.removeAt(callHistory.lastIndex)
        }
        persistCallHistory()
    }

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

    private fun startRingback() {
        cancelRingback()
        val run = object : Runnable {
            override fun run() {
                if (phase != CallPhase.OUTGOING_RINGING) return
                SynloSfx.play(appContext, SynloSfxType.CALL_RINGBACK, volume = 0.72f)
                mainHandler.postDelayed(this, 2900L)
            }
        }
        ringbackRunnable = run
        mainHandler.postDelayed(run, 380L)
    }

    private fun cancelRingback() {
        ringbackRunnable?.let { mainHandler.removeCallbacks(it) }
        ringbackRunnable = null
    }

    private fun cancelCallNotification() {
        runCatching {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancel(9091)
        }
    }

    private fun startRingtoneAndVibrate() {
        stopRingtone()
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(appContext, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                play()
            }
        }
        runCatching {
            val pattern = longArrayOf(0L, 650L, 450L, 650L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(pattern, 0)
                }
            }
        }
    }

    private fun stopRingtone() {
        cancelCallNotification()
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.cancel()
            } else {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.cancel()
            }
        }
    }

    private fun configureAudioMode(inCall: Boolean, speaker: Boolean) {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (inCall) {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (speaker) {
                    val speakerDev = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speakerDev != null) {
                        runCatching { am.setCommunicationDevice(speakerDev) }
                    }
                } else {
                    runCatching { am.clearCommunicationDevice() }
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = speaker
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.clearCommunicationDevice() }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = false
            }
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    fun setMinimizedState(minimized: Boolean) {
        isMinimized = minimized
    }

    fun startOutgoingCall(targetId: String, targetName: String, video: Boolean): Boolean {
        if ((phase != CallPhase.IDLE && phase != CallPhase.ENDED) || targetId.isBlank()) return false
        cancelEndedReset()
        peerUserId = targetId
        peerName = targetName
        isVideoCall = video
        currentDirection = "outgoing"
        isMuted = false
        isCameraOff = false
        isMinimized = false
        isSpeakerOn = video
        isPeerDeviceRinging = false
        phase = CallPhase.OUTGOING_RINGING

        val invite = JSONObject()
            .put("type", "call_invite")
            .put("target_user_id", targetId)
            .put("is_video", video)
        val sent = SynloNotificationService.sendSignal(invite)
        if (!sent) {
            cleanup(saveLog = false, immediateIdle = true)
            return false
        }
        startRingback()
        scheduleRingTimeout()
        prefetchIceServers()
        return true
    }

    fun onIncomingCallPushWake(callerId: String, callerName: String, isVideo: Boolean) {
        runOnMain {
            if (callerId.isBlank()) return@runOnMain
            if (phase != CallPhase.IDLE && phase != CallPhase.ENDED) return@runOnMain
            cancelEndedReset()
            peerUserId = callerId
            peerName = callerName.ifBlank { "Friend" }
            isVideoCall = isVideo
            currentDirection = "incoming"
            isMinimized = false
            isPeerDeviceRinging = false
            phase = CallPhase.INCOMING_RINGING
            startRingtoneAndVibrate()
            scheduleRingTimeout()
            prefetchIceServers()
        }
    }

    fun acceptIncomingCall() {
        runOnMain {
            if (phase != CallPhase.INCOMING_RINGING || peerUserId.isBlank()) return@runOnMain
            cancelRingTimeout()
            stopRingtone()
            isMuted = false
            isCameraOff = false
            isMinimized = false
            isSpeakerOn = isVideoCall
            phase = CallPhase.CONNECTING
            configureAudioMode(inCall = true, speaker = isSpeakerOn)
            val targetId = peerUserId
            val withVideo = isVideoCall
            callScope.launch {
                val servers = fetchFreshIceServers()
                withContext(Dispatchers.Main) {
                    if (phase == CallPhase.CONNECTING && peerUserId == targetId) {
                        setupPeerConnection(withVideo, servers)
                        val accept = JSONObject()
                            .put("type", "call_accept")
                            .put("target_user_id", targetId)
                            .put("is_video", withVideo)
                        SynloNotificationService.sendSignal(accept)
                    }
                }
            }
        }
    }

    fun rejectOrEndCall() {
        runOnMain {
            val target = peerUserId
            if (target.isNotBlank() && phase != CallPhase.IDLE && phase != CallPhase.ENDED) {
                val sigType = if (phase == CallPhase.INCOMING_RINGING) "call_reject" else "call_hangup"
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", sigType)
                        .put("target_user_id", target)
                )
            }
            cleanup(saveLog = true)
        }
    }

    fun handleSignal(
        msg: JSONObject,
        onIncomingAccepted: ((callerName: String, isVideo: Boolean) -> Unit)? = null
    ) {
        runOnMain {
            val type = msg.optString("type", "")
            val fromId = msg.optString("from_user_id", "")
            val fromName = msg.optString("from_username", "Friend").ifBlank { "Friend" }

            when (type) {
                "call_invite" -> {
                    if (fromId.isBlank()) return@runOnMain
                    // If FCM already woke this device for the same caller, acknowledge ringing cleanly
                    if (phase == CallPhase.INCOMING_RINGING && peerUserId == fromId) {
                        SynloNotificationService.sendSignal(
                            JSONObject()
                                .put("type", "call_ringing")
                                .put("target_user_id", fromId)
                        )
                        return@runOnMain
                    }
                    if (phase != CallPhase.IDLE && phase != CallPhase.ENDED) {
                        SynloNotificationService.sendSignal(
                            JSONObject().put("type", "call_reject").put("target_user_id", fromId)
                        )
                        return@runOnMain
                    }
                    cancelEndedReset()
                    peerUserId = fromId
                    peerName = fromName
                    isVideoCall = msg.optBoolean("is_video", false)
                    currentDirection = "incoming"
                    isMinimized = false
                    isPeerDeviceRinging = false
                    phase = CallPhase.INCOMING_RINGING
                    startRingtoneAndVibrate()
                    scheduleRingTimeout()
                    prefetchIceServers()
                    onIncomingAccepted?.invoke(fromName, isVideoCall)

                    // Send immediate ringing receipt back to caller
                    SynloNotificationService.sendSignal(
                        JSONObject()
                            .put("type", "call_ringing")
                            .put("target_user_id", fromId)
                    )
                }

                "call_ringing" -> {
                    if (phase == CallPhase.OUTGOING_RINGING && fromId == peerUserId) {
                        isPeerDeviceRinging = true
                    }
                }

                "call_accept" -> {
                    if (phase == CallPhase.OUTGOING_RINGING && fromId == peerUserId) {
                        cancelRingback()
                        cancelRingTimeout()
                        configureAudioMode(inCall = true, speaker = isSpeakerOn)
                        phase = CallPhase.CONNECTING
                        val targetId = peerUserId
                        val withVideo = isVideoCall
                        callScope.launch {
                            val servers = fetchFreshIceServers()
                            withContext(Dispatchers.Main) {
                                if (phase == CallPhase.CONNECTING && peerUserId == targetId) {
                                    setupPeerConnection(withVideo, servers)
                                    createAndSendOffer()
                                }
                            }
                        }
                    }
                }

                "call_reject", "call_hangup" -> {
                    if (phase != CallPhase.IDLE && phase != CallPhase.ENDED && fromId == peerUserId) {
                        cleanup(saveLog = true)
                    } else if (phase == CallPhase.IDLE || phase == CallPhase.ENDED) {
                        cancelCallNotification()
                    }
                }

                "webrtc_offer" -> {
                    if (fromId != peerUserId || phase == CallPhase.IDLE || phase == CallPhase.ENDED) return@runOnMain
                    val sdp = msg.optString("sdp", "")
                    if (sdp.isBlank()) return@runOnMain
                    if (peerConnection == null) setupPeerConnection(isVideoCall)
                    if (isVideoCall && localVideoTrack == null) startLocalVideoCaptureAndAttach()
                    peerConnection?.setRemoteDescription(
                        SimpleSdpObserver {
                            runOnMain {
                                flushPendingIce()
                                createAndSendAnswer()
                            }
                        },
                        SessionDescription(SessionDescription.Type.OFFER, sdp)
                    )
                }

                "call_video_request" -> {
                    if (fromId == peerUserId && phase == CallPhase.CONNECTED && !isVideoCall) {
                        incomingVideoUpgradePending = true
                        SynloSfx.play(appContext, SynloSfxType.VIDEO_UPGRADE_PING)
                    }
                }

                "call_video_decline" -> {
                    if (fromId == peerUserId) {
                        outgoingVideoUpgradePending = false
                    }
                }

                "call_video_accept" -> {
                    if (fromId == peerUserId && phase == CallPhase.CONNECTED) {
                        outgoingVideoUpgradePending = false
                        incomingVideoUpgradePending = false
                        isVideoCall = true
                        isCameraOff = false
                        isPeerCameraOff = false
                        isSpeakerOn = true
                        configureAudioMode(inCall = true, speaker = true)
                        startLocalVideoCaptureAndAttach()
                        createAndSendOffer()
                    }
                }

                "webrtc_cam_state" -> {
                    if (fromId == peerUserId && phase != CallPhase.IDLE && phase != CallPhase.ENDED) {
                        isPeerCameraOff = msg.optBoolean("camera_off", false)
                    }
                }

                "webrtc_answer" -> {
                    if (fromId != peerUserId || phase == CallPhase.IDLE || phase == CallPhase.ENDED) return@runOnMain
                    val sdp = msg.optString("sdp", "")
                    if (sdp.isBlank()) return@runOnMain
                    peerConnection?.setRemoteDescription(
                        SimpleSdpObserver {
                            runOnMain { flushPendingIce() }
                        },
                        SessionDescription(SessionDescription.Type.ANSWER, sdp)
                    )
                }

                "webrtc_ice" -> {
                    if (fromId != peerUserId || phase == CallPhase.IDLE || phase == CallPhase.ENDED) return@runOnMain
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
    }

    private fun flushPendingIce() {
        val pc = peerConnection ?: return
        pendingRemoteIce.forEach { pc.addIceCandidate(it) }
        pendingRemoteIce.clear()
    }

    private fun setupPeerConnection(
        withVideo: Boolean,
        iceServers: List<PeerConnection.IceServer> = cachedIceServers
    ) {
        ensureFactory()
        val f = factory ?: return

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        peerConnection = f.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                runOnMain {
                    if (peerUserId.isBlank()) return@runOnMain
                    SynloNotificationService.sendSignal(
                        JSONObject()
                            .put("type", "webrtc_ice")
                            .put("target_user_id", peerUserId)
                            .put("sdpMid", candidate.sdpMid)
                            .put("sdpMLineIndex", candidate.sdpMLineIndex)
                            .put("candidate", candidate.sdp)
                    )
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    runOnMain {
                        if (phase != CallPhase.IDLE) remoteVideoTrack = track
                    }
                }
            }

            override fun onAddStream(stream: MediaStream?) {
                val track = stream?.videoTracks?.firstOrNull()
                if (track != null) {
                    runOnMain {
                        if (phase != CallPhase.IDLE) remoteVideoTrack = track
                    }
                }
            }

            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                runOnMain {
                    when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            cancelIceDisconnectGrace()
                            if (phase == CallPhase.CONNECTING) {
                                phase = CallPhase.CONNECTED
                                if (connectedAtMillis == 0L) {
                                    connectedAtMillis = System.currentTimeMillis()
                                }
                                SynloSfx.play(appContext, SynloSfxType.CALL_CONNECTED, volume = 0.85f)
                            }
                        }
                        PeerConnection.IceConnectionState.DISCONNECTED -> scheduleIceDisconnectGrace()
                        PeerConnection.IceConnectionState.FAILED,
                        PeerConnection.IceConnectionState.CLOSED -> cleanup(saveLog = true)
                        else -> {}
                    }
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
            startLocalVideoCaptureAndAttach()
        }
    }

    private fun startLocalVideoCaptureAndAttach() {
        if (localVideoTrack != null) {
            localVideoTrack?.setEnabled(!isCameraOff)
            return
        }
        ensureFactory()
        val f = factory ?: return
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

    fun requestVideoUpgrade() {
        runOnMain {
            if (phase == CallPhase.CONNECTED && !isVideoCall && !outgoingVideoUpgradePending && peerUserId.isNotBlank()) {
                outgoingVideoUpgradePending = true
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", "call_video_request")
                        .put("target_user_id", peerUserId)
                )
            }
        }
    }

    fun respondToVideoUpgrade(accept: Boolean) {
        runOnMain {
            incomingVideoUpgradePending = false
            val target = peerUserId
            if (target.isBlank()) return@runOnMain
            if (!accept) {
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", "call_video_decline")
                        .put("target_user_id", target)
                )
                return@runOnMain
            }
            if (phase == CallPhase.CONNECTED) {
                isVideoCall = true
                isCameraOff = false
                isPeerCameraOff = false
                isSpeakerOn = true
                configureAudioMode(inCall = true, speaker = true)
                startLocalVideoCaptureAndAttach()
                SynloNotificationService.sendSignal(
                    JSONObject()
                        .put("type", "call_video_accept")
                        .put("target_user_id", target)
                )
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
                runOnMain {
                    val activePc = peerConnection ?: return@runOnMain
                    if (peerUserId.isBlank()) return@runOnMain
                    activePc.setLocalDescription(SimpleSdpObserver({}), desc)
                    SynloNotificationService.sendSignal(
                        JSONObject()
                            .put("type", "webrtc_offer")
                            .put("target_user_id", peerUserId)
                            .put("sdp", desc.description)
                    )
                }
            }
        }, constraints)
    }

    private fun createAndSendAnswer() {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints()
        pc.createAnswer(object : SimpleSdpObserver({}) {
            override fun onCreateSuccess(desc: SessionDescription) {
                runOnMain {
                    val activePc = peerConnection ?: return@runOnMain
                    if (peerUserId.isBlank()) return@runOnMain
                    activePc.setLocalDescription(SimpleSdpObserver({}), desc)
                    SynloNotificationService.sendSignal(
                        JSONObject()
                            .put("type", "webrtc_answer")
                            .put("target_user_id", peerUserId)
                            .put("sdp", desc.description)
                    )
                }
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
        val target = peerUserId
        if (target.isNotBlank()) {
            SynloNotificationService.sendSignal(
                JSONObject()
                    .put("type", "webrtc_cam_state")
                    .put("target_user_id", target)
                    .put("camera_off", isCameraOff)
            )
        }
    }

    fun switchCamera() {
        runCatching { videoCapturer?.switchCamera(null) }
    }

    fun cleanup(saveLog: Boolean = false, immediateIdle: Boolean = false) {
        runOnMain {
            if (isCleaningUp) return@runOnMain
            if ((phase == CallPhase.IDLE || phase == CallPhase.ENDED) && peerConnection == null && peerUserId.isBlank()) {
                stopRingtone()
                if (immediateIdle) phase = CallPhase.IDLE
                return@runOnMain
            }
            isCleaningUp = true
            try {
                cancelRingback()
                cancelRingTimeout()
                cancelIceDisconnectGrace()
                cancelEndedReset()
                val wasActiveOrConnecting = phase == CallPhase.CONNECTED ||
                    phase == CallPhase.CONNECTING ||
                    phase == CallPhase.OUTGOING_RINGING ||
                    phase == CallPhase.INCOMING_RINGING
                if (saveLog && peerUserId.isNotBlank()) {
                    val dur = if (connectedAtMillis > 0L) (System.currentTimeMillis() - connectedAtMillis) / 1000L else 0L
                    val dir = when {
                        currentDirection == "incoming" && connectedAtMillis == 0L -> "missed"
                        else -> currentDirection
                    }
                    recordCallLog(dir, dur)
                }
                peerUserId = ""
                peerName = ""
                isPeerDeviceRinging = false
                if (!immediateIdle && wasActiveOrConnecting) {
                    phase = CallPhase.ENDED
                    scheduleEndedReset()
                } else {
                    phase = CallPhase.IDLE
                }
                stopRingtone()
                configureAudioMode(inCall = false, speaker = false)
                if (!immediateIdle && wasActiveOrConnecting) {
                    SynloSfx.play(appContext, SynloSfxType.CALL_ENDED, volume = 0.9f)
                }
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
                isVideoCall = false
                isMuted = false
                isSpeakerOn = false
                isCameraOff = false
                isPeerCameraOff = false
                incomingVideoUpgradePending = false
                outgoingVideoUpgradePending = false
                isMinimized = false
                connectedAtMillis = 0L
                currentDirection = "outgoing"
            } finally {
                isCleaningUp = false
            }
        }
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
