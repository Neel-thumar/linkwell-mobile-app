package com.linkwell.app.ui.qr

import com.linkwell.app.ui.auth.readSignUpLink
import com.linkwell.core.account.SignUpInvite
import com.linkwell.core.account.SignUpInvites
import com.linkwell.core.hub.HubException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteWordsTest {
  private val link = "https://hub.example/signup#hubi_0123456789abcdef.Ab-c_D"
  private val invite = SignUpInvite("i", "2026-12-24T10:00:00Z", "2031-12-31T10:00:00Z", "https://hub.example", link)
  private fun left(remaining: Int, limit: Int = 5, open: Int = 0) = remainingLine(SignUpInvites(List(open) { invite }, limit, remaining))

  @Test fun `the whole message can be pasted into the sign-up page`() {
    val read = readSignUpLink(inviteMessage(invite), "https://usual.example")!!
    assertEquals("https://hub.example", read.server); assertEquals("hubi_0123456789abcdef.Ab-c_D", read.token)
    assertTrue("works once, until 31 " in inviteMessage(invite))
  }

  @Test fun `how many are left`() {
    assertEquals("You can invite 3 more people.", left(3)); assertEquals("You can invite 1 more person.", left(1))
    assertTrue("Take back" in left(0, open = 1)); assertFalse("Take back" in left(0))
    assertTrue(left(0).startsWith("You have no invites left")); assertEquals(INVITES_OFF, left(0, limit = 0))
  }

  @Test fun `off, none left and other troubles differ`() {
    val before = SignUpInvites(listOf(invite), 5, 2)
    assertEquals(INVITES_OFF, remainingLine(refused(before, HubException.Forbidden("RAW"))!!))
    val none = refused(before, HubException.Conflict("RAW"))!!
    assertTrue(remainingLine(none).startsWith("You have no invites left")); assertEquals("open ones stay in the list", 1, none.open.size)
    assertNull(refused(before, HubException.Server(500, "RAW")))
  }

  @Test fun `only a link this phone has can be shown again`() {
    assertTrue("Tap to show" in inviteDetail(invite))
    assertFalse("Tap" in inviteDetail(SignUpInvite("i", "", invite.expiresAt, invite.server, null)))
  }
}
