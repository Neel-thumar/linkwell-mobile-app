package com.linkwell.app.ui.settings

import com.linkwell.app.data.LocalCounts
import com.linkwell.app.update.UpdateState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant

class SignOutTest {
  @Test fun `the loss names amounts, unsent messages and AI chats`() {
    assertEquals("412 messages in 6 chats will be deleted from this phone.", lossText(Loss(LocalCounts(412, 6, 0), 0)))
    val all = lossText(Loss(LocalCounts(5, 1, 1), 1))
    assertEquals("5 messages in 1 chat will be deleted from this phone. 1 of them was never sent. Nobody else has it. Your 1 AI chat will be deleted too. A saved copy doesn't include it.", all)
    assertEquals("There are no messages on this phone.", lossText(Loss(LocalCounts(0, 2, 0), 0)))
  }

  private suspend fun ok(out: OutputStream, onChat: (Int, Int) -> Unit) { onChat(0, 1); out.write(1); onChat(1, 1) }

  private fun fails(open: () -> OutputStream?, write: suspend (OutputStream, (Int, Int) -> Unit) -> Unit) = runBlocking {
    try { writeCopy(open, write) { _, _ -> } } catch (e: IOException) { return@runBlocking }
    fail("A copy that was not finished must not look finished")
  }

  @Test fun `a copy counts only when it was opened, written and closed`() {
    val seen = ArrayList<Pair<Int, Int>>()
    val out = ByteArrayOutputStream()
    runBlocking { writeCopy({ out }, ::ok) { d, t -> seen += d to t } }
    assertEquals(1, out.size())
    assertEquals(listOf(0 to 1, 1 to 1), seen)
    fails({ null }, ::ok)
    fails({ ByteArrayOutputStream() }) { _, _ -> throw IOException("No space left") }
    fails({ object : ByteArrayOutputStream() { override fun close() = throw IOException("No space left") } }, ::ok)
  }

  @Test fun `the page says when a copy is old`() {
    val then = LocalCounts(10, 2, 0)
    val saved = SaveState.Saved(then, Instant.parse("2026-12-23T10:00:00Z"))
    assertFalse("Save again" in saveStateText(saved, then))
    assertTrue("Save again" in saveStateText(saved, then.copy(messages = 11)))
    assertTrue("not saved" in saveStateText(SaveState.Failed, then))
    assertEquals("Saving chat 2 of 2…", saveStateText(SaveState.Saving(2, 2), then))
  }

  @Test fun `update problems never show an exception's text`() {
    assertEquals("The download was damaged. Try again.", updateProblem("The download was damaged. Try again."))
    assertTrue("signed by LinkWell" in updateProblem("The download is not signed by LinkWell. It was not installed."))
    assertFalse("resolve" in updateProblem("Unable to resolve host \"github.com\""))
    assertEquals(null, newVersion(UpdateState.UpToDate("1.0")))
  }

  @Test fun `countdown stops at zero`() {
    assertEquals("9:41", countdown(581_999))
    assertEquals("0:05", countdown(5_000))
    assertEquals("0:00", countdown(-3))
  }
}
