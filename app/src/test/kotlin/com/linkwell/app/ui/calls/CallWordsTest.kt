package com.linkwell.app.ui.calls

import android.Manifest
import com.linkwell.app.ui.common.clock
import com.linkwell.core.calls.CallEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallWordsTest {
  @Test fun `time grows into hours`() {
    assertEquals(listOf("0:00", "0:07", "12:40", "1:02:09"), listOf(-3000L, 7000L, 760_000L, 3_729_000L).map(::clock))
  }

  @Test fun `a message is offered only when my own call reached nobody`() {
    assertTrue(nobodyThere(CallEnd.OFFLINE, iCalled = true))
    assertTrue(nobodyThere(CallEnd.MISSED, iCalled = true))
    assertFalse(nobodyThere(CallEnd.MISSED, iCalled = false))
    assertFalse(nobodyThere(CallEnd.HUNG_UP, iCalled = true))
  }

  @Test fun `the reason is given only for what the phone will ask`() {
    assertNull(askText("Priya", emptyList()))
    assertFalse("camera" in askText("Priya", listOf(Manifest.permission.RECORD_AUDIO))!!)
    assertTrue("still talk" in askText("Priya", listOf(Manifest.permission.CAMERA))!!)
  }

  @Test fun `an answer that came too late is not called no answer`() {
    assertEquals("No answer", endText(CallEnd.MISSED, "Priya", iCalled = true))
    assertEquals("The call had already ended", endText(CallEnd.MISSED, "Priya", iCalled = false))
  }

  @Test fun `an unreachable phone is not blamed on a closed app when calls wake it`() {
    assertTrue("open" in endText(CallEnd.OFFLINE, "Priya", iCalled = true))
    assertFalse("open" in endText(CallEnd.OFFLINE, "Priya", iCalled = true, wakes = true))
  }

  @Test fun `a computer is not a person with a phone`() {
    assertTrue("program" in endText(CallEnd.OFFLINE, "PC", iCalled = true, wakes = true, computer = true))
    assertTrue("server" in endText(CallEnd.UNAVAILABLE, "PC", iCalled = true, computer = true))
    assertEquals("No answer", endText(CallEnd.MISSED, "PC", iCalled = true, computer = true))
    assertTrue(nobodyThere(CallEnd.UNAVAILABLE, iCalled = true, computer = true))
    assertFalse(nobodyThere(CallEnd.UNAVAILABLE, iCalled = true))
  }
}
