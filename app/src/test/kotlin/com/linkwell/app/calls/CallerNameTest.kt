package com.linkwell.app.calls

import com.linkwell.core.chat.Chat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An incoming call shows the same name as the chat it belongs to. */
class CallerNameTest {
  private fun chat(title: String, direct: Boolean = true) = Chat("c", "json", "Direct · alice", true, direct = direct, title = title)

  @Test fun `my own name for the chat, else its title`() {
    assertEquals("Mum", callerName(chat("bob"), "Mum", me = "alice"))
    assertEquals("bob", callerName(chat("bob"), null, me = "alice"))
    assertEquals("bob", callerName(chat("bob"), "  ", me = "alice"))
  }

  @Test fun `an unknown chat, or one that does not know its friend yet, has no name to give`() {
    assertNull(callerName(null, null, me = "alice"))
    assertNull(callerName(chat("alice"), null, me = "alice"))
    assertEquals("Mum", callerName(chat("alice"), "Mum", me = "alice"))
  }
}
