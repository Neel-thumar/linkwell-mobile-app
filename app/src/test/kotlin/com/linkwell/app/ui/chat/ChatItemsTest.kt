package com.linkwell.app.ui.chat

import com.linkwell.app.data.db.ChatPage
import com.linkwell.app.data.db.UnreadStart
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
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

  // ---- locked messages ----

  private fun locked(id: String, sender: String = "a", at: String = "2026-12-18T10:00:00Z", mine: Boolean = false) =
    msg(id, sender, at).copy(content = Content.LOCKED, body = null, mine = mine)
  private fun keys(items: List<ChatItem>) = items.map { it.key }
  private fun page(vararg m: ChatMessage) = ChatPage(m.toList())

  @Test fun `locked messages in a row are one line, whoever sent them`() {
    val items = buildChatItems(listOf(msg("1", "a", "2026-12-18T10:00:00Z"), locked("2"), locked("3", "b"), locked("4", "me", mine = true), msg("5", "a", "2026-12-18T10:01:00Z"), locked("6")), utc, today)
    assertEquals(listOf("day-2026-12-18", "1", "4", "5", "6"), keys(items))
    val lines = items.filterIsInstance<ChatItem.Locked>()
    assertEquals(listOf("3 locked messages", "1 locked message"), lines.map { it.words })
    assertEquals(listOf("2", "3", "4"), lines[0].ids)
    assertEquals(2, lines[0].theirs)
    // The bubbles around a line do not hang together over it.
    assertEquals(listOf("true/true", "true/true"), items.filterIsInstance<ChatItem.Msg>().map { "${it.first}/${it.last}" })
  }

  @Test fun `a new day and the new messages line split locked messages, a deleted one is no locked one`() {
    val days = buildChatItems(listOf(locked("1", at = "2026-12-17T10:00:00Z"), locked("2"), locked("3")), utc, today)
    assertEquals(listOf("day-2026-12-17", "1", "day-2026-12-18", "3"), keys(days))
    val unread = buildChatItems(listOf(locked("1"), locked("2"), locked("3"), locked("4")), utc, today, unreadFrom = "3", unreadCount = 2)
    assertEquals(listOf("day-2026-12-18", "2", "unread", "4"), keys(unread))
    val deleted = buildChatItems(listOf(locked("1"), locked("2").copy(deleted = true), locked("3")), utc, today)
    assertEquals(listOf("day-2026-12-18", "1", "2", "3"), keys(deleted))
    assertEquals(1, deleted.filterIsInstance<ChatItem.Msg>().size)
  }

  @Test fun `older pages lengthen a locked line and keep its key, unlocking leaves a message with that key`() {
    val now = listOf(locked("3"), locked("4"), msg("5", "a", "2026-12-18T10:01:00Z"))
    val more = listOf(locked("1"), locked("2")) + now
    val before = buildChatItems(now, utc, today)
    val after = buildChatItems(more, utc, today)
    assertEquals(keys(before), keys(after))
    assertEquals(4, (after[1] as ChatItem.Locked).ids.size)
    val opened = buildChatItems(more.map { it.copy(content = Content.TEXT, body = "x") }, utc, today)
    assertEquals(listOf("day-2026-12-18", "1", "2", "3", "4", "5"), keys(opened))
    val partly = buildChatItems(listOf(locked("1"), msg("2", "a", "2026-12-18T10:00:00Z"), locked("3"), locked("4")), utc, today)
    assertEquals(listOf("day-2026-12-18", "1", "2", "4"), keys(partly))
  }

  @Test fun `every message in a locked line has a place, and the line counts for all of its messages`() {
    val rows = rowsOf(page(msg("1", "a", "2026-12-18T10:00:00Z"), locked("2"), locked("3"), locked("4", "me", mine = true), msg("5", "a", "2026-12-18T10:01:00Z")), UnreadStart("3", 2), today)
    // Newest first: 5, the line of 3 and 4, the new messages line, the line of 2, 1, the day.
    assertEquals(listOf("5", "4", "unread", "2", "1", "day-2026-12-18"), keys(rows.items))
    assertEquals(listOf(4, 3, 1, 1, 0), listOf("1", "2", "3", "4", "5").map { rows.index[it] })
    assertEquals(listOf(0, 1, 2, 2, 3, 4), (0..5).map { rows.theirsNewerThan(it) })
    // The place read last is found again when a newer locked message renames the line.
    val later = rowsOf(page(locked("1"), locked("2"), locked("3")), null, today)
    assertEquals(0, later.index["2"])
  }

  @Test fun `pages that bring no rows stop the loading after a while`() {
    assertEquals(MAX_FRUITLESS, generateSequence(0) { fruitlessLoads(it, 0) }.elementAt(MAX_FRUITLESS))
    assertEquals(0, fruitlessLoads(4, 60))
  }
}
