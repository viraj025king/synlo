package com.synlo.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String
)

data class FriendItem(
    val friendId: String,
    val username: String,
    val displayName: String,
    val dmRoomCode: String
)

data class UnseenItem(
    val senderId: String,
    val username: String,
    val displayName: String,
    val dmRoomCode: String,
    val lastMessage: String
)

data class ChatMessage(
    val id: String,
    val roomCode: String,
    val senderId: String,
    val senderName: String,
    val content: String,
    val imageData: String,
    val createdAt: String
)

data class ActiveChatTarget(
    val code: String,
    val title: String,
    val badge: String,
    val isAnon: Boolean,
    val isUnseen: Boolean = false,
    val senderId: String? = null
)

data class OtpStartResult(
    val challengeId: String,
    val contactMasked: String,
    val code: String?
)

object SynloApi {
    const val BASE_URL = "https://synlo.onrender.com"
    const val WS_BASE_URL = "wss://synlo.onrender.com"

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun checkHealth(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$BASE_URL/health").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("Unavailable")
            val obj = JSONObject(resp.body?.string().orEmpty())
            obj.optString("storage", "ready")
        }
    }

    suspend fun startRegister(
        contact: String,
        username: String,
        displayName: String,
        password: String
    ): OtpStartResult = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("contact", contact.trim())
            .put("username", username.trim())
            .put("display_name", displayName.trim())
            .put("password", password)
        val req = Request.Builder()
            .url("$BASE_URL/api/auth/register/start")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = JSONObject(raw)
            if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Could not continue"))
            OtpStartResult(
                challengeId = obj.getString("challenge_id"),
                contactMasked = obj.optString("contact_masked", contact),
                code = if (obj.isNull("code")) null else obj.optString("code", "")
            )
        }
    }

    suspend fun verifyRegisterOtp(challengeId: String, otpCode: String): Pair<String, UserProfile> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("challenge_id", challengeId)
                .put("otp_code", otpCode.trim())
            val req = Request.Builder()
                .url("$BASE_URL/api/auth/register/verify")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = JSONObject(raw)
                if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Invalid code"))
                val token = obj.getString("token")
                val u = obj.getJSONObject("user")
                token to UserProfile(
                    id = u.getString("id"),
                    username = u.getString("username"),
                    displayName = u.getString("display_name")
                )
            }
        }

    suspend fun login(identifier: String, password: String): Pair<String, UserProfile> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("identifier", identifier.trim())
                .put("password", password)
            val req = Request.Builder()
                .url("$BASE_URL/api/auth/login")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = JSONObject(raw)
                if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Could not log in"))
                val token = obj.getString("token")
                val u = obj.getJSONObject("user")
                token to UserProfile(
                    id = u.getString("id"),
                    username = u.getString("username"),
                    displayName = u.getString("display_name")
                )
            }
        }

    suspend fun fetchAccountInbox(token: String): Triple<UserProfile, List<FriendItem>, List<UnseenItem>> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$BASE_URL/api/auth/me")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = JSONObject(raw)
                if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Session expired"))
                val u = obj.getJSONObject("user")
                val user = UserProfile(
                    id = u.getString("id"),
                    username = u.getString("username"),
                    displayName = u.getString("display_name")
                )
                Triple(user, parseFriends(obj.optJSONArray("friends")), parseUnseen(obj.optJSONArray("unseen")))
            }
        }

    suspend fun addFriend(token: String, username: String): Pair<List<FriendItem>, List<UnseenItem>> =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("username", username.trim())
            val req = Request.Builder()
                .url("$BASE_URL/api/friends")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = JSONObject(raw)
                if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Friend not found"))
                parseFriends(obj.optJSONArray("friends")) to parseUnseen(obj.optJSONArray("unseen"))
            }
        }

    suspend fun unseenAction(
        token: String,
        senderId: String,
        action: String
    ): Pair<List<FriendItem>, List<UnseenItem>> = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("sender_id", senderId)
            .put("action", action)
        val req = Request.Builder()
            .url("$BASE_URL/api/unseen/action")
            .addHeader("Authorization", "Bearer $token")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = JSONObject(raw)
            if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Action failed"))
            parseFriends(obj.optJSONArray("friends")) to parseUnseen(obj.optJSONArray("unseen"))
        }
    }

    suspend fun openAnonRoom(code: String): Pair<String, List<ChatMessage>> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("code", code.trim().uppercase())
        val req = Request.Builder()
            .url("$BASE_URL/api/anon-room")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = JSONObject(raw)
            if (!resp.isSuccessful) throw Exception(obj.optString("detail", "Room failed"))
            val roomCode = obj.getJSONObject("room").getString("code")
            roomCode to parseMessages(obj.optJSONArray("messages"))
        }
    }

    suspend fun fetchMessages(roomCode: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$BASE_URL/api/chats/$roomCode/messages")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = JSONObject(raw)
            parseMessages(obj.optJSONArray("messages"))
        }
    }

    fun connectRoomWs(
        roomCode: String,
        query: String,
        onOpen: () -> Unit,
        onMessage: (ChatMessage) -> Unit,
        onPresence: (Int) -> Unit,
        onClosed: () -> Unit
    ): WebSocket {
        val req = Request.Builder().url("$WS_BASE_URL/ws/$roomCode?$query").build()
        return client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                onOpen()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = JSONObject(text)
                when (obj.optString("type")) {
                    "message" -> {
                        val m = obj.optJSONObject("message") ?: return
                        onMessage(parseSingleMessage(m))
                    }
                    "presence" -> onPresence(obj.optInt("count", 1))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onClosed()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                onClosed()
            }
        })
    }

    suspend fun uriToCompressedDataUrl(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
        val original = input.use { BitmapFactory.decodeStream(it) } ?: return@withContext null
        val maxDim = 1024
        val ratio = minOf(maxDim.toFloat() / original.width, maxDim.toFloat() / original.height, 1f)
        val w = (original.width * ratio).toInt().coerceAtLeast(1)
        val h = (original.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(original, w, h, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        "data:image/jpeg;base64,$b64"
    }

    private fun parseFriends(arr: JSONArray?): List<FriendItem> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx ->
            val item = arr.getJSONObject(idx)
            FriendItem(
                friendId = item.getString("friend_id"),
                username = item.getString("username"),
                displayName = item.getString("display_name"),
                dmRoomCode = item.getString("dm_room_code")
            )
        }
    }

    private fun parseUnseen(arr: JSONArray?): List<UnseenItem> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx ->
            val item = arr.getJSONObject(idx)
            UnseenItem(
                senderId = item.getString("sender_id"),
                username = item.getString("username"),
                displayName = item.getString("display_name"),
                dmRoomCode = item.getString("dm_room_code"),
                lastMessage = item.optString("last_message", "Sent you a message")
            )
        }
    }

    private fun parseMessages(arr: JSONArray?): List<ChatMessage> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx -> parseSingleMessage(arr.getJSONObject(idx)) }
    }

    private fun parseSingleMessage(m: JSONObject): ChatMessage {
        return ChatMessage(
            id = m.optString("id", java.util.UUID.randomUUID().toString()),
            roomCode = m.optString("room_code", ""),
            senderId = m.optString("sender_id", ""),
            senderName = m.optString("sender_name", ""),
            content = m.optString("content", ""),
            imageData = m.optString("image_data", ""),
            createdAt = m.optString("created_at", "")
        )
    }
}
