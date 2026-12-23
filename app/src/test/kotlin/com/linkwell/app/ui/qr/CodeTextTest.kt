package com.linkwell.app.ui.qr

import com.linkwell.core.hub.InvitePreview
import com.linkwell.core.links.QrLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeTextTest {
  private val hour = 3_600_000L

  @Test fun `how long a code works`() {
    assertEquals("for 7 days", lasting(null, 0))
    assertEquals("for 7 days", lasting(7 * 24 * hour - 5_000, 0))
    assertEquals("for 2 days", lasting(47 * hour, 0))
    assertEquals("for 5 hours", lasting(5 * hour + 1, 0))
    assertEquals("for less than an hour", lasting(hour / 2, 0))
  }

  @Test fun `joined line`() {
    assertEquals("Nobody has joined yet", joinedLine(0, null))
    assertEquals("1 person joined", joinedLine(1, null))
    assertEquals("Ravi joined. 3 people so far.", joinedLine(3, "Ravi"))
  }

  @Test fun `countdown keeps two digits`() {
    assertEquals("9:41", countdown(581))
    assertEquals("0:05", countdown(5))
  }

  @Test fun `servers are compared without case and slash`() {
    assertTrue(sameServer("https://Hub.example/", "https://hub.example"))
    assertTrue(sameServer(null, "https://hub.example"))
    assertFalse(sameServer("https://other.example", "https://hub.example"))
  }

  @Test fun `a phone code with few chats stays as it is`() {
    val qr = QrLink.pair("https://hub.example", "123", mapOf("a" to "k"), "neel")
    assertEquals(qr to 0, fitPhoneCode(qr, emptyList()))
  }

  @Test fun `a phone code with many chats keeps the newest that fit`() {
    val ids = (0 until 60).map { "00000000-0000-0000-0000-0000000000%02d".format(it) }
    val qr = QrLink.pair("https://hub.example", "123", ids.associateWith { "k".repeat(43) }, "neel")
    val newestFirst = ids.reversed()
    val (small, leftOut) = fitPhoneCode(qr, newestFirst)
    val link = QrLink.parse(small) as QrLink.Pair
    assertTrue(small.length <= MAX_CODE_BYTES)
    assertEquals("neel", link.username)
    assertEquals("123", link.code)
    assertEquals(60, link.keys.size + leftOut)
    assertTrue(link.keys.size > 20)
    assertEquals(newestFirst.take(link.keys.size).toSet(), link.keys.keys)
  }

  @Test fun `the question names the person or the group`() {
    val direct = QrLink.Join(null, "t", "k", true)
    val p = InvitePreview("Direct · priya #3f9a", "json", "", "member", invitedBy = "priya")
    assertNull(ask(p, direct, true).group)
    assertEquals("priya", ask(p, direct, true).name)
    // A web link does not say that it is a two-person chat; the name does.
    assertNull(ask(p, QrLink.Join(null, "t", null, false), true).group)
    assertTrue(ask(p, QrLink.Join(null, "t", null, false), true).noKey)
    assertEquals("Goa", ask(p.copy(channelName = "Goa"), QrLink.Join(null, "t", "k", false), true).group)
    assertEquals("Someone", ask(p.copy(invitedBy = ""), direct, true).name)
  }
}
