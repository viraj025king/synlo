package com.synlo.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

data class AppUpdateInfo(
    val versionName: String,
    val releaseNotes: String,
    val releaseHtmlUrl: String,
    val directApkUrl: String = "",
    val apkSizeBytes: Long = 0L,
    val apkFileName: String = ""
)

data class IceServerConfig(
    val urls: String,
    val username: String = "",
    val credential: String = ""
)

data class UserProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val uid: String = "",
    val bio: String = "",
    val avatarData: String = "",
    val publicKey: String = ""
)

data class FriendItem(
    val friendId: String,
    val username: String,
    val displayName: String,
    val dmRoomCode: String,
    val uid: String = "",
    val bio: String = "",
    val avatarData: String = "",
    val publicKey: String = ""
)

data class UnseenItem(
    val senderId: String,
    val username: String,
    val displayName: String,
    val dmRoomCode: String,
    val preview: String = "",
    val updatedAt: String = "",
    val uid: String = "",
    val avatarData: String = "",
    val publicKey: String = ""
)

enum class DeliveryState {
    SENT,       // Single gray tick: sent from this device
    DELIVERED,  // Double gray tick: received by server / peer
    SEEN        // Double purple tick: seen by recipient
}

data class ChatMessage(
    val id: String,
    val roomCode: String,
    val senderId: String,
    val senderName: String,
    val content: String,
    val imageData: String,
    val createdAt: String,
    val deliveryState: DeliveryState = DeliveryState.DELIVERED,
    val clientNonce: String = "",
    val deletedForAll: Boolean = false,
    val reactionsJson: String = "{}",
    val replyToId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    val audioData: String = "",
    val audioDurationMs: Long = 0L,
    val audioWaveform: String = "",
    val videoUrl: String = "",
    val videoThumb: String = "",
    val videoDurationMs: Long = 0L
)

data class ActiveChatTarget(
    val code: String,
    val title: String,
    val badge: String,
    val isAnon: Boolean,
    val isUnseen: Boolean = false,
    val senderId: String? = null,
    val avatarData: String = ""
)

data class OtpStartResult(
    val challengeId: String,
    val contactMasked: String,
    val code: String?
)

data class PreloadedDashboard(
    val user: UserProfile,
    val friends: List<FriendItem>,
    val unseen: List<UnseenItem>,
    val roomMessages: Map<String, List<ChatMessage>>
)

object SynloApi {
    const val BASE_URL = "https://synlo.onrender.com"
    const val WS_BASE_URL = "wss://synlo.onrender.com"

    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val reqWithVer = chain.request().newBuilder()
                .header("X-App-Version", BuildConfig.VERSION_NAME)
                .build()
            chain.proceed(reqWithVer)
        }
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
        displayName: String,
        password: String
    ): OtpStartResult = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("contact", contact.trim())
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
                token to parseUserProfile(u)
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
                token to parseUserProfile(u)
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
                val user = parseUserProfile(u)
                Triple(user, parseFriends(obj.optJSONArray("friends")), parseUnseen(obj.optJSONArray("unseen")))
            }
        }

    suspend fun preloadDashboardData(token: String): PreloadedDashboard = coroutineScope {
        val (user, friends, unseen) = fetchAccountInbox(token)
        val roomCodes = (friends.map { it.dmRoomCode } + unseen.map { it.dmRoomCode })
            .distinct()
            .take(10)
        val preloadedPairs = roomCodes.map { code ->
            async(Dispatchers.IO) {
                val msgs = try {
                    fetchMessages(code, token = token, viewerId = user.id, limit = 35)
                } catch (_: Exception) {
                    emptyList()
                }
                code to msgs
            }
        }.awaitAll()
        PreloadedDashboard(
            user = user,
            friends = friends,
            unseen = unseen,
            roomMessages = preloadedPairs.toMap()
        )
    }

    suspend fun fetchIceServers(token: String = ""): List<IceServerConfig> = withContext(Dispatchers.IO) {
        val defaults = listOf(
            IceServerConfig("stun:stun.l.google.com:19302"),
            IceServerConfig("stun:stun1.l.google.com:19302")
        )
        runCatching {
            val builder = Request.Builder().url("$BASE_URL/ice-servers").get()
            if (token.isNotBlank()) {
                builder.addHeader("Authorization", "Bearer $token")
            }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use defaults
                val obj = JSONObject(resp.body?.string().orEmpty())
                val arr = obj.optJSONArray("iceServers") ?: return@use defaults
                val parsed = mutableListOf<IceServerConfig>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val u = item.optString("urls", "").trim()
                    if (u.isNotBlank()) {
                        parsed.add(
                            IceServerConfig(
                                urls = u,
                                username = item.optString("username", ""),
                                credential = item.optString("credential", "")
                            )
                        )
                    }
                }
                parsed.ifEmpty { defaults }
            }
        }.getOrDefault(defaults)
    }

    suspend fun uploadPublicKey(token: String, publicKey: String): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank() || publicKey.isBlank()) return@withContext false
        runCatching {
            val payload = JSONObject().put("public_key", publicKey)
            val req = Request.Builder()
                .url("$BASE_URL/users/keys")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun fetchPeerPublicKey(token: String, userId: String): String = withContext(Dispatchers.IO) {
        if (token.isBlank() || userId.isBlank()) return@withContext ""
        runCatching {
            val req = Request.Builder()
                .url("$BASE_URL/users/$userId/keys")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val obj = JSONObject(resp.body?.string().orEmpty())
                obj.optString("public_key", "")
            }
        }.getOrDefault("")
    }

    suspend fun registerFcmToken(token: String, fcmToken: String): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank() || fcmToken.isBlank()) return@withContext false
        runCatching {
            val payload = JSONObject().put("fcm_token", fcmToken.trim())
            val req = Request.Builder()
                .url("$BASE_URL/api/users/fcm-token")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun deleteAccount(token: String): Unit = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$BASE_URL/api/auth/account")
            .addHeader("Authorization", "Bearer $token")
            .delete()
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            if (!resp.isSuccessful) {
                throw Exception(obj.optString("detail", "Could not delete account"))
            }
        }
    }


    suspend fun updateProfile(
        token: String,
        username: String,
        bio: String,
        avatarData: String? = null
    ): UserProfile =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("username", username.trim())
                .put("bio", bio.trim())
            if (avatarData != null) {
                payload.put("avatar_data", avatarData)
            }
            val body = payload.toString().toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("$BASE_URL/api/profile/update")
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                if (!resp.isSuccessful) {
                    throw IllegalStateException(obj.optString("detail", "Could not update profile"))
                }
                val u = obj.getJSONObject("user")
                parseUserProfile(u)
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

    suspend fun fetchMessages(
        roomCode: String,
        token: String = "",
        viewerId: String = "",
        limit: Int = 200
    ): List<ChatMessage> = withContext(Dispatchers.IO) {
        val urlBuilder = StringBuilder("$BASE_URL/api/chats/$roomCode/messages?limit=$limit")
        if (viewerId.isNotBlank()) {
            val encodedViewer = java.net.URLEncoder.encode(viewerId, "UTF-8")
            urlBuilder.append("&viewer_id=").append(encodedViewer)
        }
        val builder = Request.Builder().url(urlBuilder.toString()).get()
        if (token.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $token")
        }
        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = JSONObject(raw)
            parseMessages(obj.optJSONArray("messages"))
        }
    }

    suspend fun deleteMessage(
        messageId: String,
        mode: String,
        token: String = "",
        actorId: String = ""
    ): Boolean = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("mode", mode)
            .put("actor_id", actorId)
        val builder = Request.Builder()
            .url("$BASE_URL/api/messages/$messageId/delete")
            .post(payload.toString().toRequestBody(jsonMediaType))
        if (token.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $token")
        }
        client.newCall(builder.build()).execute().use { resp ->
            resp.isSuccessful
        }
    }

    fun connectRoomWs(
        roomCode: String,
        query: String,
        onOpen: () -> Unit,
        onMessage: (ChatMessage) -> Unit,
        onPresence: (Int) -> Unit,
        onSeenReceipt: (String) -> Unit,
        onMessageDeleted: (String) -> Unit = {},
        onTyping: (clientId: String, senderName: String, isTyping: Boolean) -> Unit = { _, _, _ -> },
        onReaction: (messageId: String, reactionsJson: String) -> Unit = { _, _ -> },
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
                    "read", "seen" -> {
                        val readerId = obj.optString("reader_id", obj.optString("user_id", ""))
                        onSeenReceipt(readerId)
                    }
                    "message_deleted" -> {
                        val deletedId = obj.optString("message_id", "")
                        if (deletedId.isNotEmpty()) onMessageDeleted(deletedId)
                    }
                    "typing" -> {
                        val cid = obj.optString("client_id", "")
                        val sName = obj.optString("sender_name", "")
                        val typing = obj.optBoolean("is_typing", false)
                        if (cid.isNotBlank()) onTyping(cid, sName, typing)
                    }
                    "reaction" -> {
                        val mid = obj.optString("message_id", "")
                        val rJson = obj.optString("reactions_json", "{}")
                        if (mid.isNotBlank()) onReaction(mid, rJson)
                    }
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

    fun mediaHttpClient(): OkHttpClient = client

    fun absoluteMediaUrl(pathOrUrl: String): String {
        val clean = pathOrUrl.trim()
        return if (clean.startsWith("http://") || clean.startsWith("https://")) clean
        else "$BASE_URL${if (clean.startsWith("/")) clean else "/$clean"}"
    }

    suspend fun uploadVideoFile(token: String, videoFile: java.io.File): String = withContext(Dispatchers.IO) {
        val bytes = videoFile.readBytes()
        val body = bytes.toRequestBody("video/mp4".toMediaType())
        val req = Request.Builder()
            .url("$BASE_URL/api/media/upload")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Content-Type", "video/mp4")
            .post(body)
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = runCatching { JSONObject(raw).optString("detail", "") }.getOrNull().orEmpty()
                throw Exception(detail.ifBlank { "Video upload failed (${resp.code})" })
            }
            val obj = JSONObject(raw)
            val url = obj.optString("media_url", "")
            if (url.isBlank()) throw IllegalStateException("Empty media URL returned")
            url
        }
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

    suspend fun uriToAvatarDataUrl(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
        val original = input.use { BitmapFactory.decodeStream(it) } ?: return@withContext null
        val side = minOf(original.width, original.height).coerceAtLeast(1)
        val x = ((original.width - side) / 2).coerceAtLeast(0)
        val y = ((original.height - side) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(original, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, 320, 320, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
        if (cropped !== original) cropped.recycle()
        if (scaled !== cropped && scaled !== original) scaled.recycle()
        original.recycle()
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        "data:image/jpeg;base64,$b64"
    }

    private fun parseUserProfile(u: JSONObject): UserProfile {
        val uname = u.optString("username", "")
        return UserProfile(
            id = u.getString("id"),
            username = uname,
            displayName = u.optString("display_name", uname).ifBlank { uname },
            uid = u.optString("uid", ""),
            bio = u.optString("bio", ""),
            avatarData = u.optString("avatar_data", ""),
            publicKey = u.optString("public_key", "")
        )
    }

    private fun parseFriends(arr: JSONArray?): List<FriendItem> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx ->
            val item = arr.getJSONObject(idx)
            FriendItem(
                friendId = item.getString("friend_id"),
                username = item.getString("username"),
                displayName = item.getString("display_name"),
                dmRoomCode = item.getString("dm_room_code"),
                uid = item.optString("uid", ""),
                bio = item.optString("bio", ""),
                avatarData = item.optString("avatar_data", ""),
                publicKey = item.optString("public_key", "")
            )
        }
    }

    private fun parseUnseen(arr: JSONArray?): List<UnseenItem> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx ->
            val item = arr.getJSONObject(idx)
            val rawLast = item.optString("last_message", "Sent you a message")
            val cleanLast = if (rawLast.startsWith("synlo_e2ee:v1:")) "New message" else rawLast
            UnseenItem(
                senderId = item.getString("sender_id"),
                username = item.getString("username"),
                displayName = item.getString("display_name"),
                dmRoomCode = item.getString("dm_room_code"),
                preview = cleanLast,
                updatedAt = item.optString("updated_at", ""),
                uid = item.optString("uid", ""),
                avatarData = item.optString("avatar_data", ""),
                publicKey = item.optString("public_key", "")
            )
        }
    }

    private fun parseMessages(arr: JSONArray?): List<ChatMessage> {
        if (arr == null) return emptyList()
        return List(arr.length()) { idx -> parseSingleMessage(arr.getJSONObject(idx)) }
    }

    private fun parseSingleMessage(m: JSONObject): ChatMessage {
        val isSeenFlag = m.optBoolean("seen", false) || m.optString("status") == "seen"
        return ChatMessage(
            id = m.optString("id", java.util.UUID.randomUUID().toString()),
            roomCode = m.optString("room_code", ""),
            senderId = m.optString("sender_id", ""),
            senderName = m.optString("sender_name", ""),
            content = m.optString("content", ""),
            imageData = m.optString("image_data", ""),
            createdAt = m.optString("created_at", ""),
            deliveryState = if (isSeenFlag) DeliveryState.SEEN else DeliveryState.DELIVERED,
            clientNonce = m.optString("client_nonce", ""),
            deletedForAll = m.optInt("deleted_for_all", 0) == 1 || m.optBoolean("deleted_for_all", false),
            reactionsJson = m.optString("reactions_json", "{}").ifBlank { "{}" },
            replyToId = m.optString("reply_to_id", ""),
            replyToSender = m.optString("reply_to_sender", ""),
            replyToPreview = m.optString("reply_to_preview", ""),
            audioData = m.optString("audio_data", ""),
            audioDurationMs = m.optLong("audio_duration_ms", 0L),
            audioWaveform = m.optString("audio_waveform", ""),
            videoUrl = m.optString("video_url", ""),
            videoThumb = m.optString("video_thumb", ""),
            videoDurationMs = m.optLong("video_duration_ms", 0L)
        )
    }


    fun formatLocalTime(rawIso: String): String {
        if (rawIso.isBlank()) return ""
        return try {
            val normalized = rawIso.trim().let {
                if (it.endsWith("Z") || it.contains("+") || it.drop(10).contains("-")) it
                else it.replace(" ", "T") + "Z"
            }
            val instant = java.time.Instant.parse(normalized)
            val localZdt = instant.atZone(java.time.ZoneId.systemDefault())
            java.time.format.DateTimeFormatter.ofPattern("hh:mm a").format(localZdt)
        } catch (_: Exception) {
            rawIso.substringAfter("T", rawIso).take(5)
        }
    }



    private fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val rParts = remoteTag.trim().removePrefix("v").removePrefix("V").split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val cParts = currentVersion.trim().removePrefix("v").removePrefix("V").split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    suspend fun checkForAppUpdate(currentVersion: String): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/viraj025king/synlo/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val tag = obj.optString("tag_name", "").trim()
                if (tag.isBlank() || !isNewerVersion(tag, currentVersion)) return@withContext null
                val htmlUrl = obj.optString("html_url", "").trim()
                    .ifBlank { "https://github.com/viraj025king/synlo/releases/tag/$tag" }
                val assets = obj.optJSONArray("assets")
                val apkAssets = mutableListOf<Triple<String, String, Long>>()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "").trim()
                        val dlUrl = a.optString("browser_download_url", "").trim()
                        val sizeBytes = a.optLong("size", 0L)
                        if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                            apkAssets.add(Triple(name, dlUrl, sizeBytes))
                        }
                    }
                }
                val supportedAbis = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()
                var matchedApk: Triple<String, String, Long>? = null
                for (abi in supportedAbis) {
                    matchedApk = apkAssets.firstOrNull { (name, _, _) ->
                        name.contains(abi, ignoreCase = true)
                    }
                    if (matchedApk != null) break
                }
                if (matchedApk == null) {
                    matchedApk = apkAssets.firstOrNull { (name, _, _) ->
                        !name.contains("arm64", true) &&
                            !name.contains("armeabi", true) &&
                            !name.contains("x86", true)
                    } ?: apkAssets.firstOrNull()
                }
                AppUpdateInfo(
                    versionName = tag.removePrefix("v").removePrefix("V"),
                    releaseNotes = obj.optString("body", "Bug fixes and improvements.").ifBlank { "Bug fixes and improvements." },
                    releaseHtmlUrl = htmlUrl,
                    directApkUrl = matchedApk?.second.orEmpty(),
                    apkSizeBytes = matchedApk?.third ?: 0L,
                    apkFileName = matchedApk?.first.orEmpty()
                )
            }
        } catch (_: Exception) {
            null
        }
    }

}
