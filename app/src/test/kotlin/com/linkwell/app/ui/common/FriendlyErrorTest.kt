package com.linkwell.app.ui.common

import com.linkwell.core.account.ApprovalNeededException
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.hub.HubException
import java.io.IOException
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.util.concurrent.ExecutionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendlyErrorTest {
  private val raw = "RAW hub token device 500"

  @Test fun neverShowsTheExceptionsOwnText() {
    val all = listOf(
      HubException.Unauthorized(raw), HubException.Forbidden(raw), HubException.NotFound(raw), HubException.Conflict(raw), HubException.Gone(raw),
      HubException.BadRequest(raw), HubException.RateLimited(5), HubException.Server(500, raw), HubException.Network(IOException(raw)),
      NeedsAccountException(raw), DifferentAccountException(raw), OtherServerException(raw), ApprovalNeededException(),
      IllegalStateException(raw), IOException(raw), RuntimeException(raw, IOException(raw)), Error(raw), Exception(),
    )
    for (e in all) {
      val said = friendlyError(e)
      assertTrue("$e", said.isNotBlank())
      for (word in listOf("RAW", "hub", "token", "device", "500", "Exception", "server")) assertFalse("$e: $said", said.contains(word, ignoreCase = word != "RAW"))
    }
  }

  @Test fun unknownEndsInTheGenericSentence() {
    assertEquals("Something went wrong. Please try again.", friendlyError(IllegalStateException(raw)))
    assertEquals("Something went wrong. Please try again.", friendlyError(HubException.BadRequest(raw)))
  }

  @Test fun looksInsideWrappers() {
    val network = "Couldn't connect. Check your internet, or try again in a minute."
    assertEquals(network, friendlyError(ExecutionException(HubException.Network(IOException(raw)))))
    assertEquals(network, friendlyError(RuntimeException(UnknownHostException(raw))))
  }

  @Test fun waitingTimeIsReadable() {
    assertEquals("Too many tries. Wait 1 second and try again.", friendlyError(HubException.RateLimited(0)))
    assertEquals("Too many tries. Wait 30 seconds and try again.", friendlyError(HubException.RateLimited(30)))
    assertEquals("Too many tries. Wait 15 minutes and try again.", friendlyError(HubException.RateLimited(900)))
    assertTrue(friendlyError(HubException.RateLimited(Long.MAX_VALUE)).endsWith("minutes and try again."))
  }

  @Test fun times() {
    val noon = ZonedDateTime.now().withHour(12).withMinute(5)
    fun iso(z: ZonedDateTime) = z.toInstant().toString()
    assertEquals("12:05", shortTime(iso(noon)))
    assertEquals("12:05", clockTime(iso(noon)))
    assertEquals("today at 12:05", dayAndTime(iso(noon)))
    assertEquals("tomorrow at 12:05", dayAndTime(iso(noon.plusDays(1))))
    assertEquals("", shortTime(null)); assertEquals("", clockTime("nonsense")); assertEquals("", dayAndTime("nonsense"))
  }

  @Test fun `a full phone and a missing computer have their own words`() {
    assertEquals("None of your computers is in this chat.", friendlyError(com.linkwell.core.account.NoComputerException()))
    assertTrue("another sign-in" in friendlyError(com.linkwell.app.data.PhoneHasChatsException()))
    assertTrue("ten minutes" in com.linkwell.app.ui.settings.codeProblem(com.linkwell.core.hub.HubException.BadRequest("x")))
  }
}
