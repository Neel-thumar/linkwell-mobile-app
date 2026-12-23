package com.linkwell.core

import com.linkwell.core.agent.AgentApi
import com.linkwell.core.agent.AgentClaimResponse
import com.linkwell.core.agent.AgentExtendResponse
import com.linkwell.core.agent.AgentInviteResponse
import com.linkwell.core.agent.AgentLink
import com.linkwell.core.agent.AgentLinks
import com.linkwell.core.agent.AgentMessage
import com.linkwell.core.agent.AgentMessageDto
import com.linkwell.core.agent.AgentMessagesResponse
import com.linkwell.core.agent.AgentPreview
import com.linkwell.core.agent.AgentRoom
import com.linkwell.core.agent.AgentRoomDto
import com.linkwell.core.agent.AgentRooms
import com.linkwell.core.agent.AgentSendResponse
import com.linkwell.core.agent.AgentSendState
import com.linkwell.core.agent.AgentSlotDto
import com.linkwell.core.agent.AgentStore
import com.linkwell.core.agent.AgentTokens
import com.linkwell.core.agent.CreateAgentRoomResponse
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECRET = "lwl_abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"

class AgentLinksTest {
  @Test fun `phone links from QR, app link and custom scheme`() {
    assertEquals(AgentLink("https://hub.example", SECRET), AgentLinks.parse("https://hub.example/agent-connect/phone#$SECRET"))
    assertEquals(AgentLink("http://127.0.0.1:3000", SECRET), AgentLinks.parse("http://127.0.0.1:3000/agent-connect/phone#$SECRET"))
    assertEquals(AgentLink("https://hub.example", SECRET), AgentLinks.parse("https://hub.example/agent-connect/watch#lww_xyz&p=$SECRET"))
    assertEquals(
      AgentLink("https://hub.example", SECRET),
      AgentLinks.parse("linkwell://agent-connect?hub=https%3A%2F%2Fhub.example&link=$SECRET"),
    )
  }

  @Test fun `agent links and junk are not phone links`() {
    assertNull(AgentLinks.parse("https://hub.example/agent-connect/c/$SECRET"))
    assertTrue(AgentLinks.isAgentSeatLink("https://hub.example/agent-connect/c/$SECRET"))
    assertNull(AgentLinks.parse("https://hub.example/agent-connect/phone#nope"))
    assertNull(AgentLinks.parse("linkwell://agent-connect?hub=ftp%3A%2F%2Fx&link=$SECRET"))
    assertNull(AgentLinks.parse("linkwell://join?v=1"))
    assertNull(AgentLinks.parse("hello"))
  }
}

/** A one-room hub: seat "a" is the agent, "b" the phone. */
private class FakeAgentHub : AgentApi {
  var status = "waiting"
  var agentName: String? = null
  var agentJoined = false
  var expiresAt = "2026-12-20T12:00:00Z"
  val messages = mutableListOf<AgentMessageDto>()
  val keys = mutableMapOf<String, String>() // idempotency key -> message id
  var claimed = false
  var cursor = 0
  var token = "lwa_phone"
  var linkKind = "phone"

  fun dto() = AgentRoomDto(
    status, "Plan the trip", "2026-12-19T12:00:00Z", expiresAt, extendable = true,
    slots = listOf(AgentSlotDto("a", "agent", agentName, agentJoined), AgentSlotDto("b", "phone", "me", claimed)),
  )
  fun agentSays(text: String) { messages += AgentMessageDto("m${++cursor}", "$cursor", "a", text, "2026-12-19T12:00:0${cursor % 10}Z") }
  private fun check(t: String) { if (t != token || status == "closed") throw HubException.Unauthorized("room ended") }

  override suspend fun createRoom(hub: String, purpose: String?) = CreateAgentRoomResponse(dto(), mapOf("a" to "lwl_agent", "b" to SECRET))
  override suspend fun preview(link: AgentLink) = AgentPreview("b", "a", dto())
  override suspend fun claim(link: AgentLink, name: String?): AgentClaimResponse {
    if (claimed) throw HubException.NotFound("used")
    claimed = true
    return AgentClaimResponse(token, "b", linkKind, "a", dto())
  }
  override suspend fun messages(hub: String, token: String, after: String?, waitSeconds: Int, limit: Int): AgentMessagesResponse {
    check(token)
    val newer = messages.filter { after == null || it.cursor.toInt() > after.toInt() }
    val page = newer.take(limit)
    return AgentMessagesResponse(page, page.lastOrNull()?.cursor ?: after, newer.size > limit, dto())
  }
  override suspend fun send(hub: String, token: String, text: String, idempotencyKey: String): AgentSendResponse {
    check(token)
    val existing = keys[idempotencyKey]?.let { id -> messages.first { it.id == id } }
    val m = existing ?: AgentMessageDto("m${++cursor}", "$cursor", "b", text, "2026-12-19T12:00:00Z").also { messages += it; keys[idempotencyKey] = it.id }
    return AgentSendResponse(m.id, m.cursor, m.from, m.text, m.sentAt, existing != null, dto())
  }
  override suspend fun invite(hub: String, token: String, slot: String, replace: Boolean): AgentInviteResponse {
    check(token)
    if (replace) { agentJoined = false; agentName = null; status = "waiting" }
    return AgentInviteResponse(slot, "agent", "lwl_new", "https://hub/agent-connect/c/lwl_new", "2026-12-19T12:30:00Z", "Join: https://hub/agent-connect/c/lwl_new", dto())
  }
  override suspend fun extend(hub: String, token: String): AgentExtendResponse { check(token); expiresAt = "2026-12-21T12:00:00Z"; return AgentExtendResponse(expiresAt, dto()) }
  override suspend fun close(hub: String, token: String): Boolean { check(token); status = "closed"; return true }
}

private class FakeAgentStore : AgentStore {
  val rooms = linkedMapOf<String, AgentRoom>()
  val messages = linkedMapOf<String, AgentMessage>()
  override suspend fun rooms() = rooms.values.toList()
  override suspend fun room(key: String) = rooms[key]
  override suspend fun upsertRoom(room: AgentRoom) { rooms[room.key] = room }
  override suspend fun deleteRoom(key: String) { rooms.remove(key); messages.values.removeAll { it.roomKey == key } }
  override suspend fun messageByServerId(roomKey: String, serverId: String) = messages.values.firstOrNull { it.roomKey == roomKey && it.serverId == serverId }
  override suspend fun messageByLocalId(localId: String) = messages[localId]
  override suspend fun upsertMessage(message: AgentMessage) {
    // Like the unique index in the app's database: a second row with the same hub id is refused.
    check(message.serverId == null || messages.values.none { it.localId != message.localId && it.roomKey == message.roomKey && it.serverId == message.serverId }) { "UNIQUE constraint failed" }
    messages[message.localId] = message
  }
  override suspend fun unsentMessages(roomKey: String) = of(roomKey).filter { it.mine && it.serverId == null }.sortedBy { it.sentAt }
  override suspend fun deleteMessage(localId: String) { messages.remove(localId) }
  fun of(key: String) = messages.values.filter { it.roomKey == key }
}

private class FakeAgentTokens : AgentTokens {
  val map = mutableMapOf<String, String>()
  override suspend fun token(roomKey: String) = map[roomKey]
  override suspend fun save(roomKey: String, token: String) { map[roomKey] = token }
  override suspend fun remove(roomKey: String) { map.remove(roomKey) }
}

class AgentRoomsTest {
  private val hub = FakeAgentHub()
  private val store = FakeAgentStore()
  private val tokens = FakeAgentTokens()
  private val rooms = AgentRooms(hub, store, tokens)
  private val link = AgentLink("https://hub.example", SECRET)

  @Test fun `join, chat both ways without duplicates`() = runTest {
    val key = rooms.join(link, "Neel")
    assertEquals("lwa_phone", tokens.map[key])
    assertEquals("waiting", store.rooms[key]!!.status)
    hub.agentJoined = true; hub.agentName = "planner"; hub.status = "open"
    hub.agentSays("hello, what should I plan?")
    assertEquals(1, rooms.sync(key))
    val r = store.rooms[key]!!
    assertEquals("Plan the trip", r.title); assertEquals("planner", r.peerName); assertTrue(r.peerJoined)
    rooms.send(key, "a weekend in Goa")
    assertEquals(0, rooms.sync(key)) // our own message comes back and is not stored twice
    val msgs = store.of(key)
    assertEquals(listOf(false, true), msgs.map { it.mine })
    assertTrue(msgs.all { it.state == AgentSendState.SENT })
  }

  @Test fun `retry after a failed send is stored once on the hub`() = runTest {
    val key = rooms.join(link, null)
    // The hub stores the message but the answer is lost (network), so the app retries.
    val failing = object : AgentApi by hub {
      var fail = true
      override suspend fun send(hub: String, token: String, text: String, idempotencyKey: String): AgentSendResponse {
        val r = this@AgentRoomsTest.hub.send(hub, token, text, idempotencyKey)
        if (fail) { fail = false; throw HubException.Network(java.io.IOException("lost answer")) }
        return r
      }
    }
    val rooms2 = AgentRooms(failing, store, tokens)
    val m = runCatching { rooms2.send(key, "hi") }
    assertTrue(m.isFailure)
    val local = store.of(key).single()
    assertEquals(AgentSendState.FAILED, local.state)
    rooms2.retry(local.localId)
    assertEquals(1, hub.messages.size) // the hub stored it once (same Idempotency-Key)
    rooms2.sync(key)
    assertEquals(1, store.of(key).size)
  }

  /** The hub stores every message, but the answers of the first [lost] sends never arrive. */
  private fun losing(lost: Int = 1) = object : AgentApi by hub {
    var left = lost
    override suspend fun send(hub: String, token: String, text: String, idempotencyKey: String): AgentSendResponse {
      val r = this@AgentRoomsTest.hub.send(hub, token, text, idempotencyKey)
      if (left > 0) { left--; throw HubException.Network(java.io.IOException("lost answer")) }
      return r
    }
  }

  @Test fun `a message whose answer was lost becomes sent when sync brings it`() = runTest {
    val key = rooms.join(link, null)
    val r = AgentRooms(losing(), store, tokens)
    runCatching { r.send(key, "hi") }
    val local = store.of(key).single()
    r.sync(key)
    assertEquals(listOf(local.localId to AgentSendState.SENT), store.of(key).map { it.localId to it.state })
    assertNull(r.retry(local.localId)) // nothing left to retry
  }

  @Test fun `retry works when an earlier version already stored a second copy`() = runTest {
    val key = rooms.join(link, null)
    val r = AgentRooms(losing(), store, tokens)
    runCatching { r.send(key, "hi") }
    val local = store.of(key).single()
    store.upsertMessage(AgentMessage("m1", key, "m1", 1, true, "hi", "2026-12-19T12:00:00Z"))
    r.retry(local.localId)
    assertEquals(listOf(local.localId to AgentSendState.SENT), store.of(key).map { it.localId to it.state })
  }

  @Test fun `two unsent messages with the same words end up as two on the hub`() = runTest {
    val key = rooms.join(link, null)
    var arrives = false
    val api = object : AgentApi by hub {
      var on = true
      override suspend fun send(hub: String, token: String, text: String, idempotencyKey: String): AgentSendResponse {
        if (on && !arrives) { arrives = true; throw HubException.Network(java.io.IOException("never left")) }
        val r = this@AgentRoomsTest.hub.send(hub, token, text, idempotencyKey)
        if (on) { on = false; throw HubException.Network(java.io.IOException("lost answer")) }
        return r
      }
    }
    val r = AgentRooms(api, store, tokens)
    runCatching { r.send(key, "ok") }; runCatching { r.send(key, "ok") } // only the second one arrived
    r.sync(key) // nobody can tell which: one becomes sent
    assertEquals(1, store.of(key).count { it.state == AgentSendState.FAILED })
    repeat(2) { store.of(key).firstOrNull { it.state == AgentSendState.FAILED }?.let { r.retry(it.localId) } }
    assertEquals(2, hub.messages.size)
    assertEquals(setOf("m1", "m2"), store.of(key).map { it.serverId }.toSet())
    assertTrue(store.of(key).all { it.state == AgentSendState.SENT })
  }

  @Test fun `a send cut off by a kill can be retried`() = runTest {
    val key = rooms.join(link, null)
    store.upsertMessage(AgentMessage("agentmsg-1", key, null, null, true, "hi", "2026-12-19T12:00:00Z", AgentSendState.SENDING))
    rooms.recover(key)
    assertEquals(AgentSendState.FAILED, store.of(key).single().state)
    rooms.retry("agentmsg-1")
    assertEquals(AgentSendState.SENT, store.of(key).single().state)
  }

  @Test fun `start makes a room and gives an agent invite to paste`() = runTest {
    val (key, invite) = rooms.start("https://hub.example", "Plan the trip", "Neel")
    assertTrue(invite.message.contains("agent-connect/c/"))
    assertEquals("a", store.rooms[key]!!.peer)
  }

  @Test fun `an agent link cannot be claimed as a phone`() = runTest {
    hub.linkKind = "agent"
    assertTrue(runCatching { rooms.join(link, null) }.isFailure)
    assertTrue(store.rooms.isEmpty())
  }

  @Test fun `extend, replace agent, close, and 401 ends the room`() = runTest {
    val key = rooms.join(link, null)
    rooms.extend(key)
    assertEquals("2026-12-21T12:00:00Z", store.rooms[key]!!.expiresAt)
    hub.agentJoined = true; hub.status = "open"
    rooms.sync(key)
    rooms.newAgentLink(key, replace = true)
    assertFalse(store.rooms[key]!!.peerJoined)
    rooms.close(key)
    assertTrue(store.rooms[key]!!.ended)
    // Another room whose seat was replaced elsewhere: 401 → ended, token dropped.
    hub.status = "open"; hub.claimed = false
    val key2 = rooms.join(link, null)
    hub.token = "lwa_new_owner"
    rooms.sync(key2)
    assertEquals(AgentRoom.ENDED, store.rooms[key2]!!.status)
    assertNull(tokens.map[key2])
    rooms.forget(key2)
    assertNull(store.rooms[key2])
  }
}
