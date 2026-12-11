package com.synlo.app

import android.content.Context
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class SynloRepository private constructor(private val appContext: Context) {

    private val db = SynloDatabase.get(appContext)
    private val conversationDao = db.conversationDao()
    private val messageDao = db.messageDao()

    fun observeDirectConversations(): Flow<List<ConversationEntity>> =
        conversationDao.observeDirectConversations()

    fun pagedMessages(roomCode: String): Flow<PagingData<MessageEntity>> =
        Pager(
            config = PagingConfig(
                pageSize = 30,
                prefetchDistance = 12,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { messageDao.pagingSource(roomCode) }
        ).flow

    suspend fun getConversationByPeerId(peerId: String): ConversationEntity? =
        conversationDao.getByPeerId(peerId)

    suspend fun updatePeerPublicKey(peerId: String, publicKey: String) {
        if (peerId.isNotBlank() && publicKey.isNotBlank()) {
            conversationDao.updatePeerPublicKey(peerId, publicKey)
        }
    }

    suspend fun ensureAnonConversation(roomCode: String, title: String) {
        val existing = conversationDao.getByRoomCode(roomCode)
        if (existing == null) {
            conversationDao.upsert(
                ConversationEntity(
                    roomCode = roomCode,
                    peerId = "",
                    peerUsername = roomCode,
                    peerDisplayName = title,
                    isAnon = true,
                    isUnseen = false
                )
            )
        }
    }

    private fun decryptMessagePair(myUserId: String, msg: ChatMessage): Pair<ChatMessage, String> {
        if (!SynloCrypto.isEncryptedEnvelope(msg.content)) {
            return msg to ""
        }
        val dec = SynloCrypto.decryptEnvelope(appContext, myUserId, msg.content)
        return if (dec != null) {
            msg.copy(
                content = dec.content,
                imageData = dec.imageData.ifBlank { msg.imageData },
                audioData = dec.audioData.ifBlank { msg.audioData },
                audioDurationMs = if (dec.audioDurationMs > 0L) dec.audioDurationMs else msg.audioDurationMs,
                audioWaveform = dec.audioWaveform.ifBlank { msg.audioWaveform },
                replyToId = dec.replyToId.ifBlank { msg.replyToId },
                replyToSender = dec.replyToSender.ifBlank { msg.replyToSender },
                replyToPreview = dec.replyToPreview.ifBlank { msg.replyToPreview }
            ) to msg.content
        } else {
            msg.copy(content = "Message from earlier session") to msg.content
        }
    }

    private fun isSameMessageSemantic(a: MessageEntity?, b: MessageEntity): Boolean {
        if (a == null) return false
        return a.content == b.content &&
            a.imageData == b.imageData &&
            a.status == b.status &&
            a.reactionsJson == b.reactionsJson &&
            a.deletedForAll == b.deletedForAll &&
            a.audioData == b.audioData &&
            a.audioDurationMs == b.audioDurationMs &&
            a.videoUrl == b.videoUrl &&
            a.videoThumb == b.videoThumb &&
            a.videoDurationMs == b.videoDurationMs &&
            a.textExpired == b.textExpired &&
            a.editedAt == b.editedAt &&
            a.isForwarded == b.isForwarded &&
            a.viewOnce == b.viewOnce &&
            a.viewOnceOpened == b.viewOnceOpened &&
            a.linkPreviewJson == b.linkPreviewJson &&
            a.replyToId == b.replyToId &&
            a.replyToPreview == b.replyToPreview
    }

    suspend fun syncDashboardToRoom(
        dash: PreloadedDashboard,
        activeRoomCode: String?,
        readRooms: Map<String, Long>,
        lastReadMsgIds: Map<String, String>
    ) {
        val myId = dash.user.id
        val entities = mutableListOf<ConversationEntity>()
        val activeCodes = mutableListOf<String>()

        dash.friends.forEach { f ->
            activeCodes.add(f.dmRoomCode)
            val existingConv = conversationDao.getByRoomCode(f.dmRoomCode)
            val rawMsgs = dash.roomMessages[f.dmRoomCode]
            val roomTtlMs = getRoomDisappearTtlMs(appContext, f.dmRoomCode)
            val nowMs = System.currentTimeMillis()
            val msgs = if (rawMsgs != null) {
                val existingById = messageDao.getMessagesForRoom(f.dmRoomCode).associateBy { it.id }
                val savedLastId = lastReadMsgIds[f.dmRoomCode]
                val lastIdx = if (!savedLastId.isNullOrBlank()) rawMsgs.indexOfLast { it.id == savedLastId } else -1
                val normalized = rawMsgs.mapIndexedNotNull { idx, m ->
                    val existingStatus = existingById[m.id]?.status
                    val isReadByLocal = activeRoomCode == f.dmRoomCode ||
                        (m.senderId != myId && (lastIdx >= 0 && idx <= lastIdx || readRooms.containsKey(f.dmRoomCode) && lastIdx < 0))
                    val serverStatus = if (isReadByLocal || m.deliveryState == DeliveryState.SEEN) {
                        "READ"
                    } else {
                        statusFromDeliveryState(m.deliveryState)
                    }
                    val finalStatus = mergeMonotonicStatus(existingStatus, serverStatus)
                    val (decMsg, rawCipher) = decryptMessagePair(myId, m)
                    val entity = decMsg.toEntity(
                        indexHint = idx.toLong(),
                        statusOverride = finalStatus,
                        ciphertext = rawCipher
                    )
                    applyDisappearRuleToEntity(entity, roomTtlMs, nowMs)
                }
                if (roomTtlMs > 0L) {
                    val cutoff = nowMs - roomTtlMs
                    messageDao.expireTextKeepMedia(f.dmRoomCode, cutoff)
                    messageDao.deleteExpiredPureText(f.dmRoomCode, cutoff)
                }
                val changedMsgs = normalized.filter { !isSameMessageSemantic(existingById[it.id], it) }
                if (changedMsgs.isNotEmpty()) {
                    messageDao.upsertAll(changedMsgs)
                }
                normalized
            } else {
                if (roomTtlMs > 0L) {
                    val cutoff = nowMs - roomTtlMs
                    messageDao.expireTextKeepMedia(f.dmRoomCode, cutoff)
                    messageDao.deleteExpiredPureText(f.dmRoomCode, cutoff)
                }
                messageDao.getMessagesForRoom(f.dmRoomCode)
            }

            val lastMsg = msgs.lastOrNull()
            val unreadCount = if (activeRoomCode == f.dmRoomCode) {
                0
            } else {
                msgs.count { it.senderId != myId && !it.deletedForAll && it.status != "READ" }
            }

            val newConv = ConversationEntity(
                roomCode = f.dmRoomCode,
                peerId = f.friendId,
                peerUsername = f.username,
                peerDisplayName = f.displayName,
                peerUid = f.uid,
                peerBio = f.bio,
                peerAvatarData = f.avatarData,
                lastMessage = previewForEntity(lastMsg, f.username),
                lastMessageSenderId = lastMsg?.senderId.orEmpty(),
                lastMessageState = lastMsg?.status ?: "DELIVERED",
                lastTimestamp = lastMsg?.timestamp ?: existingConv?.lastTimestamp ?: 0L,
                lastCreatedAtIso = lastMsg?.createdAt ?: existingConv?.lastCreatedAtIso.orEmpty(),
                unreadCount = unreadCount,
                isAnon = false,
                isUnseen = false,
                peerPublicKey = f.publicKey.ifBlank { existingConv?.peerPublicKey.orEmpty() },
                isGroup = false,
                isPinned = f.isPinned,
                isArchived = f.isArchived,
                isMuted = f.isMuted,
                isLocked = f.isLocked,
                memberCount = 2,
                pinnedMessageId = f.pinnedMessageId,
                pinnedPreview = f.pinnedPreview,
                peerMood = f.moodText,
                peerIsOnline = f.isOnline,
                peerLastSeen = f.lastSeenAt
            )
            if (newConv != existingConv) {
                entities.add(newConv)
            }
        }

        // Sync Group chats into Room alongside DMs
        dash.groups.forEach { g ->
            activeCodes.add(g.code)
            val existingConv = conversationDao.getByRoomCode(g.code)
            val rawMsgs = dash.roomMessages[g.code]
            val roomTtlMs = getRoomDisappearTtlMs(appContext, g.code)
            val nowMs = System.currentTimeMillis()
            val msgs = if (rawMsgs != null) {
                val existingById = messageDao.getMessagesForRoom(g.code).associateBy { it.id }
                val normalized = rawMsgs.mapIndexedNotNull { idx, m ->
                    val existingStatus = existingById[m.id]?.status
                    val serverStatus = if (activeRoomCode == g.code || m.deliveryState == DeliveryState.SEEN) "READ" else statusFromDeliveryState(m.deliveryState)
                    val finalStatus = mergeMonotonicStatus(existingStatus, serverStatus)
                    val entity = m.toEntity(indexHint = idx.toLong(), statusOverride = finalStatus)
                    applyDisappearRuleToEntity(entity, roomTtlMs, nowMs)
                }
                val changedMsgs = normalized.filter { !isSameMessageSemantic(existingById[it.id], it) }
                if (changedMsgs.isNotEmpty()) messageDao.upsertAll(changedMsgs)
                normalized
            } else {
                messageDao.getMessagesForRoom(g.code)
            }
            val lastMsg = msgs.lastOrNull()
            val unreadCount = if (activeRoomCode == g.code) 0 else msgs.count { it.senderId != myId && !it.deletedForAll && it.status != "READ" }
            val newConv = ConversationEntity(
                roomCode = g.code,
                peerId = g.createdBy,
                peerUsername = g.code,
                peerDisplayName = g.name,
                peerBio = g.description,
                peerAvatarData = g.avatarData,
                lastMessage = previewForEntity(lastMsg, g.name),
                lastMessageSenderId = lastMsg?.senderId.orEmpty(),
                lastMessageState = lastMsg?.status ?: "DELIVERED",
                lastTimestamp = lastMsg?.timestamp ?: existingConv?.lastTimestamp ?: 0L,
                lastCreatedAtIso = lastMsg?.createdAt ?: existingConv?.lastCreatedAtIso.orEmpty(),
                unreadCount = unreadCount,
                isAnon = false,
                isUnseen = false,
                isGroup = true,
                isPinned = existingConv?.isPinned ?: false,
                isArchived = existingConv?.isArchived ?: false,
                isMuted = existingConv?.isMuted ?: false,
                isLocked = existingConv?.isLocked ?: false,
                memberCount = g.memberCount,
                pinnedMessageId = g.pinnedMessageId,
                pinnedPreview = g.pinnedPreview
            )
            if (newConv != existingConv) entities.add(newConv)
        }

        // Sync muted & friend-avatar cache into SharedPreferences for background notification helpers
        runCatching {
            val sp = appContext.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
            val mutedSet = dash.friends.filter { it.isMuted }.map { it.dmRoomCode }.toSet()
            sp.edit().putStringSet("muted_rooms_set", mutedSet).apply()
        }

        if (entities.isNotEmpty()) {
            conversationDao.upsertAll(entities)
        }
        if (activeCodes.isNotEmpty()) {
            conversationDao.deleteRemovedDirectConversations(activeCodes)
        } else {
            conversationDao.deleteRemovedDirectConversations(listOf("__NONE__"))
        }
    }

    suspend fun syncRoomMessagesFromServer(
        roomCode: String,
        fresh: List<ChatMessage>,
        myId: String,
        isActiveRoom: Boolean
    ) {
        val ttlMs = getRoomDisappearTtlMs(appContext, roomCode)
        val nowMs = System.currentTimeMillis()
        val existingList = messageDao.getMessagesForRoom(roomCode).associateBy { it.id }
        val entities = fresh.mapIndexedNotNull { idx, serverMsg ->
            val prev = existingList[serverMsg.id]
            val isSeen = (isActiveRoom && serverMsg.senderId != myId) ||
                serverMsg.deliveryState == DeliveryState.SEEN
            val candidateStatus = if (isSeen) "READ" else statusFromDeliveryState(serverMsg.deliveryState)
            val finalStatus = mergeMonotonicStatus(prev?.status, candidateStatus)
            val (decMsg, rawCipher) = decryptMessagePair(myId, serverMsg)
            val entity = decMsg.toEntity(indexHint = idx.toLong(), statusOverride = finalStatus, ciphertext = rawCipher)
            applyDisappearRuleToEntity(entity, ttlMs, nowMs)
        }
        if (ttlMs > 0L) {
            val cutoff = nowMs - ttlMs
            messageDao.expireTextKeepMedia(roomCode, cutoff)
            messageDao.deleteExpiredPureText(roomCode, cutoff)
        }
        val changedEntities = entities.filter { !isSameMessageSemantic(existingList[it.id], it) }
        if (changedEntities.isNotEmpty()) {
            messageDao.upsertAll(changedEntities)
        }
        val last = entities.lastOrNull() ?: messageDao.getLatestMessage(roomCode)
        val conv = conversationDao.getByRoomCode(roomCode)
        if (conv != null && last != null) {
            val unread = if (isActiveRoom) 0 else entities.count { it.senderId != myId && !it.deletedForAll && it.status != "READ" }
            val updatedConv = conv.copy(
                lastMessage = previewForEntity(last, conv.peerUsername),
                lastMessageSenderId = last.senderId,
                lastMessageState = last.status,
                lastTimestamp = last.timestamp,
                lastCreatedAtIso = last.createdAt,
                unreadCount = unread
            )
            if (updatedConv != conv) {
                conversationDao.upsert(updatedConv)
            }
        }
    }

    suspend fun insertOptimisticOutgoing(
        id: String,
        roomCode: String,
        senderId: String,
        senderName: String,
        content: String,
        ciphertext: String,
        imageData: String,
        createdAt: String,
        nonce: String,
        replyToId: String = "",
        replyToSender: String = "",
        replyToPreview: String = "",
        audioData: String = "",
        audioDurationMs: Long = 0L,
        audioWaveform: String = "",
        videoUrl: String = "",
        videoThumb: String = "",
        videoDurationMs: Long = 0L,
        isForwarded: Boolean = false,
        viewOnce: Boolean = false,
        linkPreviewJson: String = ""
    ) {
        val now = System.currentTimeMillis()
        val entity = MessageEntity(
            id = id,
            conversationId = roomCode,
            senderId = senderId,
            senderName = senderName,
            content = content,
            ciphertext = ciphertext,
            imageData = imageData,
            createdAt = createdAt,
            timestamp = now,
            status = "SENDING",
            clientNonce = nonce,
            deletedForAll = false,
            serverSeq = now,
            reactionsJson = "{}",
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview,
            audioData = audioData,
            audioDurationMs = audioDurationMs,
            audioWaveform = audioWaveform,
            videoUrl = videoUrl,
            videoThumb = videoThumb,
            videoDurationMs = videoDurationMs,
            textExpired = false,
            editedAt = "",
            isForwarded = isForwarded,
            viewOnce = viewOnce,
            viewOnceOpened = false,
            linkPreviewJson = linkPreviewJson
        )
        messageDao.upsert(entity)
        conversationDao.updateOnMessage(
            roomCode = roomCode,
            lastMessage = previewForEntity(entity, senderName),
            senderId = senderId,
            state = "SENDING",
            ts = now,
            iso = createdAt,
            incrementUnread = 0
        )
    }

    suspend fun recordIncomingWsMessage(
        roomCode: String,
        incoming: ChatMessage,
        myId: String,
        isActiveRoom: Boolean,
        onlineCount: Int,
        ciphertext: String = ""
    ) {
        val existingMsg = messageDao.getById(incoming.id)
        val isMine = incoming.senderId == myId
        val candidateStatus = when {
            !isMine && isActiveRoom -> "READ"
            !isMine -> "DELIVERED"
            incoming.deliveryState == DeliveryState.SEEN -> "READ"
            isMine && onlineCount > 1 -> "READ"
            else -> "DELIVERED"
        }
        val resolvedStatus = mergeMonotonicStatus(existingMsg?.status, candidateStatus)
        val (decMsg, rawCipher) = decryptMessagePair(myId, incoming)
        val effectiveCipher = ciphertext.ifBlank { rawCipher }
        if (isMine) {
            if (decMsg.clientNonce.isNotBlank()) {
                messageDao.deleteOptimisticByNonce(roomCode, decMsg.clientNonce)
            }
            messageDao.deleteOptimisticByContent(roomCode, myId, decMsg.content, decMsg.imageData)
        }
        val entity = decMsg.toEntity(statusOverride = resolvedStatus, ciphertext = effectiveCipher)
        val ttlMs = getRoomDisappearTtlMs(appContext, roomCode)
        val sanitized = applyDisappearRuleToEntity(entity, ttlMs, System.currentTimeMillis()) ?: return
        messageDao.upsert(sanitized)
        val conv = conversationDao.getByRoomCode(roomCode)
        val preview = previewForEntity(sanitized, conv?.peerUsername ?: incoming.senderName)
        conversationDao.updateOnMessage(
            roomCode = roomCode,
            lastMessage = preview,
            senderId = incoming.senderId,
            state = resolvedStatus,
            ts = sanitized.timestamp,
            iso = incoming.createdAt,
            incrementUnread = if (!isMine && !isActiveRoom) 1 else 0
        )
    }

    suspend fun recordBackgroundPushAlert(alert: IncomingDmAlert, myId: String) {
        val existing = conversationDao.getByRoomCode(alert.roomCode)
        val now = parseIsoToEpochMs(alert.createdAt).takeIf { it > 0L } ?: System.currentTimeMillis()
        val msgId = alert.messageId.ifBlank { "push_$now" }
        val existingMsg = if (msgId.startsWith("push_")) null else messageDao.getById(msgId)
        val resolvedStatus = mergeMonotonicStatus(existingMsg?.status, "DELIVERED")
        val entity = MessageEntity(
            id = msgId,
            conversationId = alert.roomCode,
            senderId = alert.senderId,
            senderName = alert.senderName,
            content = alert.preview,
            imageData = "",
            createdAt = alert.createdAt.ifBlank { java.time.Instant.now().toString() },
            timestamp = now,
            status = resolvedStatus,
            serverSeq = alert.messageId.toLongOrNull() ?: now
        )
        messageDao.upsert(entity)
        if (existing != null) {
            conversationDao.updateOnMessage(
                roomCode = alert.roomCode,
                lastMessage = alert.preview.ifBlank { "New message" },
                senderId = alert.senderId,
                state = "DELIVERED",
                ts = now,
                iso = entity.createdAt,
                incrementUnread = if (alert.senderId != myId) 1 else 0
            )
        }
    }

    suspend fun markRoomRead(roomCode: String, myId: String) {
        conversationDao.markConversationRead(roomCode)
        if (myId.isNotBlank()) {
            messageDao.markIncomingRead(roomCode, myId)
        }
    }

    suspend fun markOutgoingSeen(roomCode: String, myId: String) {
        if (myId.isNotBlank()) {
            messageDao.markOutgoingRead(roomCode, myId)
            val conv = conversationDao.getByRoomCode(roomCode)
            if (conv != null && conv.lastMessageSenderId == myId) {
                conversationDao.upsert(conv.copy(lastMessageState = "READ"))
            }
        }
    }

    suspend fun getPendingLocalMessages(roomCode: String): List<MessageEntity> {
        return messageDao.getMessagesForRoom(roomCode).filter {
            it.id.startsWith("local_") && it.status == "SENDING" && it.clientNonce.isNotBlank()
        }
    }

    suspend fun getDecryptedPreview(roomCode: String, msgId: String): String {
        val m = if (msgId.isNotBlank()) messageDao.getById(msgId) else messageDao.getLatestMessage(roomCode)
        if (m == null) return ""
        return when {
            m.deletedForAll -> "This message was deleted"
            m.audioData.isNotBlank() -> "Voice message"
            m.videoUrl.isNotBlank() -> "Video"
            m.content.isNotBlank() && !m.content.startsWith("synlo_e2ee:v1:") -> m.content.take(140)
            m.imageData.isNotBlank() -> "Sent a photo"
            else -> ""
        }
    }

    suspend fun updateMessageReactions(messageId: String, reactionsJson: String) {
        messageDao.updateReactions(messageId, reactionsJson.ifBlank { "{}" })
    }

    suspend fun markDeleted(messageId: String, mode: String, roomCode: String) {
        if (mode == "all") {
            messageDao.markDeletedForAll(messageId)
        } else {
            messageDao.deleteById(messageId)
        }
        val latest = messageDao.getLatestMessage(roomCode)
        val conv = conversationDao.getByRoomCode(roomCode)
        if (conv != null) {
            conversationDao.upsert(
                conv.copy(
                    lastMessage = previewForEntity(latest, conv.peerUsername),
                    lastMessageSenderId = latest?.senderId.orEmpty(),
                    lastMessageState = latest?.status ?: "DELIVERED",
                    lastTimestamp = latest?.timestamp ?: conv.lastTimestamp,
                    lastCreatedAtIso = latest?.createdAt ?: conv.lastCreatedAtIso
                )
            )
        }
    }

    suspend fun updateMessageEdited(messageId: String, content: String, editedAt: String) {
        messageDao.updateMessageEdited(messageId, content, editedAt)
    }

    suspend fun markViewOnceOpenedLocal(messageId: String) {
        messageDao.markViewOnceOpened(messageId)
    }

    suspend fun updatePinnedBannerLocal(roomCode: String, msgId: String, preview: String) {
        conversationDao.updatePinnedBanner(roomCode, msgId, preview)
    }

    suspend fun updateChatPrefsLocal(
        roomCode: String,
        isPinned: Boolean,
        isArchived: Boolean,
        isMuted: Boolean,
        isLocked: Boolean
    ) {
        conversationDao.updateChatPrefs(roomCode, isPinned, isArchived, isMuted, isLocked)
    }

    suspend fun searchRoomMessages(roomCode: String, query: String): List<MessageEntity> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return messageDao.searchRoomMessages(roomCode, q)
    }

    suspend fun getRoomSharedMedia(roomCode: String): List<MessageEntity> {
        return messageDao.getRoomSharedMedia(roomCode)
    }

    suspend fun clearSession() {
        messageDao.clearAll()
        conversationDao.clearAll()
    }

    suspend fun purgeExpiredTextInRoom(roomCode: String, ttlMs: Long) {
        if (ttlMs <= 0L || roomCode.isBlank()) return
        val cutoff = System.currentTimeMillis() - ttlMs
        messageDao.expireTextKeepMedia(roomCode, cutoff)
        messageDao.deleteExpiredPureText(roomCode, cutoff)
        val latest = messageDao.getLatestMessage(roomCode)
        val conv = conversationDao.getByRoomCode(roomCode)
        if (conv != null) {
            val updated = conv.copy(
                lastMessage = previewForEntity(latest, conv.peerUsername),
                lastMessageSenderId = latest?.senderId.orEmpty(),
                lastMessageState = latest?.status ?: "DELIVERED",
                lastTimestamp = latest?.timestamp ?: conv.lastTimestamp,
                lastCreatedAtIso = latest?.createdAt ?: conv.lastCreatedAtIso
            )
            if (updated != conv) conversationDao.upsert(updated)
        }
    }

    private fun applyDisappearRuleToEntity(entity: MessageEntity, ttlMs: Long, nowMs: Long): MessageEntity? {
        if (ttlMs <= 0L || entity.timestamp <= 0L) return entity
        if ((nowMs - entity.timestamp) < ttlMs) return entity
        val hasMedia = entity.imageData.isNotBlank() || entity.videoUrl.isNotBlank() || entity.audioData.isNotBlank()
        return if (hasMedia) {
            entity.copy(content = "", ciphertext = "", replyToPreview = "", textExpired = true)
        } else {
            null
        }
    }

    private fun previewForEntity(msg: MessageEntity?, fallbackUsername: String): String = when {
        msg == null -> if (fallbackUsername.isNotBlank()) "@$fallbackUsername" else ""
        msg.deletedForAll -> "This message was deleted"
        msg.audioData.isNotBlank() -> if (msg.content.isNotBlank()) "Voice: ${msg.content}" else "Voice message"
        msg.videoUrl.isNotBlank() -> if (msg.content.isNotBlank()) "Video: ${msg.content}" else "Video"
        msg.content.isNotBlank() -> msg.content
        msg.imageData.isNotBlank() -> "Photo"
        msg.textExpired -> "Expired text"
        else -> if (fallbackUsername.isNotBlank()) "@$fallbackUsername" else ""
    }

    companion object {
        val DISAPPEAR_OPTIONS = listOf(
            0L to "Off",
            60_000L to "1 min",
            3_600_000L to "1 hour",
            86_400_000L to "24 hours",
            604_800_000L to "7 days"
        )

        fun getRoomDisappearTtlMs(context: Context, roomCode: String): Long {
            if (roomCode.isBlank()) return 0L
            return context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                .getLong("disappear_ttl_$roomCode", 0L)
        }

        fun setRoomDisappearTtlMs(context: Context, roomCode: String, ttlMs: Long) {
            if (roomCode.isBlank()) return
            context.getSharedPreferences("synlo_prefs", Context.MODE_PRIVATE)
                .edit()
                .putLong("disappear_ttl_$roomCode", ttlMs.coerceAtLeast(0L))
                .apply()
        }

        fun formatTtlShort(ttlMs: Long): String = when (ttlMs) {
            60_000L -> "1m"
            3_600_000L -> "1h"
            86_400_000L -> "24h"
            604_800_000L -> "7d"
            else -> ""
        }
        @Volatile
        private var instance: SynloRepository? = null

        fun get(context: Context): SynloRepository {
            return instance ?: synchronized(this) {
                instance ?: SynloRepository(context.applicationContext).also { instance = it }
            }
        }

        fun statusToDeliveryState(status: String): DeliveryState = when (status) {
            "SENDING" -> DeliveryState.SENT
            "READ" -> DeliveryState.SEEN
            else -> DeliveryState.DELIVERED
        }

        fun statusFromDeliveryState(state: DeliveryState): String = when (state) {
            DeliveryState.SENT -> "SENDING"
            DeliveryState.SEEN -> "READ"
            DeliveryState.DELIVERED -> "DELIVERED"
        }

        fun mergeMonotonicStatus(existingStatus: String?, incomingStatus: String): String {
            fun rank(s: String?): Int = when (s) {
                "READ" -> 2
                "DELIVERED" -> 1
                "SENDING" -> 0
                else -> -1
            }
            return if (rank(existingStatus) > rank(incomingStatus)) existingStatus!! else incomingStatus
        }

        fun parseIsoToEpochMs(raw: String): Long {
            val clean = raw.trim()
            if (clean.isEmpty()) return 0L
            val normalized = clean
                .replace(" ", "T")
                .replace(Regex("\\.\\d+"), "")
                .replace("+00:00", "Z")
                .let { if (it.contains("T") && !it.endsWith("Z") && !Regex("[+-]\\d{2}:\\d{2}$").containsMatchIn(it)) "${it}Z" else it }
            return try {
                val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                parser.parse(normalized)?.time ?: 0L
            } catch (_: Exception) {
                0L
            }
        }
    }
}

private fun ChatMessage.toEntity(
    indexHint: Long = 0L,
    statusOverride: String? = null,
    ciphertext: String = ""
): MessageEntity {
    val parsedTs = SynloRepository.parseIsoToEpochMs(createdAt)
        .takeIf { it > 0L } ?: System.currentTimeMillis()
    val seq = id.toLongOrNull() ?: (parsedTs + indexHint)
    val mappedStatus = statusOverride ?: when (deliveryState) {
        DeliveryState.SENT -> "SENDING"
        DeliveryState.SEEN -> "READ"
        DeliveryState.DELIVERED -> "DELIVERED"
    }
    return MessageEntity(
        id = id,
        conversationId = roomCode,
        senderId = senderId,
        senderName = senderName,
        content = content,
        ciphertext = ciphertext,
        imageData = imageData,
        createdAt = createdAt,
        timestamp = parsedTs,
        status = mappedStatus,
        clientNonce = clientNonce,
        deletedForAll = deletedForAll,
        serverSeq = seq,
        reactionsJson = reactionsJson.ifBlank { "{}" },
        replyToId = replyToId,
        replyToSender = replyToSender,
        replyToPreview = replyToPreview,
        audioData = audioData,
        audioDurationMs = audioDurationMs,
        audioWaveform = audioWaveform,
        videoUrl = videoUrl,
        videoThumb = videoThumb,
        videoDurationMs = videoDurationMs,
        textExpired = false,
        editedAt = editedAt,
        isForwarded = isForwarded,
        viewOnce = viewOnce,
        viewOnceOpened = viewOnceOpened,
        linkPreviewJson = linkPreviewJson
    )
}
