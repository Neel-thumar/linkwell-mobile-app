package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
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
}
