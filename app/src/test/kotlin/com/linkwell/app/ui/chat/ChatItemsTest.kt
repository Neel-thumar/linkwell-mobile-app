package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatItemsTest {
  private fun msg(id: String, sender: String, at: String) =
    ChatMessage(id, id, "c", null, sender, sender, false, "x", createdAt = at)

  @Test fun `day headers and runs`() {
    val items = buildChatItems(
      listOf(
        msg("1", "a", "2026-12-17T10:00:00Z"),
        msg("2", "a", "2026-12-17T10:03:00Z"), // same run (3 min)
        msg("3", "a", "2026-12-17T10:20:00Z"), // new run (gap > 5 min)
        msg("4", "b", "2026-12-17T10:21:00Z"), // other sender
        msg("5", "b", "2026-12-18T09:00:00Z"), // next day
      ),
      zone = ZoneOffset.UTC, today = LocalDate.of(2026, 12, 18),
    )
    assertEquals(listOf("Yesterday", "1", "2", "3", "4", "Today", "5"), items.map { (it as? ChatItem.Day)?.label ?: (it as ChatItem.Msg).m.localId })
    val runs = items.filterIsInstance<ChatItem.Msg>().map { "${it.first}/${it.last}" }
    assertEquals(listOf("true/false", "false/true", "true/true", "true/true", "true/true"), runs)
  }

  private val utc = ZoneOffset.UTC
  private val today = LocalDate.of(2026, 12, 18)

  @Test fun `a day that comes twice gets two keys, and older messages do not rename it`() {
    val late = listOf(msg("1", "a", "2026-12-18T00:01:00Z"), msg("2", "b", "2026-12-17T23:59:00Z"), msg("3", "a", "2026-12-18T00:02:00Z"))
    val keys = buildChatItems(late, utc, today).map { it.key }
    assertEquals(keys.size, keys.toSet().size)
    val more = buildChatItems(listOf(msg("0", "b", "2026-12-17T10:00:00Z")) + late, utc, today).map { it.key }
    assertEquals(more.size, more.toSet().size)
    assertEquals(keys, more.takeLast(keys.size))
  }

  @Test fun `the new messages line stands above the first unread one and breaks its run`() {
    val items = buildChatItems(listOf(msg("1", "a", "2026-12-18T10:00:00Z"), msg("2", "a", "2026-12-18T10:01:00Z")), utc, today, unreadFrom = "2", unreadCount = 1)
    assertEquals(listOf("day-2026-12-18", "1", "unread", "2"), items.map { it.key })
    assertEquals(listOf(true, true), items.filterIsInstance<ChatItem.Msg>().map { it.first })
    assertEquals(true, items.filterIsInstance<ChatItem.Msg>()[0].last)
  }

  @Test fun `the line moves to the next shown message when the first unread one is folded away`() {
    val all = listOf(msg("1", "a", "x"), msg("2", "a", "x"), msg("3", "a", "x"))
    assertEquals("2", unreadAnchor(all, all, "2"))
    assertEquals("3", unreadAnchor(all, listOf(all[0], all[2]), "2"))
    assertNull(unreadAnchor(all, all.take(1), "2"))
    assertNull(unreadAnchor(all, all, "gone"))
    assertNull(unreadAnchor(all, all, null))
  }

  @Test fun `quotes name the sender and never show what was deleted`() {
    val q = msg("1", "a", "x")
    val m = msg("2", "b", "x").copy(replyTo = "1")
    assertEquals(Quote("1", "a", "x", "a"), quoteOf(m, mapOf("1" to q), emptyMap()))
    assertEquals("You", quoteOf(m, mapOf("1" to q.copy(mine = true)), emptyMap())!!.name)
    assertEquals("This message was deleted", quoteOf(m, mapOf("1" to q.copy(deleted = true)), emptyMap())!!.text)
    assertNull(quoteOf(m, mapOf("1" to q.copy(hidden = true)), emptyMap())!!.localId)
    assertNull(quoteOf(q, emptyMap(), emptyMap()))
  }

  @Test fun `of several unsent messages only the last one explains itself`() {
    fun waiting(id: String) = msg(id, "a", "2026-12-18T10:00:00Z").copy(queued = true)
    val items = buildChatItems(listOf(msg("1", "a", "2026-12-18T10:00:00Z"), waiting("2"), waiting("3")), utc, today).filterIsInstance<ChatItem.Msg>()
    assertEquals(listOf(false, true, false), items.map { it.waitsHere })
  }

  @Test fun `known photos survive the file`() {
    val faces = mapOf("c1" to com.linkwell.app.ui.common.KnownFace("d1", "v1"), "c2" to com.linkwell.app.ui.common.KnownFace("d2", "v2"))
    assertEquals(faces, com.linkwell.app.ui.common.readFaces(com.linkwell.app.ui.common.writeFaces(faces)))
    assertEquals(emptyMap<String, Any>(), com.linkwell.app.ui.common.readFaces("broken\n"))
  }
}
