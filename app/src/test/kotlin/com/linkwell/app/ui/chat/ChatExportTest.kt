package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExportTest {
  private fun msg(id: String, body: String?, mine: Boolean = false, content: Content = Content.TEXT, deleted: Boolean = false, edited: Boolean = false) =
    ChatMessage(id, id, "c", 1, "d", "bob", mine, body, content, createdAt = "2026-12-19T14:05:00Z", deleted = deleted, edited = edited)

  @Test fun `export has one line per message with time and sender`() {
    val text = exportText("Trip", listOf(
      msg("1", "hi"), msg("2", "yo", mine = true, edited = true), msg("3", null, deleted = true),
      msg("4", "bob renamed the group to \u201CTrip\u201D", content = Content.SYSTEM),
    ), ZoneOffset.UTC)
    val lines = text.lines()
    assertEquals("LinkWell chat: Trip", lines[0])
    assertTrue("[2026-12-19 14:05] bob: hi" in lines)
    assertTrue("[2026-12-19 14:05] You: yo (edited)" in lines)
    assertTrue("[2026-12-19 14:05] bob: (deleted)" in lines)
    assertTrue(lines.any { it.startsWith("[2026-12-19 14:05] — bob renamed") })
  }

  @Test fun `export file name drops characters file systems refuse`() {
    assertEquals("LinkWell - a_b_c - 2026-12-19.txt", exportFileName("a/b:c", LocalDate.of(2026, 12, 19)))
  }
}
