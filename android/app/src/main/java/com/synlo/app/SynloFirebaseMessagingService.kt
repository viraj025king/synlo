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
        if (authToken.isNotBlank()) {
            fcmScope.launch {
                SynloApi.registerFcmToken(authToken, token)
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
                val roomCode = data["room_code"].orEmpty()
                val msgId = data["message_id"].orEmpty()
                val senderId = data["senderId"].orEmpty()
                val senderName = data["senderName"].orEmpty().ifBlank { "New Message" }
                val preview = data["preview"].orEmpty().ifBlank { "Sent you a message" }
                val ts = data["timestamp"].orEmpty()
                if (roomCode.isBlank()) return

                fcmScope.launch {
                    val repo = SynloRepository.get(applicationContext)
                    val alert = IncomingDmAlert(
                        roomCode = roomCode,
                        senderId = senderId,
                        senderName = senderName,
                        preview = preview,
                        messageId = msgId,
                        createdAt = ts
                    )
                    repo.recordBackgroundPushAlert(alert, myUserId)
                    if (authToken.isNotBlank()) {
                        runCatching {
                            val fresh = SynloApi.fetchMessages(roomCode, token = authToken, viewerId = myUserId)
                            repo.syncRoomMessagesFromServer(
                                roomCode = roomCode,
                                fresh = fresh,
                                myId = myUserId,
                                isActiveRoom = CurrentForegroundRoom.activeRoomCode == roomCode
                            )
                        }
                    }
                    if (CurrentForegroundRoom.activeRoomCode != roomCode) {
                        SynloLiveBus.emitDm(alert)
                        SynloNotificationService.postDmNotificationFromPush(
                            context = applicationContext,
                            roomCode = roomCode,
                            senderName = senderName,
                            preview = preview
                        )
                    }
                }
            }

            "call" -> {
                val callerId = data["senderId"].orEmpty()
                val callerName = data["senderName"].orEmpty().ifBlank { "Friend" }
                val isVideo = data["isVideo"] == "true"

                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "synlo:IncomingCallWake")
                runCatching { wl.acquire(15_000L) }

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
