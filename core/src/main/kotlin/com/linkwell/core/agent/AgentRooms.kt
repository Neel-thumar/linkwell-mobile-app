package com.linkwell.core.agent

import com.linkwell.core.hub.HubException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * An agent room this phone sits in (hub "agent connect", phone seat). Not a hub chat:
 * no account, no encryption, no read receipts; the room token is the only credential.
 * [key] is a local id (the hub gives rooms no id to seat holders).
 */
data class AgentRoom(
  val key: String,
  val hub: String,
  /** Our side ("a"/"b") and the agent's. */
  val you: String,
  val peer: String,
  val purpose: String?,
  /** Name the agent gave when it joined. */
  val peerName: String?,
  val peerJoined: Boolean,
  /** waiting | open | closed | expired, or [ENDED] when the hub no longer accepts our token. */
  val status: String,
  val expiresAt: String,
  val extendable: Boolean,
  val createdAt: String,
  /** Pass as `after` next time. */
  val cursor: String? = null,
  /** Highest message cursor seen on screen (unread counts). */
  val readCursor: Long = 0,
  val maxMessageBytes: Int = 262144,
) {
  val title: String get() = purpose?.takeIf { it.isNotBlank() } ?: peerName?.takeIf { it.isNotBlank() } ?: "Agent room"
  /** No more messages can be sent or read on the hub. */
  val ended: Boolean get() = status == "closed" || status == "expired" || status == ENDED

  companion object {
    const val ENDED = "ended"
  }
}

enum class AgentSendState { SENDING, SENT, FAILED }

data class AgentMessage(
  /** Local id; also the Idempotency-Key, so a retry is stored once on the hub. */
  val localId: String,
  val roomKey: String,
  val serverId: String?,
  val cursor: Long?,
  val mine: Boolean,
  val text: String,
  val sentAt: String,
  val state: AgentSendState = AgentSendState.SENT,
)

/** Local storage for rooms and their messages (Room in the app, a fake in tests). */
interface AgentStore {
  suspend fun rooms(): List<AgentRoom>
  suspend fun room(key: String): AgentRoom?
  suspend fun upsertRoom(room: AgentRoom)
  suspend fun deleteRoom(key: String)
  suspend fun messageByServerId(roomKey: String, serverId: String): AgentMessage?
  suspend fun messageByLocalId(localId: String): AgentMessage?
  suspend fun upsertMessage(message: AgentMessage)
  /** My messages without a hub id (sending or failed), oldest first. */
  suspend fun unsentMessages(roomKey: String): List<AgentMessage>
  suspend fun deleteMessage(localId: String)
}

/** Room tokens (`lwa_`), kept encrypted by the app. */
interface AgentTokens {
  suspend fun token(roomKey: String): String?
  suspend fun save(roomKey: String, token: String)
  suspend fun remove(roomKey: String)
}

/**
 * Agent rooms on this phone: join by link, start a room for an agent, chat (long-poll
 * while the room is on screen), extend, invite or replace the agent, end, forget.
 * A 401 means the room ended or our seat was replaced: the room is marked [AgentRoom.ENDED]
 * and its token dropped. Spec: hub llms.txt "Agent connect", phone seats.
 */
class AgentRooms(
  private val api: AgentApi,
  private val store: AgentStore,
  private val tokens: AgentTokens,
  private val now: () -> Instant = Instant::now,
) {
  private val locks = ConcurrentHashMap<String, Mutex>()
  private fun lock(key: String) = locks.getOrPut(key) { Mutex() }
  /** Messages a call of this process is sending. Other SENDING rows were cut off by a kill. */
  private val inFlight = ConcurrentHashMap.newKeySet<String>()

  suspend fun preview(link: AgentLink): AgentPreview = api.preview(link)

  /** Claims a phone link; returns the new room's key. */
  suspend fun join(link: AgentLink, name: String?): String {
    val claim = api.claim(link, name?.trim()?.take(60))
    require(claim.kind == "phone") { "This link is for an AI agent. Open the phone link the agent or the website gave you." }
    val key = UUID.randomUUID().toString()
    tokens.save(key, claim.token)
    store.upsertRoom(fromDto(key, link.hub, claim.you, claim.peer, claim.room, null))
    return key
  }

  /**
   * Starts a room with this phone as one side and returns its key plus the agent's
   * invite (a link and a ready-to-paste message for the user to give their agent).
   */
  suspend fun start(hub: String, purpose: String?, name: String?): Pair<String, AgentInviteResponse> {
    val made = api.createRoom(hub, purpose?.trim()?.take(200))
    val phoneSlot = made.room.slots.firstOrNull { it.kind == "phone" }?.slot ?: "b"
    val secret = requireNotNull(made.links[phoneSlot]) { "The hub did not return a phone link" }
    val key = join(AgentLink(hub, secret), name)
    // A fresh agent link that comes with a ready message (the create answer has only the secret).
    return key to newAgentLink(key, replace = false)
  }

  /** New join link for the agent's side; [replace] also cuts off the agent that joined. */
  suspend fun newAgentLink(key: String, replace: Boolean): AgentInviteResponse = guarded(key) { room, token ->
    val r = api.invite(room.hub, token, room.peer, replace)
    r.room?.let { store.upsertRoom(update(room, it)) }
    r
  }

  /**
   * Fetches what is new; with [waitSeconds] > 0 waits (long-poll) until something
   * happens (message, join, extend, close). Returns how many messages arrived.
   */
  suspend fun sync(key: String, waitSeconds: Int = 0): Int {
    val room = store.room(key) ?: return 0
    if (room.ended) return 0
    val token = tokens.token(key) ?: return markEnded(room).let { 0 }
    var count = 0
    var after = room.cursor
    var wait = waitSeconds
    while (true) {
      val page = try {
        api.messages(room.hub, token, after, wait)
      } catch (e: HubException.Unauthorized) {
        markEnded(store.room(key) ?: room); return count
      }
      // Apply under the room lock so a send in flight stores its id first (no duplicates).
      lock(key).withLock {
        val current = store.room(key) ?: return count
        failBrokenOff(key)
        for (m in page.messages) {
          if (store.messageByServerId(key, m.id) != null) continue
          // Only this phone holds our side, so an unknown message of ours is one whose answer got lost.
          val sent = if (m.from == current.you) store.unsentMessages(key).firstOrNull { it.text == m.text } else null
          if (sent != null) { store.upsertMessage(sent.arrived(m.id, m.cursor, m.sentAt)); continue }
          store.upsertMessage(AgentMessage(m.id, key, m.id, m.cursor.toLongOrNull(), m.from == current.you, m.text, m.sentAt))
          count++
        }
        // A quiet long-poll changes nothing: no write, so no redraw every 25 s.
        val next = update(current, page.room).copy(cursor = page.nextCursor ?: current.cursor)
        if (next != current) store.upsertRoom(next)
      }
      after = page.nextCursor ?: after
      if (!page.more) break
      wait = 0
    }
    return count
  }

  /** Marks messages whose sending was cut off by a kill as FAILED, also in an ended room. [sync] does it too. */
  suspend fun recover(key: String) = lock(key).withLock { failBrokenOff(key) }

  /** Call with the room lock. */
  private suspend fun failBrokenOff(key: String) {
    for (m in store.unsentMessages(key)) {
      if (m.state == AgentSendState.SENDING && m.localId !in inFlight) store.upsertMessage(m.copy(state = AgentSendState.FAILED))
    }
  }

  /** Sends text. Shows at once as SENDING; FAILED can be retried with [retry]. */
  suspend fun send(key: String, text: String): AgentMessage {
    val room = requireNotNull(store.room(key)) { "Unknown room" }
    require(!room.ended) { "This room has ended" }
    val local = AgentMessage("agentmsg-" + UUID.randomUUID(), key, null, null, true, text, now().toString(), AgentSendState.SENDING)
    return publish(room, local)
  }

  suspend fun retry(localId: String): AgentMessage? {
    val m = store.messageByLocalId(localId)?.takeIf { it.state == AgentSendState.FAILED } ?: return null
    val room = store.room(m.roomKey) ?: return null
    return publish(room, m)
  }

  private fun AgentMessage.arrived(id: String, cursor: String, at: String) =
    copy(serverId = id, cursor = cursor.toLongOrNull(), sentAt = at, state = AgentSendState.SENT)

  private suspend fun publish(room: AgentRoom, local: AgentMessage): AgentMessage {
    inFlight += local.localId
    try {
      store.upsertMessage(local.copy(state = AgentSendState.SENDING))
      return lock(room.key).withLock {
        // A sync that ran before our turn may have found that an earlier try had arrived.
        store.messageByLocalId(local.localId)?.takeIf { it.serverId != null }?.let { return@withLock it }
        try {
          val token = tokens.token(room.key) ?: throw HubException.Unauthorized("Room ended")
          val sent = api.send(room.hub, token, local.text, local.localId)
          store.room(room.key)?.let { store.upsertRoom(update(it, sent.room)) }
          freeServerId(room.key, sent.id, local.localId)
          local.arrived(sent.id, sent.cursor, sent.sentAt).also { store.upsertMessage(it) }
        } catch (e: Exception) {
          withContext(NonCancellable) {
            store.upsertMessage(local.copy(state = AgentSendState.FAILED))
            if (e is HubException.Unauthorized) store.room(room.key)?.let { markEnded(it) }
          }
          throw e
        }
      }
    } finally {
      inFlight -= local.localId
    }
  }

  /**
   * The hub says [serverId] is the message [localId], so no other row can be it: a second copy (stored by
   * an earlier version of the app) goes; another unsent message with the same words, which sync had taken
   * for this one, is unsent again.
   */
  private suspend fun freeServerId(roomKey: String, serverId: String, localId: String) {
    val other = store.messageByServerId(roomKey, serverId)?.takeIf { it.localId != localId } ?: return
    if (other.localId == serverId) store.deleteMessage(other.localId)
    else store.upsertMessage(other.copy(serverId = null, cursor = null, state = AgentSendState.FAILED))
  }

  /** Moves the end to the phone lifetime (24 h) from now. */
  suspend fun extend(key: String) = guarded(key) { room, token ->
    val r = api.extend(room.hub, token)
    store.upsertRoom(update(room, r.room))
  }

  /** Ends the room for everyone. The history stays on this phone. */
  suspend fun close(key: String) = guarded(key) { room, token ->
    api.close(room.hub, token)
    store.upsertRoom(room.copy(status = "closed"))
  }

  /** Forgets the room on this phone (messages and token). Does not end it on the hub. */
  suspend fun forget(key: String) {
    tokens.remove(key)
    store.deleteRoom(key)
  }

  suspend fun markRead(key: String, cursor: Long) {
    val room = store.room(key) ?: return
    if (cursor > room.readCursor) store.upsertRoom(room.copy(readCursor = cursor))
  }

  /** Seconds until the room ends, from our clock (rooms carry the hub's own `expiresInSeconds` at sync time). */
  fun secondsLeft(room: AgentRoom): Long =
    runCatching { Instant.parse(room.expiresAt).epochSecond - now().epochSecond }.getOrDefault(0).coerceAtLeast(0)

  private suspend fun <T> guarded(key: String, block: suspend (AgentRoom, String) -> T): T {
    val room = requireNotNull(store.room(key)) { "Unknown room" }
    val token = tokens.token(key) ?: run { markEnded(room); throw HubException.Unauthorized("This room has ended") }
    return try {
      block(room, token)
    } catch (e: HubException.Unauthorized) {
      markEnded(store.room(key) ?: room); throw e
    }
  }

  private suspend fun markEnded(room: AgentRoom) {
    tokens.remove(room.key)
    if (!room.ended) store.upsertRoom(room.copy(status = AgentRoom.ENDED))
  }

  private fun update(room: AgentRoom, dto: AgentRoomDto): AgentRoom {
    val peer = dto.slots.firstOrNull { it.slot == room.peer }
    return room.copy(
      status = dto.status, purpose = dto.purpose, expiresAt = dto.expiresAt, extendable = dto.extendable,
      peerName = peer?.name ?: room.peerName, peerJoined = peer?.claimed ?: room.peerJoined,
      maxMessageBytes = dto.maxMessageBytes,
    )
  }

  private fun fromDto(key: String, hub: String, you: String, peer: String, dto: AgentRoomDto, cursor: String?): AgentRoom {
    val p = dto.slots.firstOrNull { it.slot == peer }
    return AgentRoom(
      key = key, hub = hub, you = you, peer = peer, purpose = dto.purpose, peerName = p?.name, peerJoined = p?.claimed == true,
      status = dto.status, expiresAt = dto.expiresAt, extendable = dto.extendable, createdAt = dto.createdAt, cursor = cursor,
      maxMessageBytes = dto.maxMessageBytes,
    )
  }
}
