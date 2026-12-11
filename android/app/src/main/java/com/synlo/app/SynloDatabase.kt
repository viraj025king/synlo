package com.synlo.app

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val roomCode: String,
    val peerId: String,
    val peerUsername: String,
    val peerDisplayName: String,
    val peerUid: String = "",
    val peerBio: String = "",
    val peerAvatarData: String = "",
    val lastMessage: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageState: String = "DELIVERED",
    val lastTimestamp: Long = 0L,
    val lastCreatedAtIso: String = "",
    val unreadCount: Int = 0,
    val isAnon: Boolean = false,
    val isUnseen: Boolean = false,
    val peerPublicKey: String = "",
    val isGroup: Boolean = false,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isMuted: Boolean = false,
    val memberCount: Int = 2,
    val pinnedMessageId: String = "",
    val pinnedPreview: String = "",
    val peerMood: String = "",
    val peerIsOnline: Boolean = false,
    val peerLastSeen: String = ""
)

@Entity(
    tableName = "messages",
    indices = [Index(value = ["conversationId", "timestamp", "serverSeq"])]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val content: String,
    val ciphertext: String = "",
    val imageData: String = "",
    val createdAt: String = "",
    val timestamp: Long = 0L,
    val status: String = "DELIVERED", // SENDING, SENT, DELIVERED, READ
    val clientNonce: String = "",
    val deletedForAll: Boolean = false,
    val serverSeq: Long = 0L,
    val reactionsJson: String = "{}",
    val replyToId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    val audioData: String = "",
    val audioDurationMs: Long = 0L,
    val audioWaveform: String = "",
    val videoUrl: String = "",
    val videoThumb: String = "",
    val videoDurationMs: Long = 0L,
    val textExpired: Boolean = false,
    val editedAt: String = "",
    val isForwarded: Boolean = false,
    val viewOnce: Boolean = false,
    val viewOnceOpened: Boolean = false,
    val linkPreviewJson: String = ""
)

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE isAnon = 0 ORDER BY isPinned DESC, (unreadCount > 0) DESC, lastTimestamp DESC, peerUsername ASC")
    fun observeDirectConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE roomCode = :roomCode LIMIT 1")
    suspend fun getByRoomCode(roomCode: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE peerId = :peerId LIMIT 1")
    suspend fun getByPeerId(peerId: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ConversationEntity>)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE roomCode = :roomCode")
    suspend fun markConversationRead(roomCode: String)

    @Query(
        "UPDATE conversations SET lastMessage = :lastMessage, lastMessageSenderId = :senderId, " +
            "lastMessageState = :state, lastTimestamp = :ts, lastCreatedAtIso = :iso, " +
            "unreadCount = CASE WHEN :incrementUnread = 1 THEN unreadCount + 1 ELSE 0 END " +
            "WHERE roomCode = :roomCode"
    )
    suspend fun updateOnMessage(
        roomCode: String,
        lastMessage: String,
        senderId: String,
        state: String,
        ts: Long,
        iso: String,
        incrementUnread: Int
    )

    @Query("UPDATE conversations SET peerPublicKey = :publicKey WHERE peerId = :peerId")
    suspend fun updatePeerPublicKey(peerId: String, publicKey: String)

    @Query("DELETE FROM conversations WHERE roomCode NOT IN (:activeCodes) AND isAnon = 0")
    suspend fun deleteRemovedDirectConversations(activeCodes: List<String>)

    @Query("UPDATE conversations SET pinnedMessageId = :msgId, pinnedPreview = :preview WHERE roomCode = :roomCode")
    suspend fun updatePinnedBanner(roomCode: String, msgId: String, preview: String)

    @Query("UPDATE conversations SET isPinned = :isPinned, isArchived = :isArchived, isMuted = :isMuted WHERE roomCode = :roomCode")
    suspend fun updateChatPrefs(roomCode: String, isPinned: Boolean, isArchived: Boolean, isMuted: Boolean)

    @Query("DELETE FROM conversations")
    suspend fun clearAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC, serverSeq DESC, id DESC")
    fun pagingSource(conversationId: String): PagingSource<Int, MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC, serverSeq ASC, id ASC")
    suspend fun getMessagesForRoom(conversationId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC, serverSeq DESC LIMIT 1")
    suspend fun getLatestMessage(conversationId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(msg: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(msgs: List<MessageEntity>)

    @Query("UPDATE messages SET status = 'READ' WHERE conversationId = :conversationId AND senderId != :myId AND status != 'READ'")
    suspend fun markIncomingRead(conversationId: String, myId: String)

    @Query("UPDATE messages SET status = 'READ' WHERE conversationId = :conversationId AND senderId = :myId AND status != 'SENDING'")
    suspend fun markOutgoingRead(conversationId: String, myId: String)

    @Query("UPDATE messages SET content = '', ciphertext = '', imageData = '', audioData = '', audioDurationMs = 0, audioWaveform = '', videoUrl = '', videoThumb = '', videoDurationMs = 0, reactionsJson = '{}', deletedForAll = 1 WHERE id = :messageId")
    suspend fun markDeletedForAll(messageId: String)

    @Query("UPDATE messages SET content = '', ciphertext = '', replyToPreview = '', textExpired = 1 WHERE conversationId = :conversationId AND timestamp <= :cutoffTs AND textExpired = 0 AND (imageData != '' OR videoUrl != '' OR audioData != '')")
    suspend fun expireTextKeepMedia(conversationId: String, cutoffTs: Long)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND timestamp <= :cutoffTs AND imageData = '' AND videoUrl = '' AND audioData = ''")
    suspend fun deleteExpiredPureText(conversationId: String, cutoffTs: Long)

    @Query("UPDATE messages SET content = :content, editedAt = :editedAt WHERE id = :messageId")
    suspend fun updateMessageEdited(messageId: String, content: String, editedAt: String)

    @Query("UPDATE messages SET imageData = '', audioData = '', audioWaveform = '', videoUrl = '', videoThumb = '', viewOnceOpened = 1 WHERE id = :messageId")
    suspend fun markViewOnceOpened(messageId: String)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND deletedForAll = 0 AND LOWER(content) LIKE '%' || LOWER(:query) || '%' ORDER BY timestamp DESC LIMIT 120")
    suspend fun searchRoomMessages(conversationId: String, query: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND deletedForAll = 0 AND viewOnce = 0 AND (imageData != '' OR videoUrl != '' OR audioData != '' OR linkPreviewJson != '') ORDER BY timestamp DESC LIMIT 150")
    suspend fun getRoomSharedMedia(conversationId: String): List<MessageEntity>

    @Query("UPDATE messages SET reactionsJson = :reactionsJson WHERE id = :messageId")
    suspend fun updateReactions(messageId: String, reactionsJson: String)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteById(messageId: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND clientNonce = :nonce AND id LIKE 'local_%'")
    suspend fun deleteOptimisticByNonce(conversationId: String, nonce: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND senderId = :senderId AND content = :content AND imageData = :imageData AND id LIKE 'local_%'")
    suspend fun deleteOptimisticByContent(conversationId: String, senderId: String, content: String, imageData: String)

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 5,
    exportSchema = false
)
abstract class SynloDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile
        private var instance: SynloDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN reactionsJson TEXT NOT NULL DEFAULT '{}'")
                db.execSQL("ALTER TABLE messages ADD COLUMN replyToId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN replyToSender TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN replyToPreview TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN audioData TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN audioDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN audioWaveform TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN videoUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN videoThumb TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN videoDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN textExpired INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN isGroup INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN isMuted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN memberCount INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE conversations ADD COLUMN pinnedMessageId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN pinnedPreview TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN peerMood TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN peerIsOnline INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN peerLastSeen TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN editedAt TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN isForwarded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN viewOnce INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN viewOnceOpened INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN linkPreviewJson TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `conversations_new` (" +
                        "`roomCode` TEXT NOT NULL, `peerId` TEXT NOT NULL, `peerUsername` TEXT NOT NULL, " +
                        "`peerDisplayName` TEXT NOT NULL, `peerUid` TEXT NOT NULL, `peerBio` TEXT NOT NULL, " +
                        "`peerAvatarData` TEXT NOT NULL, `lastMessage` TEXT NOT NULL, `lastMessageSenderId` TEXT NOT NULL, " +
                        "`lastMessageState` TEXT NOT NULL, `lastTimestamp` INTEGER NOT NULL, `lastCreatedAtIso` TEXT NOT NULL, " +
                        "`unreadCount` INTEGER NOT NULL, `isAnon` INTEGER NOT NULL, `isUnseen` INTEGER NOT NULL, " +
                        "`peerPublicKey` TEXT NOT NULL, `isGroup` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, " +
                        "`isArchived` INTEGER NOT NULL, `isMuted` INTEGER NOT NULL, `memberCount` INTEGER NOT NULL, " +
                        "`pinnedMessageId` TEXT NOT NULL, `pinnedPreview` TEXT NOT NULL, `peerMood` TEXT NOT NULL, " +
                        "`peerIsOnline` INTEGER NOT NULL, `peerLastSeen` TEXT NOT NULL, PRIMARY KEY(`roomCode`))"
                )
                db.execSQL(
                    "INSERT INTO `conversations_new` (" +
                        "`roomCode`,`peerId`,`peerUsername`,`peerDisplayName`,`peerUid`,`peerBio`,`peerAvatarData`," +
                        "`lastMessage`,`lastMessageSenderId`,`lastMessageState`,`lastTimestamp`,`lastCreatedAtIso`," +
                        "`unreadCount`,`isAnon`,`isUnseen`,`peerPublicKey`,`isGroup`,`isPinned`,`isArchived`,`isMuted`," +
                        "`memberCount`,`pinnedMessageId`,`pinnedPreview`,`peerMood`,`peerIsOnline`,`peerLastSeen`" +
                        ") SELECT " +
                        "`roomCode`,`peerId`,`peerUsername`,`peerDisplayName`,`peerUid`,`peerBio`,`peerAvatarData`," +
                        "`lastMessage`,`lastMessageSenderId`,`lastMessageState`,`lastTimestamp`,`lastCreatedAtIso`," +
                        "`unreadCount`,`isAnon`,`isUnseen`,`peerPublicKey`,`isGroup`,`isPinned`,`isArchived`,`isMuted`," +
                        "`memberCount`,`pinnedMessageId`,`pinnedPreview`,`peerMood`,`peerIsOnline`,`peerLastSeen` " +
                        "FROM `conversations`"
                )
                db.execSQL("DROP TABLE `conversations`")
                db.execSQL("ALTER TABLE `conversations_new` RENAME TO `conversations`")
            }
        }

        fun get(context: Context): SynloDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SynloDatabase::class.java,
                    "synlo_offline.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
