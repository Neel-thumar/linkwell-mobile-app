package com.linkwell.app.ui.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnippetTest {
  @Test fun `short or early matches show the whole text`() {
    assertEquals("hello world", snippet("hello world", "world"))
  }

  @Test fun `late matches are cut so the match stays visible`() {
    val body = "x".repeat(100) + " the needle here"
    val s = snippet(body, "NEEDLE")
    assertTrue(s.startsWith("…"))
    assertTrue(s.contains("needle"))
    assertTrue(s.length < body.length)
  }
}
