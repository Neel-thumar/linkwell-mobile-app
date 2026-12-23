package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.control.Arg
import com.linkwell.core.control.Cap
import com.linkwell.core.control.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ControlBarTest {
  private val wipe = Cap("wipe", "Empty", listOf(Arg("folder", "text", true, "Folder", emptyList()), Arg("force", "bool", false, "Force", emptyList())), danger = true, heavy = false, needsAuth = false, group = null)
  private val status = Cap("status", "Status", emptyList(), danger = false, heavy = false, needsAuth = false, group = null)
  private val hello = Control.Hello(1, "PC", null, listOf(wipe, status), emptyList())

  @Test fun `suggestions follow the command word only`() {
    assertEquals(listOf(wipe, status), suggestions(hello, "/"))
    assertEquals(listOf(status), suggestions(hello, "/ST"))
    assertEquals(emptyList<Cap>(), suggestions(hello, "/status now"))
    assertEquals(emptyList<Cap>(), suggestions(hello, "status"))
  }

  @Test fun `slash lines become commands, other text does not`() {
    assertEquals(status, parseSlash(hello, "/Status")?.first)
    assertEquals(wipe, parseSlash(hello, "/wipe /tmp")?.first)
    assertNull(parseSlash(hello, "/nothing"))
    assertNull(parseSlash(hello, "wipe /tmp"))
  }

  @Test fun `usage says when the lock is asked`() {
    assertEquals("/wipe <folder> [force] · asks for your lock", usage(wipe))
    assertEquals("/status", usage(status))
  }

  private fun sent(raw: String, mine: Boolean) = ChatMessage(raw, null, "c", 1, "d", "me", mine, null, Content.CONTROL, createdAt = "", raw = raw)

  @Test fun `only my own taps and forms answer a card`() {
    val tap = """{"k":"tap","d":{"id":"t1","ref":"m1","value":"yes"}}"""
    val form = """{"k":"form","d":{"id":"f1","ref":"m2","values":{}}}"""
    assertEquals(setOf("m1", "m2"), answeredCards(listOf(sent(tap, true), sent(form, true))))
    assertEquals(emptySet<String>(), answeredCards(listOf(sent(tap, false))))
  }

  @Test fun `job updates share one card with the newest state`() {
    fun job(state: String) = sent("""{"k":"job","d":{"job":"7","state":"$state","label":"Backup"}}""", false)
    val shown = collapseJobCards(listOf(job("running"), job("done")))
    assertEquals(1, shown.size)
    assertEquals("Backup: done", shown.single().body)
  }

  @Test fun `any white space ends the command word`() {
    assertEquals(wipe, parseSlash(hello, "/wipe\n/tmp")?.first); assertEquals(wipe, parseSlash(hello, "/wipe\t/tmp")?.first)
    assertEquals(emptyList<Cap>(), suggestions(hello, "/status\n"))
  }

  @Test fun `only commands the computer marks are dangerous`() {
    fun cmd(id: String, name: String) = """{"k":"cmd","d":{"id":"$id","cmd":"$name","ts":1,"v":1}}"""
    val list = listOf(sent(cmd("c1", "wipe"), true), sent(cmd("c2", "status"), true), sent(cmd("c3", "wipe"), false))
    assertEquals(setOf("c1"), dangerousCommands(list, hello)); assertEquals(emptySet<String>(), dangerousCommands(list, null))
  }
}
