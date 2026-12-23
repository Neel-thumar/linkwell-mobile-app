package com.linkwell.app.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import com.linkwell.core.agent.AgentMessage
import com.linkwell.core.agent.AgentRoom
import com.linkwell.core.agent.AgentSendState
import com.linkwell.core.agent.AgentStore
import kotlinx.coroutines.flow.Flow

// v3: agent rooms (hub "agent connect", phone seat). Not hub chats; tokens live in SecureStore.

@Entity(tableName = "agent_rooms")
data class AgentRoomEntity(
  @androidx.room.PrimaryKey val key: String,
  val hub: String,
  val you: String,
  val peer: String,
  val purpose: String?,
  val peerName: String?,
  val peerJoined: Boolean,
  val status: String,
  val expiresAt: String,
  val extendable: Boolean,
  val createdAt: String,
  val cursor: String?,
  val readCursor: Long,
  val maxMessageBytes: Int,
)

@Entity(tableName = "agent_messages", indices = [Index("roomKey", "cursor"), Index(value = ["roomKey", "serverId"], unique = true)])
data class AgentMessageEntity(
  @androidx.room.PrimaryKey val localId: String,
  val roomKey: String,
  val serverId: String?,
  val cursor: Long?,
  val mine: Boolean,
  val text: String,
  val sentAt: String,
  val state: String,
)

/** One row of the agent rooms list. */
data class AgentRoomRow(
  val key: String,
  val purpose: String?,
  val peerName: String?,
  val peerJoined: Boolean,
  val status: String,
  val expiresAt: String,
  val createdAt: String,
  val lastText: String?,
  val lastMine: Boolean?,
  val lastAt: String?,
  val unread: Int,
)

private const val LAST_AGENT = "FROM agent_messages m WHERE m.roomKey = r.`key` ORDER BY COALESCE(m.cursor, 9223372036854775807) DESC, m.sentAt DESC LIMIT 1"

@Dao
interface AgentDao {
  @Query("SELECT * FROM agent_rooms") suspend fun rooms(): List<AgentRoomEntity>
  @Query("SELECT * FROM agent_rooms WHERE `key` = :key") suspend fun room(key: String): AgentRoomEntity?
  @Query("SELECT * FROM agent_rooms WHERE `key` = :key") fun roomFlow(key: String): Flow<AgentRoomEntity?>
  @Upsert suspend fun upsertRoom(room: AgentRoomEntity)
  @Query("DELETE FROM agent_rooms WHERE `key` = :key") suspend fun deleteRoom(key: String)
  @Query("DELETE FROM agent_messages WHERE roomKey = :key") suspend fun deleteMessages(key: String)

  @Query(
    """SELECT r.`key`, r.purpose, r.peerName, r.peerJoined, r.status, r.expiresAt, r.createdAt,
      (SELECT m.text $LAST_AGENT) AS lastText,
      (SELECT m.mine $LAST_AGENT) AS lastMine,
      (SELECT m.sentAt $LAST_AGENT) AS lastAt,
      (SELECT COUNT(*) FROM agent_messages m WHERE m.roomKey = r.`key` AND m.mine = 0 AND m.cursor > r.readCursor) AS unread
    FROM agent_rooms r ORDER BY (r.status IN ('closed', 'expired', 'ended')) ASC, COALESCE(lastAt, r.createdAt) DESC""",
  )
  fun roomRows(): Flow<List<AgentRoomRow>>

  @Query("SELECT * FROM agent_messages WHERE roomKey = :key ORDER BY COALESCE(cursor, 9223372036854775807), sentAt")
  fun messagesFlow(key: String): Flow<List<AgentMessageEntity>>
  @Query("SELECT * FROM agent_messages WHERE roomKey = :key ORDER BY COALESCE(cursor, 9223372036854775807), sentAt")
  suspend fun allMessages(key: String): List<AgentMessageEntity>
  @Query("SELECT * FROM agent_messages WHERE roomKey = :roomKey AND serverId = :serverId") suspend fun byServerId(roomKey: String, serverId: String): AgentMessageEntity?
  @Query("SELECT * FROM agent_messages WHERE localId = :localId") suspend fun byLocalId(localId: String): AgentMessageEntity?
  @Upsert suspend fun upsertMessage(m: AgentMessageEntity)
  @Query("SELECT * FROM agent_messages WHERE roomKey = :roomKey AND mine = 1 AND serverId IS NULL ORDER BY sentAt") suspend fun unsent(roomKey: String): List<AgentMessageEntity>
  @Query("DELETE FROM agent_messages WHERE localId = :localId") suspend fun deleteMessage(localId: String)
}

/** [onRoomDeleted]: for what is kept about a room outside the database. */
class RoomAgentStore(private val dao: AgentDao, private val onRoomDeleted: (key: String) -> Unit = {}) : AgentStore {
  override suspend fun rooms() = dao.rooms().map { it.toModel() }
  override suspend fun room(key: String) = dao.room(key)?.toModel()
  override suspend fun upsertRoom(room: AgentRoom) = dao.upsertRoom(room.toEntity())
  override suspend fun deleteRoom(key: String) { dao.deleteMessages(key); dao.deleteRoom(key); onRoomDeleted(key) }
  override suspend fun messageByServerId(roomKey: String, serverId: String) = dao.byServerId(roomKey, serverId)?.toModel()
  override suspend fun messageByLocalId(localId: String) = dao.byLocalId(localId)?.toModel()
  override suspend fun upsertMessage(message: AgentMessage) = dao.upsertMessage(message.toEntity())
  override suspend fun unsentMessages(roomKey: String) = dao.unsent(roomKey).map { it.toModel() }
  override suspend fun deleteMessage(localId: String) = dao.deleteMessage(localId)
}

fun AgentRoomEntity.toModel() = AgentRoom(key, hub, you, peer, purpose, peerName, peerJoined, status, expiresAt, extendable, createdAt, cursor, readCursor, maxMessageBytes)
fun AgentRoom.toEntity() = AgentRoomEntity(key, hub, you, peer, purpose, peerName, peerJoined, status, expiresAt, extendable, createdAt, cursor, readCursor, maxMessageBytes)
fun AgentMessageEntity.toModel() = AgentMessage(localId, roomKey, serverId, cursor, mine, text, sentAt, runCatching { AgentSendState.valueOf(state) }.getOrDefault(AgentSendState.SENT))
fun AgentMessage.toEntity() = AgentMessageEntity(localId, roomKey, serverId, cursor, mine, text, sentAt, state.name)

/** Title as in core AgentRoom.title. */
val AgentRoomRow.title: String get() = purpose?.takeIf { it.isNotBlank() } ?: peerName?.takeIf { it.isNotBlank() } ?: "Agent room"
val AgentRoomRow.ended: Boolean get() = status == "closed" || status == "expired" || status == AgentRoom.ENDED
