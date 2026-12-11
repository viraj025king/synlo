package com.synlo.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SynloApplication : Application(), DefaultLifecycleObserver {

    override fun onCreate() {
        super<Application>.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        isAppInForeground = true
        SynloNotificationService.clearAllAlertNotifications(this)
        val prefs = getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        val userId = prefs.getString("notif_user_id", "").orEmpty()
        val token = prefs.getString("token", "").orEmpty().ifBlank {
            prefs.getString("notif_token", "").orEmpty()
        }
        if (userId.isNotBlank() && token.isNotBlank()) {
            SynloNotificationService.start(this, userId, token)
            syncFcmToken(this, token, userId)
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        isAppInForeground = false
        // Cleanly disconnect foreground WebSocket when backgrounded & no call is active (unless fallback socket enabled or FCM unsynced)
        SynloNotificationService.disconnectForBackground(this)
    }

    companion object {
        @Volatile
        var isAppInForeground: Boolean = false
            private set

        private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun syncFcmToken(context: Context, authToken: String, userId: String = "") {
            if (authToken.isBlank()) return
            val appCtx = context.applicationContext
            runCatching {
                if (FirebaseApp.getApps(appCtx).isEmpty()) return
                FirebaseMessaging.getInstance().token.addOnSuccessListener { fcmTok ->
                    if (!fcmTok.isNullOrBlank()) {
                        val prefs = appCtx.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                        val resolvedUid = userId.ifBlank { prefs.getString("notif_user_id", "").orEmpty() }
                        prefs.edit().putString("fcm_token", fcmTok).apply()
                        appScope.launch {
                            for (attempt in 0 until 3) {
                                val ok = SynloApi.registerFcmToken(authToken, fcmTok)
                                if (ok) {
                                    if (resolvedUid.isNotBlank()) {
                                        prefs.edit().putBoolean("fcm_synced_$resolvedUid", true).apply()
                                    }
                                    break
                                }
                                delay(2500L)
                            }
                        }
                    }
                }
            }
        }
    }
}
