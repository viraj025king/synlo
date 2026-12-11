package com.synlo.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class SynloNotificationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectJob: Job? = null
    @Volatile
    private var activeWs: WebSocket? = null
    @Volatile
    private var isSocketOpen: Boolean = false
    @Volatile
    private var activeUserId: String = ""
    @Volatile
    private var activeToken: String = ""
    private val seenPushKeys = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private val recentNoIdPushTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pendingOutgoingSignals = java.util.concurrent.ConcurrentLinkedDeque<Pair<Long, String>>()

    private val wsClient = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    override fun onCreate() {
        super.onCreate()
        instance = this
        SynloSfx.init(applicationContext)
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "ACTION_DECLINE_CALL") {
            SynloCallHolder.get(applicationContext).rejectOrEndCall()
            if (!SynloApplication.isAppInForeground) {
                disconnectIdleBackground()
            }
            return START_NOT_STICKY
        }
        val prefs = getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        if (intent?.action == ACTION_STOP) {
            prefs.edit().remove("notif_user_id").remove("notif_token").apply()
            disconnectIdleBackground()
            return START_NOT_STICKY
        }

        val userId = intent?.getStringExtra(EXTRA_USER_ID) ?: prefs.getString("notif_user_id", "").orEmpty()
        val token = intent?.getStringExtra(EXTRA_TOKEN) ?: prefs.getString("notif_token", "").orEmpty()

        if (userId.isBlank() || token.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        prefs.edit().putString("notif_user_id", userId).putString("notif_token", token).apply()

        if (intent?.action == ACTION_START_CALL_WAKE) {
            val callerName = intent.getStringExtra(EXTRA_CALLER_NAME).orEmpty().ifBlank { "Friend" }
            val isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)
            startForeground(FG_NOTIF_ID, buildForegroundServiceNotification())
            postIncomingCallNotification(callerName, isVideo)
            startSocketLoop(userId, token)
            return START_STICKY
        }

        startForeground(FG_NOTIF_ID, buildForegroundServiceNotification())
        startSocketLoop(userId, token)
        return START_STICKY
    }

    private fun buildForegroundServiceNotification(): android.app.Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Synlo")
            .setContentText("Connected for live messages & calls")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openPending)
            .build()
    }

    fun disconnectIdleBackground() {
        activeUserId = ""
        activeToken = ""
        isSocketOpen = false
        connectJob?.cancel()
        connectJob = null
        activeWs?.close(1000, "background_idle")
        activeWs = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startSocketLoop(userId: String, token: String) {
        if (connectJob?.isActive == true && activeUserId == userId && activeToken == token && activeWs != null) {
            return
        }
        activeUserId = userId
        activeToken = token
        isSocketOpen = false
        connectJob?.cancel()
        activeWs?.close(1000, "reconnect")
        activeWs = null
        connectJob = serviceScope.launch {
            while (isActive) {
                var currentWs: WebSocket? = null
                try {
                    val encodedToken = URLEncoder.encode(token, "UTF-8")
                    val req = Request.Builder()
                        .url("${SynloApi.WS_BASE_URL}/ws/user/$userId?token=$encodedToken")
                        .build()

                    var closedSignal = false
                    val ws = wsClient.newWebSocket(req, object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            isSocketOpen = true
                            val now = System.currentTimeMillis()
                            while (true) {
                                val next = pendingOutgoingSignals.pollFirst() ?: break
                                if ((now - next.first) <= 30_000L) {
                                    webSocket.send(next.second)
                                }
                            }
                            val callMgr = SynloCallHolder.get(applicationContext)
                            if (callMgr.phase == CallPhase.INCOMING_RINGING && callMgr.peerUserId.isNotBlank()) {
                                webSocket.send(
                                    JSONObject()
                                        .put("type", "call_ringing")
                                        .put("target_user_id", callMgr.peerUserId)
                                        .toString()
                                )
                            }
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            handleIncomingEvent(text)
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            isSocketOpen = false
                            closedSignal = true
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            isSocketOpen = false
                            closedSignal = true
                        }
                    })
                    currentWs = ws
                    activeWs = ws

                    while (isActive && !closedSignal) {
                        delay(3000)
                    }
                } catch (_: Exception) {
                } finally {
                    isSocketOpen = false
                    currentWs?.close(1000, "loop_exit")
                    if (activeWs === currentWs) {
                        activeWs = null
                    }
                }
                if (isActive) {
                    delay(4000)
                }
            }
        }
    }

    private fun handleIncomingEvent(raw: String) {
        if (raw == "pong") return
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val type = obj.optString("type", "")
        if (type.startsWith("call_") || type.startsWith("webrtc_")) {
            SynloCallHolder.get(applicationContext).handleSignal(obj) { callerName, isVideo ->
                postIncomingCallNotification(callerName, isVideo)
            }
            SynloLiveBus.emitSignal(obj)
            return
        }
        if (type == "new_dm_notification") {
            val roomCode = obj.optString("room_code", "")
            val msgId = obj.optString("message_id", obj.optString("id", ""))
            val createdAt = obj.optString("created_at", "")
            val previewCheck = obj.optString("preview", obj.optString("content", ""))
            if (!tryClaimPushKey(this, msgId, roomCode, createdAt, previewCheck)) {
                return
            }
            val senderName = obj.optString("sender_name", "New Message")
            val preview = obj.optString("preview", "Sent you a message")
            if (roomCode.isNotBlank() && CurrentForegroundRoom.activeRoomCode != roomCode) {
                SynloLiveBus.emitDm(
                    IncomingDmAlert(
                        roomCode = roomCode,
                        senderId = obj.optString("sender_id", ""),
                        senderName = senderName,
                        preview = preview,
                        messageId = msgId,
                        createdAt = createdAt
                    )
                )
                if (!SynloApplication.isAppInForeground) {
                    postDmNotification(roomCode, senderName, preview)
                }
            }
        }
    }

    private fun postDmNotification(roomCode: String, senderName: String, preview: String) {
        postDmNotificationFromPush(
            context = this,
            roomCode = roomCode,
            senderName = senderName,
            preview = preview,
            silentUpdate = false
        )
    }


    private fun buildIncomingCallNotification(callerName: String, isVideo: Boolean): android.app.Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val callChannel = NotificationChannel(
                "synlo_calls_v1",
                "Incoming Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen incoming voice and video calls"
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(callChannel)
        }

        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_incoming_call", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            9091,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val answerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_incoming_call", true)
            putExtra("accept_incoming_call", true)
        }
        val answerPending = PendingIntent.getActivity(
            this,
            9093,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val declineIntent = Intent(this, SynloNotificationService::class.java).apply {
            action = "ACTION_DECLINE_CALL"
        }
        val declinePending = PendingIntent.getService(
            this,
            9092,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val kind = if (isVideo) "Incoming Synlo video call" else "Incoming Synlo voice call"
        return NotificationCompat.Builder(this, "synlo_calls_v1")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(callerName)
            .setContentText(kind)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(pendingIntent, true)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePending)
            .addAction(android.R.drawable.ic_menu_call, "Answer", answerPending)
            .build()
    }

    private fun postIncomingCallNotification(callerName: String, isVideo: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(9091, buildIncomingCallNotification(callerName, isVideo))
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                "Synlo Connection Service",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
            }
            val msgChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "Direct Messages & Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
                val chimeUri = Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/${R.raw.synlo_msg_chime}")
                setSound(
                    chimeUri,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
            nm.createNotificationChannel(serviceChannel)
            nm.createNotificationChannel(msgChannel)
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        activeWs?.close(1000, "destroy")
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun sendRawJson(jsonText: String): Boolean {
        if (isSocketOpen && activeWs?.send(jsonText) == true) {
            return true
        }
        while (pendingOutgoingSignals.size >= 32) {
            pendingOutgoingSignals.pollFirst()
        }
        pendingOutgoingSignals.addLast(System.currentTimeMillis() to jsonText)
        val prefs = getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        val uid = prefs.getString("notif_user_id", "").orEmpty()
        val tok = prefs.getString("token", "").orEmpty().ifBlank { prefs.getString("notif_token", "").orEmpty() }
        if (uid.isNotBlank() && tok.isNotBlank()) {
            startSocketLoop(uid, tok)
            return true
        }
        return false
    }

    companion object {
        @Volatile
        private var instance: SynloNotificationService? = null

        fun sendSignal(payload: JSONObject): Boolean {
            return instance?.sendRawJson(payload.toString()) ?: false
        }

        const val CHANNEL_SERVICE = "synlo_bg_service"
        const val CHANNEL_MESSAGES = "synlo_dm_alerts_v2"
        const val FG_NOTIF_ID = 4041
        const val CALL_NOTIF_ID = 9091
        const val EXTRA_USER_ID = "user_id"

        fun clearAllAlertNotifications(context: Context) {
            runCatching {
                val appCtx = context.applicationContext
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val phase = SynloCallHolder.get(appCtx).phase
                val hasActiveCall = phase == CallPhase.INCOMING_RINGING ||
                    phase == CallPhase.OUTGOING_RINGING ||
                    phase == CallPhase.CONNECTING ||
                    phase == CallPhase.CONNECTED
                for (sbn in nm.activeNotifications) {
                    val isFgService = sbn.id == FG_NOTIF_ID
                    val isLiveCall = sbn.id == CALL_NOTIF_ID && hasActiveCall
                    if (!isFgService && !isLiveCall) {
                        nm.cancel(sbn.tag, sbn.id)
                    }
                }
            }
        }
        const val EXTRA_TOKEN = "token"
        const val EXTRA_CALLER_NAME = "caller_name"
        const val EXTRA_IS_VIDEO = "is_video"
        const val ACTION_STOP = "com.synlo.app.STOP_NOTIF_SERVICE"
        const val ACTION_START_CALL_WAKE = "com.synlo.app.START_CALL_WAKE"

        fun start(context: Context, userId: String, token: String) {
            if (userId.isBlank() || token.isBlank()) return
            val intent = Intent(context, SynloNotificationService::class.java).apply {
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_TOKEN, token)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun startForIncomingCallWake(
            context: Context,
            userId: String,
            token: String,
            callerName: String,
            isVideo: Boolean
        ) {
            if (userId.isBlank() || token.isBlank()) return
            val intent = Intent(context, SynloNotificationService::class.java).apply {
                action = ACTION_START_CALL_WAKE
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_TOKEN, token)
                putExtra(EXTRA_CALLER_NAME, callerName)
                putExtra(EXTRA_IS_VIDEO, isVideo)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun disconnectForBackground(context: Context) {
            val prefs = context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            val uid = prefs.getString("notif_user_id", "").orEmpty()
            val keepBg = prefs.getBoolean("keep_bg_socket", false)
            val fcmSynced = uid.isNotBlank() && prefs.getBoolean("fcm_synced_$uid", false)
            if (keepBg || !fcmSynced) return
            val callMgr = SynloCallHolder.get(context.applicationContext)
            if (callMgr.phase == CallPhase.IDLE || callMgr.phase == CallPhase.ENDED) {
                instance?.disconnectIdleBackground()
            }
        }

        private val sharedPushLock = Any()
        private val sharedSeenPushKeys = LinkedHashSet<String>()
        private val sharedNoIdPushTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()

        fun tryClaimPushKey(
            context: Context,
            msgId: String,
            roomCode: String,
            createdAt: String,
            preview: String
        ): Boolean {
            if (msgId.isNotBlank() || createdAt.isNotBlank()) {
                val dedupKey = if (msgId.isNotBlank()) "id:$msgId" else "$roomCode|$createdAt|$preview"
                synchronized(sharedPushLock) {
                    if (!sharedSeenPushKeys.add(dedupKey)) return false
                    while (sharedSeenPushKeys.size > 300) {
                        val first = sharedSeenPushKeys.firstOrNull() ?: break
                        sharedSeenPushKeys.remove(first)
                    }
                    val sp = context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                    val seenSet = sp.getStringSet("seen_push_keys", emptySet()) ?: emptySet()
                    if (dedupKey in seenSet) return false
                    val updatedSet = (seenSet.filter { !it.contains("||") }.takeLast(199) + dedupKey).toSet()
                    sp.edit().putStringSet("seen_push_keys", updatedSet).apply()
                    return true
                }
            }
            val burstKey = "$roomCode|$preview"
            val now = System.currentTimeMillis()
            val prev = sharedNoIdPushTimes.put(burstKey, now)
            if (prev != null && (now - prev) < 2500L) return false
            if (sharedNoIdPushTimes.size > 100) {
                sharedNoIdPushTimes.entries.removeIf { (now - it.value) > 10_000L }
            }
            return true
        }

        private fun decodeCircularAvatarBitmap(dataUrl: String?): Bitmap? {
            if (dataUrl.isNullOrBlank()) return null
            return runCatching {
                val raw = dataUrl.substringAfter("base64,", dataUrl)
                val bytes = Base64.decode(raw, Base64.DEFAULT)
                val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val size = 128
                val scaled = Bitmap.createScaledBitmap(src, size, size, true)
                val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(output)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                val rect = Rect(0, 0, size, size)
                canvas.drawARGB(0, 0, 0, 0)
                canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                canvas.drawBitmap(scaled, rect, rect, paint)
                if (scaled !== src) scaled.recycle()
                src.recycle()
                output
            }.getOrNull()
        }

        fun postDmNotificationFromPush(
            context: Context,
            roomCode: String,
            senderName: String,
            preview: String,
            silentUpdate: Boolean = false
        ) {
            val sp = context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            val mutedRooms = sp.getStringSet("muted_rooms_set", emptySet()) ?: emptySet()
            if (roomCode in mutedRooms) return

            val conv = runCatching {
                runBlocking { SynloDatabase.get(context.applicationContext).conversationDao().getByRoomCode(roomCode) }
            }.getOrNull()
            if (conv?.isMuted == true) return
            val effectivePreview = preview
            val avatarBmp = decodeCircularAvatarBitmap(conv?.peerAvatarData)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val msgChannel = NotificationChannel(
                    CHANNEL_MESSAGES,
                    "Direct Messages & Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableVibration(true)
                    val chimeUri = Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/${R.raw.synlo_msg_chime}")
                    setSound(
                        chimeUri,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                }
                nm.createNotificationChannel(msgChannel)
            }
            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_room_code", roomCode)
                putExtra("open_room_title", senderName)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                roomCode.hashCode(),
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val replyIntent = Intent(context, SynloDirectReplyReceiver::class.java).apply {
                action = SynloDirectReplyReceiver.ACTION_INLINE_REPLY
                putExtra(SynloDirectReplyReceiver.EXTRA_ROOM_CODE, roomCode)
            }
            val replyPending = PendingIntent.getBroadcast(
                context,
                roomCode.hashCode() + 17,
                replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            val remoteInput = RemoteInput.Builder(SynloDirectReplyReceiver.KEY_TEXT_REPLY)
                .setLabel("Reply to $senderName...")
                .build()
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Reply",
                replyPending
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(true)
                .build()

            val readIntent = Intent(context, SynloDirectReplyReceiver::class.java).apply {
                action = SynloDirectReplyReceiver.ACTION_MARK_READ
                putExtra(SynloDirectReplyReceiver.EXTRA_ROOM_CODE, roomCode)
            }
            val readPending = PendingIntent.getBroadcast(
                context,
                roomCode.hashCode() + 31,
                readIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val senderPerson = Person.Builder()
                .setName(senderName)
                .apply {
                    if (avatarBmp != null) setIcon(IconCompat.createWithBitmap(avatarBmp))
                }
                .build()
            val mePerson = Person.Builder().setName("You").build()
            val style = NotificationCompat.MessagingStyle(mePerson)
                .addMessage(effectivePreview, System.currentTimeMillis(), senderPerson)

            val builder = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(senderName)
                .setContentText(effectivePreview)
                .setStyle(style)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setOnlyAlertOnce(silentUpdate)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .addAction(replyAction)
                .addAction(android.R.drawable.ic_menu_view, "Mark Read", readPending)
            if (avatarBmp != null) {
                builder.setLargeIcon(avatarBmp)
            }
            runCatching { nm.notify(roomCode.hashCode(), builder.build()) }
        }

        fun stop(context: Context) {
            instance?.disconnectIdleBackground() ?: run {
                val prefs = context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                prefs.edit().remove("notif_user_id").remove("notif_token").apply()
            }
        }
    }
}

object CurrentForegroundRoom {
    @Volatile
    var activeRoomCode: String? = null
}


data class IncomingDmAlert(
    val roomCode: String,
    val senderId: String,
    val senderName: String,
    val preview: String,
    val messageId: String = "",
    val createdAt: String = ""
)

object SynloLiveBus {
    private val _callSignals = kotlinx.coroutines.flow.MutableSharedFlow<JSONObject>(extraBufferCapacity = 64)
    val callSignals = _callSignals
    fun emitSignal(obj: JSONObject) {
        _callSignals.tryEmit(obj)
    }

    private val _incomingDm = kotlinx.coroutines.flow.MutableSharedFlow<IncomingDmAlert>(extraBufferCapacity = 32)
    val incomingDm = _incomingDm
    fun emitDm(alert: IncomingDmAlert) {
        _incomingDm.tryEmit(alert)
    }
}
