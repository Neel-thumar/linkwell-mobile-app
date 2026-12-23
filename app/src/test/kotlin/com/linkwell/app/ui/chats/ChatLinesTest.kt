package com.linkwell.app.ui.chats

import com.linkwell.app.ui.components.ConnectionState
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.data.db.SearchHit
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.app.ui.share.joinDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLinesTest {
  private val empty = ChatRow(
    id = "c", title = "priya", hubTitle = "priya", direct = true, encrypted = true, gone = false, lastBody = null, lastSender = null, lastMine = null, lastDeleted = null,
    lastContent = null, lastMime = null, lastFileName = null, lastAt = null, lastState = null, lastCursor = null, othersReadCursor = 0, unread = 0, pinnedAt = null,
    archived = false, draft = null, customName = null, readOnly = false, type = "json", markedUnread = false,
  )
  private val said = empty.copy(lastBody = "hello", lastSender = "priya", lastMine = false, lastContent = "TEXT", lastState = "SENT", lastCursor = 5, lastAt = "t")
  private fun line(r: ChatRow, locked: Boolean = false, computer: Boolean = false) = chatLine(r, "neel", locked, computer) { it.orEmpty() }

  @Test fun `a waiting chat never shows my own name`() {
    val l = line(empty.copy(title = "neel", hubTitle = "neel"))
    assertTrue(l.waiting)
    assertEquals(WAITING_TITLE, l.title)
    assertEquals(WAITING_TEXT, l.preview)
    assertNull(l.originalName)
    assertEquals("Ravi", line(empty.copy(title = "Ravi", hubTitle = "neel", customName = "Ravi")).title)
  }

  @Test fun `with something written the chat itself opens`() {
    val alone = empty.copy(title = "neel", hubTitle = "neel")
    assertFalse(line(alone.copy(draft = "hi")).waiting)
    assertFalse(line(said.copy(title = "neel", hubTitle = "neel", lastMine = true)).waiting)
    assertEquals(WAITING_TITLE, line(alone.copy(draft = "hi")).title)
  }

  @Test fun `a draft shows without any message`() {
    assertEquals("Happy birthday", line(empty.copy(draft = "Happy\nbirthday")).draft)
    assertNull(line(empty.copy(draft = "x", gone = true)).draft)
    assertNull(line(empty.copy(draft = " ")).draft)
  }

  @Test fun `locked and left chats say so`() {
    val locked = line(said.copy(lastContent = "LOCKED"), locked = true)
    assertEquals(LOCKED_TEXT, locked.preview)
    assertTrue(locked.locked)
    assertEquals("You're no longer in this chat", line(said.copy(gone = true), locked = true).preview)
  }

  @Test fun `groups name the sender, two-person chats and computers do not`() {
    assertEquals("hello", line(said).preview)
    val group = said.copy(direct = false)
    assertEquals("priya: hello", line(group).preview)
    assertEquals("hello", line(group.copy(lastMine = true)).preview)
    assertEquals("hello", line(group, computer = true).preview)
    assertEquals(AvatarKind.Computer, line(group, computer = true).kind)
    assertEquals("priya: 📷 Photo · sea", line(group.copy(lastContent = "MEDIA", lastMime = "image/jpeg", lastBody = "sea")).preview)
    assertEquals("You called", line(group.copy(lastContent = "SYSTEM", lastBody = "You called")).preview)
  }

  @Test fun `status is for my own last message`() {
    val mine = said.copy(lastMine = true)
    assertNull(line(said).status)
    assertEquals(MessageStatus.Sent, line(mine).status)
    assertEquals(MessageStatus.Read, line(mine.copy(othersReadCursor = 5)).status)
    assertEquals(MessageStatus.WaitingToSend, line(mine.copy(lastState = "SENDING", lastQueued = true, lastCursor = null)).status)
    assertEquals(MessageStatus.Failed, line(mine.copy(lastState = "FAILED", lastCursor = null)).status)
    assertNull(line(mine.copy(lastDeleted = true)).status)
    assertNull(line(mine.copy(lastContent = "SYSTEM")).status)
  }

  @Test fun `one line`() {
    assertEquals("a b c", oneLine("  a\n\nb \t c  "))
    assertEquals(200, oneLine("x".repeat(5_000)).length)
  }

  @Test fun `filters work only in a long list`() {
    val nine = (1..9).map { line(empty.copy(id = "$it")) }
    assertEquals(9, nine.filtered(unread = true, groups = false).size)
    val more = nine + line(said.copy(id = "u", unread = 1)) + line(said.copy(id = "g", direct = false)) + line(said.copy(id = "m", direct = false, markedUnread = true))
    assertEquals(listOf("u", "m"), more.filtered(unread = true, groups = false).map { it.id })
    assertEquals(listOf("g", "m"), more.filtered(unread = false, groups = true).map { it.id })
    assertEquals(listOf("m"), more.filtered(unread = true, groups = true).map { it.id })
  }

  @Test fun `names are found by my name for them and by their own`() {
    val lines = listOf(line(empty.copy(title = "Sis", customName = "Sis")), line(empty.copy(id = "w", title = "neel", hubTitle = "neel")))
    assertEquals(1, lines.named("si").size)
    assertEquals(1, lines.named(" PRIYA ").size)
    assertEquals(0, lines.named("neel").size)
    assertEquals(0, lines.named("new chat").size)
  }

  @Test fun `a late match stays in the hit`() {
    val hit = SearchHit("l", "c", "priya", "priya", false, "x ".repeat(400) + "needle here", "t")
    assertTrue(hitLine(hit, null, "needle") { "" }.text.contains("needle"))
    assertEquals("priya: Plan.pdf", hitLine(hit.copy(body = "", mime = "application/pdf", fileName = "Plan.pdf"), null, "plan") { "" }.text)
    assertEquals("You: Photo · Goa", hitLine(hit.copy(body = "Goa", mine = true, mime = "image/png", fileName = "a.png"), null, "goa") { "" }.text)
  }

  @Test fun `shared text goes behind the draft`() {
    assertEquals("new", joinDraft(" ", "new"))
    assertEquals("old\nnew", joinDraft("old", "new"))
  }

  @Test fun `trouble is said before anything about freshness`() {
    assertEquals(ConnectionState.NoInternet, homeLine(ConnectionState.NoInternet, ConnectionState.Checking))
    assertEquals(ConnectionState.Checking, homeLine(ConnectionState.Fine, ConnectionState.Checking))
    assertTrue(wasAwayLong(null, 0)); assertTrue(wasAwayLong(0, 6 * 60_000L)); assertFalse(wasAwayLong(0, 60_000L))
  }

  @Test fun `a chat just made stands where a message of that moment would`() {
    val old = empty.copy(id = "old", lastAt = "2026-12-23T10:00:00.000Z"); val newer = empty.copy(id = "newer", lastAt = "2026-12-23T12:00:00.000Z")
    val made = empty.copy(id = "made", lastAt = null); val silent = empty.copy(id = "silent", lastAt = null)
    val pinned = old.copy(id = "pinned", pinnedAt = 5); val gone = newer.copy(id = "gone", gone = true)
    val rows = listOf(pinned, newer, old, made, silent, gone)
    fun ids(since: Map<String, String>) = com.linkwell.app.data.inOrder(rows, since).map { it.id }
    assertEquals(listOf("pinned", "newer", "made", "old", "silent", "gone"), ids(mapOf("made" to "2026-12-23T11:00:00Z")))
    assertEquals(rows.map { it.id }, ids(emptyMap())); assertEquals(rows.map { it.id }, ids(mapOf("newer" to "2026-12-23T11:00:00Z")))
  }

  @Test fun `a muted chat has its sign, a left one needs none`() {
    assertTrue(chatLine(said, "neel", false, false, muted = true).muted); assertFalse(line(said).muted)
    assertFalse(chatLine(said.copy(gone = true), "neel", false, false, muted = true).muted)
  }
}
