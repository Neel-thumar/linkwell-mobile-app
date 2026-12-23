package com.linkwell.app.ui.agent

import com.linkwell.app.data.db.AgentRoomRow
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWordsTest {
  private val now = LocalDate.of(2026, 3, 10).atTime(14, 5).atZone(ZoneId.systemDefault()).toInstant()
  private fun inMinutes(m: Long) = now.plusSeconds(m * 60).toString()

  @Test fun ends() {
    assertEquals("Ends tomorrow at 14:05", endsWords(inMinutes(24 * 60), now))
    assertEquals("Ends today at 16:05", endsWords(inMinutes(120), now))
    assertEquals("Ends in 42 minutes", endsWords(inMinutes(42), now))
    assertEquals("Ends in 1 minute", endsWords(inMinutes(1), now))
    assertEquals("Ends in less than a minute", endsWords(inMinutes(-5), now))
  }

  private fun row(joined: Boolean, status: String, last: String?) = AgentRoomRow("k", null, null, joined, status, inMinutes(120), inMinutes(0), last, true, null, 0)

  @Test fun rows() {
    assertEquals("Waiting for your AI agent · Ends today at 16:05", rowWords(row(false, "waiting", null), now))
    assertEquals("Ends today at 16:05\nYou: hello there", rowWords(row(true, "open", " hello\nthere"), now))
    assertEquals("Ended", rowWords(row(true, "expired", null), now))
  }

  @Test fun titleNeverSaysRoom() = assertEquals("AI chat", aiChatTitle(" ", null))

  @Test fun pastedLinks() {
    val link = "https://hub.example/agent-connect/phone#lwl_0123456789abcdef"
    for (t in listOf(link, "Open this: $link.")) assertTrue(t, readPastedLink(t).let { it is PastedLink.Open && it.link.hub == "https://hub.example" })
    assertTrue((readPastedLink("https://hub.example/agent-connect/c/lwl_0123456789abcdef") as PastedLink.Wrong).why.contains("your AI agent"))
    assertTrue(readPastedLink("hello") is PastedLink.Wrong)
  }
}
