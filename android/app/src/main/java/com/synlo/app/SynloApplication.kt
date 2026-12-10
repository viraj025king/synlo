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
import kotlinx.coroutines.launch

class SynloApplication : Application(), DefaultLifecycleObserver {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super<Application>.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        isAppInForeground = true
        val prefs = getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        val userId = prefs.getString("notif_user_id", "").orEmpty()
        val token = prefs.getString("token", "").orEmpty().ifBlank {
            prefs.getString("notif_token", "").orEmpty()
        }
        if (userId.isNotBlank() && token.isNotBlank()) {
            SynloNotificationService.start(this, userId, token)
            syncFcmTokenIfAvailable(token)
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        isAppInForeground = false
        // Cleanly disconnect foreground WebSocket when backgrounded & no call is active
        SynloNotificationService.disconnectForBackground(this)
    }

    private fun syncFcmTokenIfAvailable(authToken: String) {
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) return
            FirebaseMessaging.getInstance().token.addOnSuccessListener { fcmTok ->
                if (!fcmTok.isNullOrBlank()) {
                    getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString("fcm_token", fcmTok)
                        .apply()
                    appScope.launch {
                        SynloApi.registerFcmToken(authToken, fcmTok)
                    }
                }
            }
        }
    }

    companion object {
        @Volatile
        var isAppInForeground: Boolean = false
            private set
    }
}
