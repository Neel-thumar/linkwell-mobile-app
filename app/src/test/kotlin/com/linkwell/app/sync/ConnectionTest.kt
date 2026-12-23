package com.linkwell.app.sync

import com.linkwell.core.hub.HubException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionTest {
  /** Every state seen over time, stepping exactly when the state says it may change. */
  private fun over(l: Link, until: Long): List<Pair<Long, Connection>> {
    val seen = mutableListOf<Pair<Long, Connection>>()
    var t = 0L
    while (true) {
      val c = connectionAt(l, t)
      if (seen.lastOrNull()?.second != c) seen += t to c
      t += nextConnectionChange(l, t) ?: break
      if (t > until) break
    }
    return seen
  }

  @Test fun `a slow hub goes through the steps of the spec`() = assertEquals(
    listOf(0L to Connection.QUIET, 3_000L to Connection.CONNECTING, 10_000L to Connection.WAKING, 75_000L to Connection.CANT_CONNECT),
    over(Link(tryingSince = 0, running = true), 200_000),
  )

  @Test fun `refused is said soon, no internet wins, a short gap is ignored`() {
    assertEquals(listOf(0L to Connection.QUIET, 3_000L to Connection.CANT_CONNECT), over(Link(0, refused = true, running = true), 200_000))
    assertEquals(listOf(0L to Connection.CONNECTED, 1_500L to Connection.NO_INTERNET), over(Link(offlineSince = 0, running = true), 200_000))
  }

  @Test fun `connected and stopped are stable`() {
    assertEquals(Connection.CONNECTED, connectionAt(Link(running = true), 5)); assertNull(nextConnectionChange(Link(running = true), 5))
    assertEquals(Connection.QUIET, connectionAt(Link(tryingSince = 0), 99_000)); assertNull(nextConnectionChange(Link(tryingSince = 0), 5))
  }

  @Test fun `slow is not refused`() {
    assertFalse(isRefusal(HubException.Network(SocketTimeoutException())))
    assertFalse(isRefusal(HubException.Network(SocketTimeoutException(), requestSent = false)))
    assertFalse(isRefusal(HubException.Network(IOException("closed"))))
    assertFalse(isRefusal(HubException.Server(503, "")))
    assertTrue(isRefusal(HubException.Network(ConnectException(), requestSent = false)))
    assertTrue(isRefusal(HubException.Server(500, "")))
  }
}
