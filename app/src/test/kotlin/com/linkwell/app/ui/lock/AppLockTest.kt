package com.linkwell.app.ui.lock

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLockTest {
  /** Only "the person closed it", a timeout or a cancel leave the lock screen waiting; any trouble goes on to the phone's PIN screen. */
  @Test fun troubleWithThePromptLeadsToThePinScreen() =
    assertEquals(setOf(1, 2, 4, 7, 8, 9, 11, 12, 14, 15), (1..15).filter { it != 6 && needsScreenLockCheck(it) }.toSet())

  @Test fun onlyAPhoneThatCannotAskIsOpened() {
    assertEquals(null, lockAnswerOf { })
    assertEquals(LockAnswer.CannotAsk, lockAnswerOf { throw android.content.ActivityNotFoundException() })
    assertEquals(LockAnswer.No, lockAnswerOf { throw SecurityException() })
  }
}
