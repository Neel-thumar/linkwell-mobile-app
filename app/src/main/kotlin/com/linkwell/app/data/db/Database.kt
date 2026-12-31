package com.linkwell.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// Local history. The hub keeps only the newest messages, so this is the real archive.
// Schema changes: bump version and add a Migration (schemas are exported to app/schemas/).

@Entity(tableName = "chats")
data class ChatEntity(
  @androidx.room.PrimaryKey val id: String,
  val type: String,
  val name: String,
  val encrypted: Boolean,
  val readOnly: Boolean,
  val direct: Boolean,
  val title: String,
  val syncCursor: String?,
  val olderCursor: String?,
  val readCursor: Long,
  val othersReadCursor: Long,
  val gone: Boolean,
  // v2: group name from a `name` op (see core MessageApplier).
  val sharedName: String? = null,
  @androidx.room.ColumnInfo(defaultValue = "0") val nameCursor: Long = 0,
)

/**
 * v2: this phone's own settings for a chat. Kept apart from [ChatEntity] on purpose:
 * the sync engine rewrites chat rows from copies it read earlier, which would undo
 * a setting changed meanwhile.
 */
@Entity(tableName = "chat_prefs")
data class ChatPrefsEntity(
  @androidx.room.PrimaryKey val chatId: String,
  /** "Rename for me": shown instead of the chat's title, only on this phone. */
  val customName: String? = null,
  /** Pin time (epoch ms); null = not pinned. Newest pin first. */
  val pinnedAt: Long? = null,
  @androidx.room.ColumnInfo(defaultValue = "0") val archived: Boolean = false,
  /** Unsent text in the composer. */
  val draft: String? = null,
  /** v5: chat background (see ui/chat/Wallpapers.kt: "preset:<id>" or "image:<path>"); null = the app default. */
  val wallpaper: String? = null,
  /** v5: "Mark as unread" (shows a dot until the chat is opened). */
  @androidx.room.ColumnInfo(defaultValue = "0") val markedUnread: Boolean = false,
)

/** v4: a photo, voice note or file of a message (see core Attachment and _context/files.md). */
@Entity(tableName = "attachments", indices = [Index("chatId"), Index("state")])
data class AttachmentEntity(
  @androidx.room.PrimaryKey val messageLocalId: String,
  val chatId: String,
  val blobId: String,
  /** File key until the file is on this phone (then emptied). */
  val fileKey: String,
  val sha256: String,
  val mime: String,
  val size: Long,
  val name: String,
  val width: Int,
  val height: Int,
  val durationMs: Long,
  val thumb: String?,
  val path: String?,
  val state: String,
)

/** v2: starred messages (by local id, so unsent ones can be starred too). */
@Entity(tableName = "starred", indices = [Index("chatId")])
data class StarredEntity(@androidx.room.PrimaryKey val localId: String, val chatId: String, val starredAt: Long)

@Entity(
  tableName = "messages",
  indices = [Index("chatId", "cursor"), Index(value = ["serverId"], unique = true)],
)
data class MessageEntity(
  @androidx.room.PrimaryKey val localId: String,
  val serverId: String?,
  val chatId: String,
  val cursor: Long?,
  val senderDeviceId: String,
  val senderName: String,
  val mine: Boolean,
  val body: String?,
  val content: String,
  val replyTo: String?,
  val createdAt: String,
  val edited: Boolean,
  val deleted: Boolean,
  val hidden: Boolean,
  val state: String,
  val raw: String?,
)

@Entity(tableName = "reactions", primaryKeys = ["messageId", "deviceId"], indices = [Index("chatId")])
data class ReactionEntity(val messageId: String, val deviceId: String, val chatId: String, val senderName: String, val emoji: String)

@Entity(tableName = "pending_ops", indices = [Index("ref")])
data class PendingOpEntity(
  @androidx.room.PrimaryKey val serverId: String,
  val chatId: String,
  val ref: String,
  val kind: String,
  val senderDeviceId: String,
  val senderName: String,
  val body: String?,
  val emoji: String?,
)

@Entity(tableName = "device_names")
data class DeviceNameEntity(@androidx.room.PrimaryKey val deviceId: String, val name: String)

/** One row of the chat list. [title] already prefers this phone's custom name. */
data class ChatRow(
  val id: String,
  val title: String,
  val hubTitle: String,
  val direct: Boolean,
  val encrypted: Boolean,
  val gone: Boolean,
  val lastBody: String?,
  val lastSender: String?,
  val lastMine: Boolean?,
  val lastDeleted: Boolean?,
  val lastContent: String?,
  /** v4: the last message's attachment type and name (chat list preview "Photo", "Voice message", file name). */
  val lastMime: String?,
  val lastFileName: String?,
  val lastAt: String?,
  val lastState: String?,
  val lastCursor: Long?,
  val othersReadCursor: Long,
  val unread: Int,
  val pinnedAt: Long?,
  val archived: Boolean,
  val draft: String?,
  val customName: String?,
  val readOnly: Boolean,
  val type: String,
  val markedUnread: Boolean,
  /** The last message waits for the connection ([lastState] is SENDING then). */
  val lastQueued: Boolean = false,
)

/** A message found by search, with its chat's name. */
data class SearchHit(
  val localId: String,
  val chatId: String,
  val chatTitle: String,
  val senderName: String,
  val mine: Boolean,
  /** The text, or the caption of a file ("" without one). */
  val body: String,
  val createdAt: String,
  /** Type and name of the message's file; null for text. */
  val mime: String? = null,
  val fileName: String? = null,
) {
  val kind: HitKind get() = when {
    mime == null -> HitKind.TEXT
    mime.startsWith("image/") -> HitKind.PHOTO
    mime.startsWith("video/") -> HitKind.VIDEO
    mime.startsWith("audio/") -> HitKind.AUDIO
    else -> HitKind.FILE
  }
  /** What the file is called on screen, as in core Attachment.preview; null for text. */
  val media: String? get() = when (kind) {
    HitKind.TEXT -> null
    HitKind.PHOTO -> "Photo"
    HitKind.VIDEO -> "Video"
    HitKind.AUDIO -> "Voice message"
    HitKind.FILE -> fileName.orEmpty().ifBlank { "File" }
  }
}

enum class HitKind { TEXT, PHOTO, VIDEO, AUDIO, FILE }

/** Messages and space per chat, for the storage screen. */
data class ChatUsage(val chatId: String, val title: String, val direct: Boolean, val messages: Int, val bytes: Long)

/** First unread message of a chat and how many there are. */
data class UnreadStart(val localId: String, val count: Int)

/** Messages whose file name contains :q. Names the app makes up (photos, voice messages) are never shown, so they don't count. */
private const val NAMED = "SELECT f.messageLocalId FROM attachments f WHERE f.name LIKE '%' || :q || '%' ESCAPE '!' " +
  "AND f.name != 'Voice message.m4a' AND NOT (f.mime = 'image/jpeg' AND f.name GLOB 'IMG_????????_??????.jpg')"

@Dao
interface ChatDao {
  @Query("SELECT * FROM chats") suspend fun chats(): List<ChatEntity>
  @Query("SELECT * FROM chats WHERE id = :id") suspend fun chat(id: String): ChatEntity?
  @Query("SELECT * FROM chats WHERE id = :id") fun chatFlow(id: String): Flow<ChatEntity?>
  @Upsert suspend fun upsertChat(chat: ChatEntity)
  @Query("DELETE FROM chats WHERE id = :id") suspend fun deleteChat(id: String)
  @Query("SELECT EXISTS(SELECT 1 FROM chats)") suspend fun anyChat(): Boolean
  /** The device id I sent my messages with. */
  @Query("SELECT senderDeviceId FROM messages WHERE mine = 1 AND senderDeviceId != '' ORDER BY createdAt DESC LIMIT 1") suspend fun myDeviceId(): String?

  // The last message is found once per chat through the (chatId, cursor) index: first one without a cursor
  // (waiting to be sent, always last), else the highest cursor or a failed one written after it. Ordering by COALESCE(cursor, ...) read every message.
  @Query(
    """SELECT c.id, COALESCE(p.customName, c.title) AS title, c.title AS hubTitle, c.direct, c.encrypted, c.gone,
      m.body AS lastBody, m.senderName AS lastSender, m.mine AS lastMine, m.deleted AS lastDeleted, m.content AS lastContent,
      a.mime AS lastMime, a.name AS lastFileName, m.createdAt AS lastAt,
      CASE WHEN m.state = 'QUEUED' THEN 'SENDING' ELSE m.state END AS lastState, m.cursor AS lastCursor,
      c.othersReadCursor AS othersReadCursor,
      (SELECT COUNT(*) FROM messages n WHERE n.chatId = c.id AND n.mine = 0 AND n.hidden = 0 AND n.content != 'SYSTEM' AND n.cursor > c.readCursor) AS unread,
      p.pinnedAt AS pinnedAt, COALESCE(p.archived, 0) AS archived, p.draft AS draft, p.customName AS customName,
      c.readOnly AS readOnly, c.type AS type, COALESCE(p.markedUnread, 0) AS markedUnread,
      COALESCE(m.state = 'QUEUED', 0) AS lastQueued
    FROM chats c LEFT JOIN chat_prefs p ON p.chatId = c.id
      LEFT JOIN messages m ON m.localId = COALESCE(
        (SELECT u.localId FROM messages u WHERE u.chatId = c.id AND u.cursor IS NULL AND u.hidden = 0 AND u.state != 'FAILED' ORDER BY u.createdAt DESC LIMIT 1),
        (SELECT f.localId FROM messages f WHERE f.chatId = c.id AND f.cursor IS NULL AND f.hidden = 0 AND f.createdAt >= COALESCE(
          (SELECT n.createdAt FROM messages n WHERE n.chatId = c.id AND n.cursor IS NOT NULL AND n.hidden = 0 ORDER BY n.cursor DESC, n.createdAt DESC LIMIT 1), '')
          ORDER BY f.createdAt DESC LIMIT 1),
        (SELECT s.localId FROM messages s WHERE s.chatId = c.id AND s.cursor IS NOT NULL AND s.hidden = 0 ORDER BY s.cursor DESC, s.createdAt DESC LIMIT 1))
      LEFT JOIN attachments a ON a.messageLocalId = m.localId
    ORDER BY c.gone ASC, (p.pinnedAt IS NULL) ASC, p.pinnedAt DESC, COALESCE(m.createdAt, '') DESC, c.title""",
  )
  fun chatRows(): Flow<List<ChatRow>>

  // Prefs (this phone only).
  @Query("SELECT * FROM chat_prefs WHERE chatId = :chatId") suspend fun prefs(chatId: String): ChatPrefsEntity?
  @Query("SELECT * FROM chat_prefs WHERE chatId = :chatId") fun prefsFlow(chatId: String): Flow<ChatPrefsEntity?>
  @Upsert suspend fun upsertPrefs(prefs: ChatPrefsEntity)
  /** Reads and writes in one transaction, so two quick changes (a draft and a pin) both stay. */
  @Transaction suspend fun changePrefs(chatId: String, change: (ChatPrefsEntity) -> ChatPrefsEntity) =
    upsertPrefs(change(prefs(chatId) ?: ChatPrefsEntity(chatId)))
  @Query("DELETE FROM chat_prefs WHERE chatId = :chatId") suspend fun deletePrefs(chatId: String)

  // Search: plain LIKE over local history (small enough on a phone; FTS if it ever gets slow).
  @Query(
    """SELECT m.localId, m.chatId, COALESCE(p.customName, c.title) AS chatTitle, m.senderName, m.mine, COALESCE(m.body, '') AS body, m.createdAt,
      a.mime, a.name AS fileName
    FROM messages m JOIN chats c ON c.id = m.chatId LEFT JOIN chat_prefs p ON p.chatId = m.chatId LEFT JOIN attachments a ON a.messageLocalId = m.localId
    WHERE m.hidden = 0 AND m.deleted = 0 AND m.content IN ('TEXT', 'MEDIA')
      AND (m.body LIKE '%' || :q || '%' ESCAPE '!' OR (m.content = 'MEDIA' AND m.localId IN ($NAMED)))
    ORDER BY m.createdAt DESC LIMIT 100""",
  )
  suspend fun search(q: String): List<SearchHit>

  // Attachments.
  @Query("SELECT * FROM attachments WHERE messageLocalId = :id") suspend fun attachment(id: String): AttachmentEntity?
  @Upsert suspend fun upsertAttachment(a: AttachmentEntity)
  @Query("DELETE FROM attachments WHERE messageLocalId = :id") suspend fun deleteAttachment(id: String)
  @Query("SELECT * FROM attachments WHERE chatId = :chatId AND state = 'REMOTE'") suspend fun attachmentsToFetch(chatId: String): List<AttachmentEntity>
  @Query("SELECT * FROM attachments WHERE state = :state") suspend fun attachmentsInState(state: String): List<AttachmentEntity>
  @Query("SELECT * FROM attachments WHERE chatId = :chatId") fun attachmentsFlow(chatId: String): Flow<List<AttachmentEntity>>
  @Query("DELETE FROM attachments WHERE chatId = :chatId") suspend fun deleteAttachments(chatId: String)
  /** Photos and videos of a chat that are on this phone, newest first (chat info "Media"). */
  @Query(
    """SELECT a.* FROM attachments a JOIN messages m ON m.localId = a.messageLocalId
    WHERE a.chatId = :chatId AND a.state = 'READY' AND m.hidden = 0 AND m.deleted = 0 ORDER BY m.createdAt DESC""",
  )
  fun readyAttachments(chatId: String): Flow<List<AttachmentEntity>>

  // Starred.
  @Upsert suspend fun star(s: StarredEntity)
  @Query("DELETE FROM starred WHERE localId = :localId") suspend fun unstar(localId: String)
  @Query("SELECT localId FROM starred WHERE chatId = :chatId") fun starredIds(chatId: String): Flow<List<String>>
  @Query(
    """SELECT m.localId, m.chatId, COALESCE(p.customName, c.title) AS chatTitle, m.senderName, m.mine, COALESCE(m.body, '') AS body, m.createdAt,
      a.mime, a.name AS fileName
    FROM starred s JOIN messages m ON m.localId = s.localId JOIN chats c ON c.id = m.chatId LEFT JOIN chat_prefs p ON p.chatId = m.chatId
      LEFT JOIN attachments a ON a.messageLocalId = m.localId
    WHERE m.hidden = 0 AND m.deleted = 0 AND (:chatId IS NULL OR m.chatId = :chatId)
    ORDER BY s.starredAt DESC""",
  )
  fun starred(chatId: String?): Flow<List<SearchHit>>

  // Storage.
  @Query(
    """SELECT c.id AS chatId, COALESCE(p.customName, c.title) AS title, c.direct,
      (SELECT COUNT(*) FROM messages m WHERE m.chatId = c.id) AS messages,
      (SELECT COALESCE(SUM(LENGTH(COALESCE(m.body, '')) + LENGTH(COALESCE(m.raw, '')) + 120), 0) FROM messages m WHERE m.chatId = c.id)
        + (SELECT COALESCE(SUM(a.size), 0) FROM attachments a WHERE a.chatId = c.id AND a.state = 'READY') AS bytes
    FROM chats c LEFT JOIN chat_prefs p ON p.chatId = c.id ORDER BY bytes DESC""",
  )
  fun usage(): Flow<List<ChatUsage>>
  @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND hidden = 0") fun messageCount(chatId: String): Flow<Int>
  @Query("DELETE FROM reactions WHERE chatId = :chatId") suspend fun deleteReactions(chatId: String)
  @Query("DELETE FROM starred WHERE chatId = :chatId") suspend fun deleteStarred(chatId: String)
  @Query("DELETE FROM pending_ops WHERE chatId = :chatId") suspend fun deletePendingOpsOf(chatId: String)
  /** An agent's card by its id (see CardCodec.rawStart). `substr`, because LIKE has wildcards an id may contain. */
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND content = 'CONTROL' AND senderDeviceId = :sender AND hidden = 0 AND substr(raw, 1, length(:start)) = :start LIMIT 1")
  suspend fun byRawStart(chatId: String, sender: String, start: String): MessageEntity?
  /** The newest `hello` (a script's command list) of a chat, as stored raw JSON; null in ordinary chats. */
  @Query("SELECT raw FROM messages WHERE chatId = :chatId AND content = 'CONTROL' AND raw LIKE '{\"k\":\"hello\"%' ORDER BY COALESCE(cursor, 0) DESC LIMIT 1")
  fun latestHello(chatId: String): Flow<String?>
  /** This device introduced itself as a computer in the chat. */
  @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE chatId = :chatId AND senderDeviceId = :deviceId AND content = 'CONTROL' AND raw LIKE '{\"k\":\"hello\"%')")
  suspend fun saidHello(chatId: String, deviceId: String): Boolean
  /** Everything stored for one chat, oldest first (for export). */
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND hidden = 0 ORDER BY COALESCE(cursor, 9223372036854775807), createdAt")
  suspend fun allMessages(chatId: String): List<MessageEntity>

  @Query("SELECT * FROM messages WHERE serverId = :serverId") suspend fun message(serverId: String): MessageEntity?
  @Query("SELECT * FROM messages WHERE localId = :localId") suspend fun messageByLocalId(localId: String): MessageEntity?
  @Upsert suspend fun upsertMessage(message: MessageEntity)
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND content = 'LOCKED' AND hidden = 0") suspend fun locked(chatId: String): List<MessageEntity>
  @Query("SELECT senderName FROM messages WHERE chatId = :chatId AND mine = 0 AND content = 'TEXT' ORDER BY COALESCE(cursor, 0) DESC LIMIT 1")
  suspend fun otherSenderName(chatId: String): String?
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND hidden = 0 ORDER BY COALESCE(cursor, 9223372036854775807), createdAt")
  fun messagesFlow(chatId: String): Flow<List<MessageEntity>>
  @Query("DELETE FROM messages WHERE chatId = :chatId") suspend fun deleteMessages(chatId: String)
  @Query("DELETE FROM messages WHERE localId = :localId") suspend fun deleteMessage(localId: String)

  // A chat on screen shows only the newest part (see ChatWindow): everything from [floor] on, plus what has no cursor yet.
  @Query(
    """SELECT * FROM (
      SELECT * FROM messages WHERE chatId = :chatId AND hidden = 0 AND cursor >= :floor
      UNION ALL SELECT * FROM messages WHERE chatId = :chatId AND hidden = 0 AND cursor IS NULL)
    ORDER BY COALESCE(cursor, 9223372036854775807), createdAt""",
  )
  fun messagesFrom(chatId: String, floor: Long): Flow<List<MessageEntity>>
  /** Cursor of the [n]th visible message (0 = first) going back from below [below]; null when there are fewer. */
  @Query("SELECT cursor FROM messages WHERE chatId = :chatId AND hidden = 0 AND cursor < :below ORDER BY cursor DESC LIMIT 1 OFFSET :n")
  suspend fun cursorBack(chatId: String, below: Long, n: Int): Long?
  @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE chatId = :chatId AND hidden = 0 AND cursor < :floor)")
  suspend fun hasBelow(chatId: String, floor: Long): Boolean
  /** Fires again whenever any attachment changes. */
  @Query("SELECT COUNT(*) FROM attachments WHERE chatId = :chatId") fun attachmentTicks(chatId: String): Flow<Int>
  @Query("SELECT * FROM attachments WHERE messageLocalId IN (:ids)") suspend fun attachmentsOf(ids: List<String>): List<AttachmentEntity>
  @Query("SELECT * FROM attachments WHERE messageLocalId = :id") fun attachmentFlow(id: String): Flow<AttachmentEntity?>
  @Query("SELECT * FROM messages WHERE serverId IN (:ids)") suspend fun messagesByServerId(ids: List<String>): List<MessageEntity>
  /** Search inside one chat, newest first ([searchInChat] escapes the text). */
  @Query(
    """SELECT localId FROM messages WHERE chatId = :chatId AND hidden = 0 AND deleted = 0 AND content IN ('TEXT', 'MEDIA')
      AND (body LIKE '%' || :q || '%' ESCAPE '!' OR (content = 'MEDIA' AND localId IN ($NAMED AND f.chatId = :chatId)))
    ORDER BY COALESCE(cursor, 9223372036854775807) DESC, createdAt DESC LIMIT 500""",
  )
  suspend fun searchChat(chatId: String, q: String): List<String>

  @Query("SELECT localId FROM messages WHERE chatId = :chatId AND mine = 0 AND hidden = 0 AND content != 'SYSTEM' AND cursor > :after ORDER BY cursor LIMIT 1")
  suspend fun firstUnreadId(chatId: String, after: Long): String?
  @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND mine = 0 AND hidden = 0 AND content != 'SYSTEM' AND cursor > :after")
  suspend fun unreadCount(chatId: String, after: Long): Int

  // Sending (core ChatEngine).
  @Query(
    """SELECT * FROM messages WHERE chatId = :chatId AND cursor IS NULL AND serverId IS NULL AND mine = 1 AND hidden = 0 AND state != 'SENT'
    ORDER BY createdAt, rowid""",
  )
  suspend fun unsent(chatId: String): List<MessageEntity>
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND cursor IS NULL AND serverId IS NULL AND mine = 1 AND hidden = 1 AND state != 'SENT' ORDER BY createdAt, rowid")
  suspend fun hiddenUnsent(chatId: String): List<MessageEntity>

  /** Wallpaper settings of all chats that have their own. */
  @Query("SELECT wallpaper FROM chat_prefs WHERE wallpaper IS NOT NULL") suspend fun wallpapers(): List<String>

  // Clearing a chat (ChatStore.clearChat says which rows stay, empty and hidden).
  @Query(
    """DELETE FROM messages WHERE chatId = :chatId
    AND NOT (serverId IS NOT NULL AND COALESCE(cursor, 0) > :keepAfter)
    AND NOT (serverId IS NULL AND mine = 1 AND hidden = 1 AND deleted = 1)""",
  )
  suspend fun clearMessages(chatId: String, keepAfter: Long)
  @Query("UPDATE messages SET body = NULL, raw = NULL, content = 'TEXT', hidden = 1, deleted = 1 WHERE chatId = :chatId AND serverId IS NOT NULL")
  suspend fun emptyMessages(chatId: String)
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND cursor IS NOT NULL ORDER BY cursor DESC, createdAt DESC LIMIT 1")
  suspend fun newest(chatId: String): MessageEntity?
  @Query("SELECT * FROM pending_ops WHERE kind = 'local-delete'") suspend fun localDeletes(): List<PendingOpEntity>

  // Sign-out page.
  @Query("SELECT COUNT(*) FROM messages WHERE hidden = 0 AND content != 'SYSTEM'") suspend fun countMessages(): Int
  @Query("SELECT COUNT(*) FROM chats") suspend fun countChats(): Int
  @Query("SELECT COUNT(*) FROM messages WHERE cursor IS NULL AND serverId IS NULL AND hidden = 0 AND state != 'SENT'") suspend fun countUnsent(): Int

  @Upsert suspend fun savePendingOp(op: PendingOpEntity)
  /** In the order they came: hub ids are random, and the last of two edits must win. */
  @Query("SELECT * FROM pending_ops WHERE ref = :ref ORDER BY rowid") suspend fun pendingOps(ref: String): List<PendingOpEntity>
  @Query("DELETE FROM pending_ops WHERE ref = :ref") suspend fun deletePendingOps(ref: String)

  @Upsert suspend fun setReaction(r: ReactionEntity)
  @Query("DELETE FROM reactions WHERE messageId = :messageId AND deviceId = :deviceId") suspend fun removeReaction(messageId: String, deviceId: String)
  @Query("SELECT * FROM reactions WHERE chatId = :chatId") fun reactionsFlow(chatId: String): Flow<List<ReactionEntity>>

  @Upsert suspend fun saveNames(names: List<DeviceNameEntity>)
  @Query("SELECT name FROM device_names WHERE deviceId = :id") suspend fun deviceName(id: String): String?
}

@Database(
  entities = [
    ChatEntity::class, MessageEntity::class, ReactionEntity::class, PendingOpEntity::class, DeviceNameEntity::class,
    ChatPrefsEntity::class, StarredEntity::class, AgentRoomEntity::class, AgentMessageEntity::class, AttachmentEntity::class,
  ],
  version = 5,
  exportSchema = true,
  // v2 only adds tables and columns with defaults, so Room writes the migration.
  // v3 adds the agent room tables (AgentDb.kt).
  // v4 adds attachments.
  autoMigrations = [
    androidx.room.AutoMigration(from = 1, to = 2), androidx.room.AutoMigration(from = 2, to = 3), androidx.room.AutoMigration(from = 3, to = 4),
    androidx.room.AutoMigration(from = 4, to = 5),
  ],
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun chats(): ChatDao
  abstract fun agents(): AgentDao

  companion object {
    fun open(context: Context): AppDatabase =
      Room.databaseBuilder(context, AppDatabase::class.java, "linkwell.db").build()
  }
}

/** Searches text, captions and file names of all chats, newest first; [query] is matched literally (no SQL wildcards). */
suspend fun ChatDao.searchText(query: String): List<SearchHit> {
  val q = query.trim()
  return if (q.isEmpty()) emptyList() else search(literal(q))
}

/** Local ids of the messages of one chat whose text, caption or file name contains [query], newest first. Covers all stored history, not only what is on screen. */
suspend fun ChatDao.searchInChat(chatId: String, query: String): List<String> {
  val q = query.trim()
  return if (q.isEmpty()) emptyList() else searchChat(chatId, literal(q))
}

private fun literal(q: String) = q.replace("!", "!!").replace("%", "!%").replace("_", "!_")

/** Updates this phone's settings for a chat in one step (creates the row if needed). */
suspend fun ChatDao.updatePrefs(chatId: String, change: (ChatPrefsEntity) -> ChatPrefsEntity) =
  changePrefs(chatId, change)
