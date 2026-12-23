package com.linkwell.app.data

import com.linkwell.app.data.db.ChatPage
import com.linkwell.app.data.db.buildPage
import com.linkwell.app.data.db.failedInPlace
import com.linkwell.app.data.db.missingQuotes
import com.linkwell.app.data.db.toEntity
import com.linkwell.app.data.db.toModel
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.CallLine
import com.linkwell.core.chat.CallResult
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPageTest {
  private fun m(id: String, body: String? = id, replyTo: String? = null) =
    ChatMessage("l$id", id, "c", id.toLongOrNull(), "d", "Priya", false, body, replyTo = replyTo, createdAt = "2026-12-23T10:00:00.000Z")
  private fun a(id: String) = Attachment(id, "c", "b", "", "", "image/jpeg", 1, "p.jpg")

  @Test fun `unchanged messages keep their object, changed ones do not`() {
    val one = buildPage(ChatPage(), listOf(m("1"), m("2")), emptyList(), listOf(a("l1")), false)
    val two = buildPage(one, listOf(m("1"), m("2", "edited"), m("3")), emptyList(), listOf(a("l1")), false)
    assertSame(one.messages[0], two.messages[0]); assertNotSame(one.messages[1], two.messages[1])
    assertSame(one.attachments, two.attachments); assertSame(one.replied, two.replied)
  }

  @Test fun `the same content gives the same page`() {
    val one = buildPage(ChatPage(), listOf(m("1"), m("2", replyTo = "1")), emptyList(), listOf(a("l1")), true)
    assertSame(one, buildPage(one, listOf(m("1"), m("2", replyTo = "1")), emptyList(), listOf(a("l1")), true))
  }

  @Test fun `a failed message stays where it was written, a waiting one comes last`() {
    fun at(id: String, min: Int, state: SendState? = null) = m(id).copy(cursor = if (state == null) id.toLong() else null, state = state ?: SendState.SENT, createdAt = "2026-12-23T10:%02d:00.000Z".format(min))
    val rows = listOf(at("1", 1), at("2", 5), at("3", 9), at("7", 0, SendState.FAILED), at("8", 6, SendState.FAILED), at("9", 7, SendState.FAILED), at("10", 8, SendState.SENDING))
    assertEquals(listOf("7", "1", "2", "8", "9", "3", "10"), failedInPlace(rows).map { it.serverId })
    assertEquals(listOf("1", "8"), failedInPlace(listOf(at("1", 1), at("8", 6, SendState.FAILED))).map { it.serverId })
    val sent = rows.take(3)
    assertSame(sent, failedInPlace(sent))
  }

  @Test fun `quotes are found inside and outside the window`() {
    val shown = listOf(m("5"), m("6", replyTo = "5"), m("7", replyTo = "1"))
    assertEquals(listOf("1"), missingQuotes(shown))
    val page = buildPage(ChatPage(), shown, listOf(m("1")), emptyList(), true)
    assertEquals(setOf("1", "5"), page.replied.keys); assertEquals(3, page.messages.size)
  }

  @Test fun `a queued message survives the database, an unknown state counts as sent`() {
    val queued = m("1").copy(state = SendState.SENDING, queued = true)
    assertEquals(queued, queued.toEntity().toModel())
    assertEquals("QUEUED", queued.toEntity().state)
    assertEquals(m("1").copy(state = SendState.FAILED), m("1").copy(state = SendState.FAILED).toEntity().toModel())
    assertEquals(SendState.SENT, m("1").toEntity().copy(state = "LATER").toModel().state)
  }

  @Test fun `a saved chat reads like the export and says what a photo was`() {
    val rows = listOf(
      m("1", "hi"), m("2", "sunset").copy(content = Content.MEDIA, mine = true), m("3", null).copy(content = Content.LOCKED),
      m("4", CallLine(true, false, CallResult.NO_ANSWER).text).copy(content = Content.SYSTEM), m("5", "later").copy(mine = true, queued = true, state = SendState.SENDING),
    )
    val out = StringBuilder().also { writeChat(it, "Priya", rows, mapOf("l2" to a("l2")), ZoneOffset.UTC, Instant.parse("2026-12-23T11:00:00Z")) }
    assertEquals(
      """
      LinkWell chat: Priya
      Saved 2026-12-23 11:00 · 5 messages

      [2026-12-23 10:00] Priya: hi
      [2026-12-23 10:00] You: (Photo: p.jpg) sunset
      [2026-12-23 10:00] Priya: (this phone can't open this message)
      [2026-12-23 10:00] — You called · No answer
      [2026-12-23 10:00] You: later (not sent)

      """.trimIndent(), out.toString(),
    )
  }

  @Test fun `file names in the zip are safe and different`() {
    val used = HashSet<String>()
    assertEquals(listOf("A_B.txt", "a_b (2).txt", "Chat.txt"), listOf("A/B", "a:b", " .. ").map { entryName(it, used) })
    assertTrue(entryName("x".repeat(200), used).length < 80)
  }

  @Test fun `pictures are sampled to at least the wanted size`() {
    assertEquals(listOf(1, 1, 2, 4), listOf(300, 1799, 1800, 4000).map { ImageCache.sampleFor(it, 900) })
  }
}
