package com.linkwell.app.ui.calls

import android.Manifest
import com.linkwell.core.calls.CallEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallWordsTest {
  @Test fun `time grows into hours`() {
    assertEquals(listOf("0:00", "0:07", "12:40", "1:02:09"), listOf(-3L, 7L, 760L, 3729L).map(::callTime))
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
}
