package com.synlo.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SynloDirectReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        val roomCode = intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty()
        if (roomCode.isBlank()) return

        val prefs = context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
        val token = prefs.getString("token", "").orEmpty()
            .ifBlank { prefs.getString("notif_token", "").orEmpty() }
        val myUid = prefs.getString("notif_user_id", "").orEmpty()

        val replyText = if (action == ACTION_INLINE_REPLY) {
            RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(KEY_TEXT_REPLY)
                ?.toString()
                ?.trim()
        } else {
            null
        }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = SynloRepository.get(context.applicationContext)
                if (myUid.isNotBlank()) {
                    repo.markRoomRead(roomCode, myUid)
                }
                if (token.isNotBlank() && myUid.isNotBlank()) {
                    if (!replyText.isNullOrBlank()) {
                        SynloApi.sendQuickReplyAndRead(token, roomCode, replyText, myUid)
                    } else {
                        SynloApi.sendQuickReplyAndRead(token, roomCode, null, myUid)
                    }
                }
            } finally {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(roomCode.hashCode())
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_INLINE_REPLY = "com.synlo.app.ACTION_INLINE_REPLY"
        const val ACTION_MARK_READ = "com.synlo.app.ACTION_MARK_READ"
        const val EXTRA_ROOM_CODE = "extra_room_code"
        const val KEY_TEXT_REPLY = "key_text_reply"
    }
}
