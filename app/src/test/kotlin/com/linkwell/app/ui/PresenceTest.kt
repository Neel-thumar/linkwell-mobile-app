package com.linkwell.app.ui

import com.linkwell.app.ui.common.lastSeenText
import com.linkwell.app.ui.common.presenceText
import com.linkwell.app.ui.common.typingText
import com.linkwell.core.chat.Peer
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresenceTest {
  private val now = Instant.parse("2026-12-19T15:00:00Z")
  private fun peer(online: Boolean, seen: String? = null) = Peer("d", "n", setOf("c"), online, seen, null)

  @Test fun `last seen wording by day`() {
    assertEquals("Last seen today at 14:05", lastSeenText("2026-12-19T14:05:00Z", now, ZoneOffset.UTC))
    assertEquals("Last seen yesterday at 09:30", lastSeenText("2026-12-18T09:30:00Z", now, ZoneOffset.UTC))
    assertEquals("Last seen 12 Dec", lastSeenText("2026-12-12T09:30:00Z", now, ZoneOffset.UTC))
    assertEquals("Last seen 3 Mar 2025", lastSeenText("2025-03-03T09:30:00Z", now, ZoneOffset.UTC))
    assertNull(lastSeenText(null, now, ZoneOffset.UTC))
  }

  @Test fun `presence line for direct and group chats`() {
    assertEquals("Online", presenceText(listOf(peer(true)), group = false, now, ZoneOffset.UTC))
    assertEquals("Last seen today at 14:05", presenceText(listOf(peer(false, "2026-12-19T14:05:00Z")), false, now, ZoneOffset.UTC))
    fun short(at: String) = presenceText(listOf(peer(false, at)), false, now, ZoneOffset.UTC, short = true)
    assertEquals(listOf("Seen 14:05", "Seen yesterday", "Seen 12 Dec"), listOf("2026-12-19T14:05:00Z", "2026-12-18T09:30:00Z", "2026-12-12T09:30:00Z").map(::short))
    assertEquals("2 online", presenceText(listOf(peer(true), peer(true), peer(false)), group = true, now, ZoneOffset.UTC))
    assertNull(presenceText(listOf(peer(false)), group = true, now, ZoneOffset.UTC))
    assertNull(presenceText(emptyList(), group = false, now, ZoneOffset.UTC))
  }

  @Test fun `who is writing`() {
    fun p(id: String, name: String) = Peer(id, name, setOf("c"), true, null, null)
    val all = listOf(p("1", "Priya"), p("2", "Sam"), p("3", "Priya"), p("4", "Neel"), p("5", "Ana"))
    fun line(vararg ids: String, group: Boolean = true) = typingText(ids.toSet(), all, group, me = "Neel")
    assertNull(line()); assertNull(line("4")); assertNull(line("4", group = false)) // my own other phone
    assertEquals("Typing…", line("1", group = false)); assertEquals("Typing…", line("unknown", group = false))
    assertEquals("Priya is typing…", line("1", "3")); assertEquals("Someone is typing…", line("unknown"))
    assertEquals("Priya and Sam are typing…", line("1", "2")); assertEquals("3 people are typing…", line("1", "2", "5"))
  }
}
