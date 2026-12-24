package com.linkwell.app.calls

import com.linkwell.core.calls.CallEnd
import com.linkwell.core.calls.CallState
import com.linkwell.core.hub.CallPeerDto
import com.linkwell.core.hub.IncomingCallDto
import org.junit.Assert.assertEquals
import org.junit.Test

class RingerTest {
  private val incoming = CallState.Incoming(IncomingCallDto("k1", "c1", CallPeerDto("d2", "Bob"), 30))

  @Test fun `an incoming call has one ringer`() {
    assertEquals(Ringer.App, ringerFor(incoming, appVisible = true))
    assertEquals(Ringer.Notification, ringerFor(incoming, appVisible = false))
  }

  @Test fun `nothing else rings`() {
    val others = listOf(
      CallState.Idle, CallState.Outgoing("c1", "Bob"), CallState.Connecting("c1", "Bob"), CallState.Connected("c1", "Bob", 0), CallState.Ended("c1", "Bob", CallEnd.MISSED),
    )
    for (s in others) for (visible in listOf(true, false)) assertEquals(Ringer.None, ringerFor(s, visible))
  }

  @Test fun `a locked or hidden app does not say who calls`() {
    assertEquals("Mum", shownCaller("Mum", appLock = false, hidden = false))
    assertEquals(SOMEONE, shownCaller("Mum", appLock = true, hidden = false)); assertEquals(SOMEONE, shownCaller("Mum", appLock = false, hidden = true))
    assertEquals("Android refuses a call without a name", SOMEONE, shownCaller(" ", appLock = false, hidden = false))
  }
}
