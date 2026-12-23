package com.linkwell.app.ui.chat

import com.linkwell.app.data.db.ChatPage
import com.linkwell.app.data.db.ReactionEntity
import com.linkwell.app.data.db.UnreadStart
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.app.ui.components.ReactionCount
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Peer
import com.linkwell.core.chat.SendState
import com.linkwell.core.account.DifferentAccountException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTest {
  private fun msg(id: String, mine: Boolean = false, state: SendState = SendState.SENT) =
    ChatMessage(id, id, "c", 1, if (mine) "me" else "p", "Priya", mine, "text $id", createdAt = "2026-12-18T10:00:00Z", state = state)
  private val chat = Chat("c", "json", "dm-x", encrypted = true, direct = true, title = "Priya")
  private fun peer(online: Boolean) = Peer("d", "Priya", setOf("c"), online, null, null)

  // ---- drafts ----

  @Test fun `text from elsewhere never replaces what was typed`() {
    assertEquals("shared", mergeDrafts("", "shared"))
    assertEquals("typed", mergeDrafts("typed", ""))
    assertEquals("typed\nshared", mergeDrafts("typed", "shared"))
  }

  @Test fun `a draft that grew is not doubled`() {
    assertEquals("hello you", mergeDrafts("hello", "hello you"))
    assertEquals("hello you", mergeDrafts("hello you", "hello"))
    assertEquals("a\nshared", mergeDrafts("a\nshared", "shared"))
  }

  @Test fun `a short word inside the other text is still kept`() = assertEquals("I\nWhat is this", mergeDrafts("I", "What is this"))

  // ---- list ----

  @Test fun `rows are newest first and count what is below`() {
    val rows = rowsOf(ChatPage(listOf(msg("1"), msg("2", mine = true), msg("3"), msg("4"))), UnreadStart("3", 2), LocalDate.of(2026, 12, 18))
    assertEquals(listOf("4", "3", "unread", "2", "1", "day-2026-12-18"), rows.items.map { it.key })
    assertEquals(2, rows.index["unread"])
    assertEquals(listOf(0, 1, 2, 2, 2, 3, 3), (0..6).map { rows.theirsNewerThan(it) })
    assertEquals(3, rows.theirsNewerThan(99))
  }

  @Test fun `my reaction shows before the hub confirms it, and goes when taken back`() {
    val all = listOf(ReactionEntity("m", "p", "c", "Priya", "👍"), ReactionEntity("m", "me", "c", "Neel", "👍"))
    assertEquals(listOf(ReactionCount("👍", 2, true)), reactionsOf(all, "me", emptyMap())["m"]!!.list)
    assertEquals(listOf(ReactionCount("👍", 1, false)), reactionsOf(all, "me", mapOf("m" to ""))["m"]!!.list)
    assertEquals(listOf(ReactionCount("👍", 1, false), ReactionCount("😂", 1, true)), reactionsOf(all, "me", mapOf("m" to "😂"))["m"]!!.list)
    assertEquals(listOf(ReactionCount("🙏", 1, true)), reactionsOf(emptyList(), "me", mapOf("n" to "🙏"))["n"]!!.list)
    assertTrue(reactionsOf(emptyList(), "me", mapOf("n" to "")).isEmpty())
  }

  @Test fun `states and the line under a bubble`() {
    val waiting = msg("1", true, SendState.SENDING).copy(queued = true)
    assertEquals(MessageStatus.WaitingToSend, statusOf(waiting, false))
    assertEquals(NOT_SENT_YET to false, noteOf(waiting, null, null))
    val failed = msg("1", true, SendState.FAILED)
    assertEquals(MessageStatus.Failed, statusOf(failed, false))
    assertEquals("Not sent. Tap to try again" to true, noteOf(failed, null, null))
    assertEquals(MessageStatus.Read, statusOf(msg("1", true), true))
    assertNull(statusOf(msg("1"), true))
    assertNull(noteOf(msg("1", true), null, null))
  }

  // ---- actions ----

  @Test fun `only my own message can be edited or deleted for everyone`() {
    val mine = messageCan(msg("1", true), null, canWrite = true, protocol = true, starred = false)
    assertTrue(mine.deleteForEveryone && MessageAction.Edit in mine.actions)
    val theirs = messageCan(msg("1"), null, canWrite = true, protocol = true, starred = true)
    assertFalse(theirs.deleteForEveryone || MessageAction.Edit in theirs.actions)
    assertTrue(MessageAction.Unstar in theirs.actions && MessageAction.Delete in theirs.actions)
  }

  @Test fun `without writing there is no reply, reaction or edit`() {
    val can = messageCan(msg("1", true), null, canWrite = false, protocol = true, starred = false)
    assertFalse(can.react || can.deleteForEveryone)
    assertEquals(listOf(MessageAction.Star, MessageAction.Copy, MessageAction.Forward, MessageAction.Delete), can.actions)
  }

  @Test fun `files can be saved once they are here`() {
    val m = msg("1").copy(content = Content.MEDIA, body = null)
    val a = Attachment("1", "c", "b", "", "", "image/jpeg", 1, "a.jpg", state = AttState.READY, path = "/x")
    assertTrue(MessageAction.SaveFile in messageCan(m, a, true, true, false).actions)
    assertFalse(MessageAction.SaveFile in messageCan(m, a.copy(state = AttState.REMOTE, path = null), true, true, false).actions)
    assertFalse(MessageAction.Copy in messageCan(m, a, true, true, false).actions)
  }

  // ---- top bar and panel ----

  @Test fun `top bar says the most important thing`() {
    fun line(c: Chat, key: Boolean? = true, waiting: Boolean = false, peers: List<Peer> = emptyList()) = chatHead(c, null, key, waiting, false, peers, null)
    assertNull(line(chat).subtitle)
    assertEquals("Online", line(chat, peers = listOf(peer(true))).subtitle)
    assertEquals("Locked on this phone", line(chat, key = false, peers = listOf(peer(true))).subtitle)
    assertEquals("You're no longer in this chat", line(chat.copy(gone = true), key = false).subtitle)
    assertEquals("Not private · Online", line(chat.copy(encrypted = false), peers = listOf(peer(true))).subtitle)
    assertEquals("New chat" to "Waiting for your friend", line(chat, waiting = true).let { it.title to it.subtitle })
    val group = chatHead(chat.copy(direct = false, title = "Goa trip"), "Beach", true, false, false, listOf(peer(true)), listOf("Priya", "You"))
    assertEquals(ChatHead("Beach", "1 online · Priya, You", kind = AvatarKind.Group), group)
    assertEquals("Online", chatHead(chat.copy(direct = false), null, true, false, true, listOf(peer(true)), listOf("You")).subtitle)
    assertEquals("2 online", chatHead(chat.copy(direct = false), null, true, false, true, listOf(peer(true), peer(true)), null).subtitle)
    val cut = noLink(com.linkwell.app.sync.Connection.NO_INTERNET)
    assertEquals("No internet" to false, chatHead(chat, null, true, false, false, listOf(peer(true)), null, cut).let { it.subtitle to it.online })
    assertEquals("Locked on this phone", chatHead(chat, null, false, false, false, emptyList(), null, cut).subtitle)
    fun writing(c: Chat, key: Boolean = true, link: String? = null) = chatHead(c, null, key, false, false, listOf(peer(true)), listOf("Priya", "You"), link, "Typing…").subtitle
    assertEquals("Typing…", writing(chat)); assertEquals("Typing…", writing(chat.copy(direct = false))); assertEquals("Not private · Typing…", writing(chat.copy(encrypted = false)))
    assertEquals("Locked on this phone", writing(chat, key = false)); assertEquals("No internet", writing(chat, link = cut))
    assertNull(noLink(com.linkwell.app.sync.Connection.CONNECTED)); assertNull(noLink(com.linkwell.app.sync.Connection.QUIET))
  }

  @Test fun `why there is no composer`() {
    assertNull(noWriting(chat, true))
    assertNull(noWriting(chat, null))
    assertEquals(NoWriting.Locked, noWriting(chat, false))
    assertEquals(NoWriting.Gone, noWriting(chat.copy(gone = true), false))
    assertEquals(NoWriting.ReadOnly, noWriting(chat.copy(readOnly = true), true))
    assertNull(noWriting(chat.copy(encrypted = false), false))
  }

  @Test fun `unlocking failures say what to do`() {
    assertEquals("That phone uses another account.", unlockError(DifferentAccountException()))
    assertFalse(unlockError(IllegalStateException("secret detail")).contains("secret"))
  }

  @Test fun `ticks can be read as a word`() {
    assertEquals("Sent", stateWords(msg("1", true), false)); assertEquals("Read", stateWords(msg("1", true), true))
    assertEquals(NOT_SENT_YET, stateWords(msg("1", true, SendState.SENDING).copy(queued = true), false))
    assertNull(stateWords(msg("1"), true))
  }

  @Test fun `a tap on the mic is not a hold`() { assertFalse(wasHeld(150)); assertTrue(wasHeld(400)) }

  @Test fun `a draft that was sent before the app ended does not come back`() {
    val sent = listOf(msg("1", true, SendState.SENT).copy(body = "see you"), msg("2", false, SendState.SENT).copy(body = "ok"))
    assertEquals(true, wasSent("see you ", sent))
    assertEquals(false, wasSent("ok", sent)) // theirs
    assertEquals(false, wasSent("see you soon", sent))
    assertEquals(false, wasSent("see you", emptyList()))
  }

  /** A list at [at]; each entry of [arriving] is how many rows come in below during one move. */
  private class FakeList(var at: Int, val arriving: ArrayDeque<Int>) {
    val jumps = mutableListOf<Int>()
    var glides = 0
    private fun moved(to: Int) { at = to + (arriving.removeFirstOrNull() ?: 0) }
    fun go(reduced: Boolean) = kotlinx.coroutines.runBlocking {
      goToNewest({ at }, { at == 0 }, reduced, { jumps += it; moved(it) }, { glides++; moved(0) }, {})
    }
  }

  @Test fun `to the newest message from far away, also while messages come in`() {
    val far = FakeList(353, ArrayDeque()).apply { go(false) }
    assertEquals(0, far.at)
    assertEquals(listOf(GLIDE_ROWS), far.jumps)
    val busy = FakeList(353, ArrayDeque(listOf(0, 47, 3, 1))).apply { go(false) }
    assertEquals(0, busy.at)
    assertEquals(1, busy.glides)
    val near = FakeList(5, ArrayDeque()).apply { go(false) }
    assertEquals(emptyList<Int>(), near.jumps)
    val still = FakeList(353, ArrayDeque(listOf(2))).apply { go(true) }
    assertEquals(0, still.at)
    assertEquals(0, still.glides)
  }
}
