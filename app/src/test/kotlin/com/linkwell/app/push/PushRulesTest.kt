package com.linkwell.app.push

import com.linkwell.core.hub.MuteDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushRulesTest {
  private fun push(vararg fields: Pair<String, String>) = pushEventOf(mapOf(*fields))

  // ---- reading a push ----

  @Test fun `each kind the hub sends is understood`() {
    assertEquals(PushEvent.Message("c1", 42), push("type" to "message", "channelId" to "c1", "messageId" to "m", "cursor" to "42"))
    assertEquals(
      PushEvent.Call("k1", "c1", "d2", video = true, expiresAt = 1_798_000_000_000),
      push("type" to "call", "callId" to "k1", "channelId" to "c1", "media" to "video", "fromDeviceId" to "d2", "expiresAt" to java.time.Instant.ofEpochMilli(1_798_000_000_000).toString()),
    )
    assertEquals(PushEvent.CallEnded("k1"), push("type" to "call.ended", "callId" to "k1", "reason" to "missed"))
    assertEquals(PushEvent.Test, push("type" to "test"))
  }

  @Test fun `pushes that name nothing usable are ignored`() {
    assertNull(push()); assertNull(push("type" to "something.new", "channelId" to "c1"))
    assertNull(push("type" to "message")); assertNull(push("type" to "message", "channelId" to " "))
    assertNull(push("type" to "call", "callId" to "k1")); assertNull(push("type" to "call", "channelId" to "c1")); assertNull(push("type" to "call.ended"))
  }

  @Test fun `odd extras do not lose the message or the call`() {
    assertEquals(PushEvent.Message("c1", null), push("type" to "message", "channelId" to "c1", "cursor" to "soon"))
    assertEquals(PushEvent.Call("k1", "c1", "", video = false, expiresAt = null), push("type" to "call", "callId" to "k1", "channelId" to "c1", "media" to "smell", "expiresAt" to "later"))
  }

  // ---- messages ----

  @Test fun `a message is shown unless it was seen, is being looked at or is muted`() {
    val m = PushEvent.Message("c1", 10)
    assertTrue(worthShowing(m, ChatNow(readCursor = 9)))
    assertFalse("read here already", worthShowing(m, ChatNow(readCursor = 10)))
    assertFalse(worthShowing(m, ChatNow(onScreen = true))); assertFalse(worthShowing(m, ChatNow(muted = true)))
    assertTrue("a chat this phone does not know yet", worthShowing(m, ChatNow()))
    assertTrue("no cursor: better once too often", worthShowing(m.copy(cursor = null), ChatNow(readCursor = 99)))
  }

  @Test fun `one notification stands for all chats and never says more than that`() {
    val (one, first) = null.with("a", 1_000)
    assertEquals("New message" to "a", one.text to one.opens); assertTrue(first)
    val (two, second) = one.with("b", 2_000)
    assertEquals("New messages in 2 chats", two.text); assertNull("a tap opens the list", two.opens); assertTrue("another chat may sound", second)
    assertEquals("b", two.without("a")!!.opens); assertNull(one.without("a")); assertEquals(two, two.without("zzz"))
  }

  @Test fun `a lively chat sounds once a minute`() {
    val (a, _) = null.with("a", 1_000)
    val (b, again) = a.with("a", 30_000)
    assertFalse(again); assertEquals("the quiet minute does not grow", 1_000L, b.soundedAt); assertEquals(listOf("a"), b.chats)
    assertTrue(b.with("a", 1_000 + QUIET_MS).second)
    assertTrue("the clock was set back", b.with("a", 500).second)
  }

  // ---- calls ----

  @Test fun `a call rings for what is left of it`() {
    assertEquals(20_000L, ringMs(120_000, 100_000, 45_000))
    assertEquals("a phone whose clock is behind", 45_000L, ringMs(900_000, 100_000, 45_000))
    assertNull("over", ringMs(100_000, 100_000, 45_000)); assertNull(ringMs(null, 100_000, 45_000))
  }

  // ---- mutes ----

  @Test fun `mutes from the hub end when they should`() {
    val all = mutesOf(listOf(MuteDto("a"), MuteDto("b", "1970-01-01T00:00:10Z"), MuteDto("c", "whenever")))
    assertEquals(mapOf("a" to FOREVER, "b" to 10_000L, "c" to FOREVER), all)
    assertEquals(setOf("a", "b", "c"), all.at(9_999).keys); assertEquals(setOf("a", "c"), all.at(10_000).keys)
    assertEquals(4_000L, all.nextEnd(6_000)); assertNull(all.nextEnd(10_000))
  }

  @Test fun `the three choices`() {
    assertEquals(listOf(3_600_005L, 28_800_005L, FOREVER), MuteFor.entries.map { it.until(5) })
  }

  // ---- the note ----

  @Test fun `the permission is asked for once, and only when it helps`() {
    val open = { _: AlertsNote -> false }
    assertEquals(AlertsNote.TurnOn, alertsNoteFor(available = true, allowed = false, open))
    assertEquals(AlertsNote.None, alertsNoteFor(available = true, allowed = true, open))
    assertEquals("Android's yes changes nothing on such a server", AlertsNote.NotYet, alertsNoteFor(available = false, allowed = true, open))
    assertEquals(AlertsNote.None, alertsNoteFor(true, false) { it == AlertsNote.TurnOn })
    assertEquals("closing the old note does not answer the question", AlertsNote.TurnOn, alertsNoteFor(true, false) { it == AlertsNote.NotYet })
  }
}
