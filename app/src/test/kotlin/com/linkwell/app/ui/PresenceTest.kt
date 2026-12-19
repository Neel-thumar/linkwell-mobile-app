package com.linkwell.app.ui

import com.linkwell.app.ui.common.lastSeenText
import com.linkwell.app.ui.common.presenceText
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
    assertEquals("last seen today at 14:05", lastSeenText("2026-12-19T14:05:00Z", now, ZoneOffset.UTC))
    assertEquals("last seen yesterday at 09:30", lastSeenText("2026-12-18T09:30:00Z", now, ZoneOffset.UTC))
    assertEquals("last seen 12 Dec", lastSeenText("2026-12-12T09:30:00Z", now, ZoneOffset.UTC))
    assertEquals("last seen 3 Mar 2025", lastSeenText("2025-03-03T09:30:00Z", now, ZoneOffset.UTC))
    assertNull(lastSeenText(null, now, ZoneOffset.UTC))
  }

  @Test fun `presence line for direct and group chats`() {
    assertEquals("online", presenceText(listOf(peer(true)), group = false, now, ZoneOffset.UTC))
    assertEquals("last seen today at 14:05", presenceText(listOf(peer(false, "2026-12-19T14:05:00Z")), false, now, ZoneOffset.UTC))
    assertEquals("2 online", presenceText(listOf(peer(true), peer(true), peer(false)), group = true, now, ZoneOffset.UTC))
    assertNull(presenceText(listOf(peer(false)), group = true, now, ZoneOffset.UTC))
    assertNull(presenceText(emptyList(), group = false, now, ZoneOffset.UTC))
  }
}
