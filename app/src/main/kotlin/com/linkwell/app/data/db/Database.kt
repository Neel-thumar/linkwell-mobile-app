package com.linkwell.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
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
)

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

/** One row of the chat list. */
data class ChatRow(
  val id: String,
  val title: String,
  val direct: Boolean,
  val encrypted: Boolean,
  val gone: Boolean,
  val lastBody: String?,
  val lastSender: String?,
  val lastMine: Boolean?,
  val lastDeleted: Boolean?,
  val lastContent: String?,
  val lastAt: String?,
  val lastState: String?,
  val lastCursor: Long?,
  val othersReadCursor: Long,
  val unread: Int,
)

private const val LAST = "FROM messages m WHERE m.chatId = c.id AND m.hidden = 0 ORDER BY COALESCE(m.cursor, 9223372036854775807) DESC, m.createdAt DESC LIMIT 1"

@Dao
interface ChatDao {
  @Query("SELECT * FROM chats") suspend fun chats(): List<ChatEntity>
  @Query("SELECT * FROM chats WHERE id = :id") suspend fun chat(id: String): ChatEntity?
  @Query("SELECT * FROM chats WHERE id = :id") fun chatFlow(id: String): Flow<ChatEntity?>
  @Upsert suspend fun upsertChat(chat: ChatEntity)
  @Query("DELETE FROM chats WHERE id = :id") suspend fun deleteChat(id: String)

  @Query(
    """SELECT c.id, c.title, c.direct, c.encrypted, c.gone,
      (SELECT m.body $LAST) AS lastBody,
      (SELECT m.senderName $LAST) AS lastSender,
      (SELECT m.mine $LAST) AS lastMine,
      (SELECT m.deleted $LAST) AS lastDeleted,
      (SELECT m.content $LAST) AS lastContent,
      (SELECT m.createdAt $LAST) AS lastAt,
      (SELECT m.state $LAST) AS lastState,
      (SELECT m.cursor $LAST) AS lastCursor,
      c.othersReadCursor AS othersReadCursor,
      (SELECT COUNT(*) FROM messages m WHERE m.chatId = c.id AND m.mine = 0 AND m.hidden = 0 AND m.cursor > c.readCursor) AS unread
    FROM chats c ORDER BY c.gone ASC, COALESCE(lastAt, '') DESC, c.title""",
  )
  fun chatRows(): Flow<List<ChatRow>>

  @Query("SELECT * FROM messages WHERE serverId = :serverId") suspend fun message(serverId: String): MessageEntity?
  @Query("SELECT * FROM messages WHERE localId = :localId") suspend fun messageByLocalId(localId: String): MessageEntity?
  @Upsert suspend fun upsertMessage(message: MessageEntity)
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND content = 'LOCKED' AND hidden = 0") suspend fun locked(chatId: String): List<MessageEntity>
  @Query("SELECT * FROM messages WHERE chatId = :chatId AND hidden = 0 ORDER BY COALESCE(cursor, 9223372036854775807), createdAt")
  fun messagesFlow(chatId: String): Flow<List<MessageEntity>>
  @Query("DELETE FROM messages WHERE chatId = :chatId") suspend fun deleteMessages(chatId: String)

  @Upsert suspend fun savePendingOp(op: PendingOpEntity)
  @Query("SELECT * FROM pending_ops WHERE ref = :ref ORDER BY serverId") suspend fun pendingOps(ref: String): List<PendingOpEntity>
  @Query("DELETE FROM pending_ops WHERE ref = :ref") suspend fun deletePendingOps(ref: String)

  @Upsert suspend fun setReaction(r: ReactionEntity)
  @Query("DELETE FROM reactions WHERE messageId = :messageId AND deviceId = :deviceId") suspend fun removeReaction(messageId: String, deviceId: String)
  @Query("SELECT * FROM reactions WHERE chatId = :chatId") fun reactionsFlow(chatId: String): Flow<List<ReactionEntity>>

  @Upsert suspend fun saveNames(names: List<DeviceNameEntity>)
  @Query("SELECT name FROM device_names WHERE deviceId = :id") suspend fun deviceName(id: String): String?
}

@Database(
  entities = [ChatEntity::class, MessageEntity::class, ReactionEntity::class, PendingOpEntity::class, DeviceNameEntity::class],
  version = 1,
  exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun chats(): ChatDao

  companion object {
    fun open(context: Context): AppDatabase =
      Room.databaseBuilder(context, AppDatabase::class.java, "linkwell.db").build()
  }
}
