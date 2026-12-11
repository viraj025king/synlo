package com.synlo.app

import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SynloFirebaseMessagingService : FirebaseMessagingService() {

    private val fcmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val prefs = getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("fcm_token", token).apply()
        val authToken = prefs.getString("token", "").orEmpty().ifBlank {
            prefs.getString("notif_token", "").orEmpty()
        }
        val uid = prefs.getString("notif_user_id", "").orEmpty()
        if (authToken.isNotBlank()) {
            fcmScope.launch {
                val ok = SynloApi.registerFcmToken(authToken, token)
                if (ok && uid.isNotBlank()) {
                    prefs.edit().putBoolean("fcm_synced_$uid", true).apply()
                }
            }
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val type = data["type"].orEmpty()
        val prefs = getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        val myUserId = prefs.getString("notif_user_id", "").orEmpty()
        val authToken = prefs.getString("token", "").orEmpty().ifBlank {
            prefs.getString("notif_token", "").orEmpty()
        }

        when (type) {
            "message" -> {
                if (myUserId.isBlank() || authToken.isBlank()) return
                val roomCode = data["room_code"].orEmpty()
                val msgId = data["message_id"].orEmpty()
                val senderId = data["senderId"].orEmpty()
                val senderName = data["senderName"].orEmpty().ifBlank { "New Message" }
                val preview = data["preview"].orEmpty().ifBlank { "Sent you a message" }
                val ts = data["timestamp"].orEmpty()
                if (roomCode.isBlank()) return

                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "synlo:IncomingMessageWake")
                runCatching { wl.acquire(10_000L) }

                val alert = IncomingDmAlert(
                    roomCode = roomCode,
                    senderId = senderId,
                    senderName = senderName,
                    preview = preview,
                    messageId = msgId,
                    createdAt = ts
                )
                val isNotViewingRoom = CurrentForegroundRoom.activeRoomCode != roomCode
                val claimed = if (isNotViewingRoom) {
                    SynloNotificationService.tryClaimPushKey(applicationContext, msgId, roomCode, ts, preview)
                } else {
                    false
                }
                if (claimed) {
                    SynloLiveBus.emitDm(alert)
                    if (!SynloApplication.isAppInForeground) {
                        SynloNotificationService.postDmNotificationFromPush(
                            context = applicationContext,
                            roomCode = roomCode,
                            senderName = senderName,
                            preview = preview,
                            silentUpdate = false
                        )
                    }
                }

                fcmScope.launch {
                    try {
                        val repo = SynloRepository.get(applicationContext)
                        repo.recordBackgroundPushAlert(alert, myUserId)
                        if (authToken.isNotBlank()) {
                            runCatching {
                                val fresh = SynloApi.fetchMessages(roomCode, token = authToken, viewerId = myUserId, limit = 30)
                                repo.syncRoomMessagesFromServer(
                                    roomCode = roomCode,
                                    fresh = fresh,
                                    myId = myUserId,
                                    isActiveRoom = CurrentForegroundRoom.activeRoomCode == roomCode
                                )
                            }
                        }
                    } finally {
                        if (wl.isHeld) runCatching { wl.release() }
                    }
                }
            }

            "call" -> {
                if (myUserId.isBlank() || authToken.isBlank()) return
                val callerId = data["senderId"].orEmpty()
                val callerName = data["senderName"].orEmpty().ifBlank { "Friend" }
                val isVideo = data["isVideo"] == "true"

                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "synlo:IncomingCallWake")
                runCatching { wl.acquire(20_000L) }

                SynloCallHolder.get(applicationContext).onIncomingCallPushWake(
                    callerId = callerId,
                    callerName = callerName,
                    isVideo = isVideo
                )
                if (myUserId.isNotBlank() && authToken.isNotBlank()) {
                    SynloNotificationService.startForIncomingCallWake(
                        context = applicationContext,
                        userId = myUserId,
                        token = authToken,
                        callerName = callerName,
                        isVideo = isVideo
                    )
                }
            }

            "call_cancel" -> {
                val senderId = data["senderId"].orEmpty()
                val callMgr = SynloCallHolder.get(applicationContext)
                if (senderId.isBlank() || callMgr.peerUserId == senderId) {
                    callMgr.cleanup(saveLog = true)
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(9091)
                    if (!SynloApplication.isAppInForeground) {
                        SynloNotificationService.disconnectForBackground(applicationContext)
                    }
                }
            }
        }
    }
}
