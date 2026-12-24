package com.linkwell.app.calls

import com.linkwell.app.data.MapPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RungCallTest {
  private val prefs = MapPrefs()
  /** A new object each time: the process that rang is gone. */
  private val rung get() = RungCall(prefs)

  @Test fun `a new process learns once which call rang`() {
    rung.note("k", "c1", video = true)
    assertNull("another call", rung.take("other"))
    assertEquals("c1" to true, rung.take("k"))
    assertNull("told once", rung.take("k"))
  }

  @Test fun `an answered call is forgotten, and only that one`() {
    rung.note("k", "c1", video = true); rung.clear("k"); assertNull(rung.take("k"))
    rung.note("k2", "c2", video = false); rung.clear("k")
    assertEquals("c2" to false, rung.take("k2"))
  }
}
