package com.linkwell.app.update

import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UpdateProblemTest {
  private val mb = 1024L * 1024

  @Test fun `exception text never reaches the user`() {
    for (e in listOf(UnknownHostException("Unable to resolve host github.com"), IOException("ENOSPC github.com"), IllegalStateException("x github.com"))) {
      for (free in listOf(0L, 500 * mb)) assertFalse("github" in problem(e, free, 20 * mb))
    }
  }

  @Test fun `the sentence fits the trouble`() {
    assertEquals("There isn't enough free space on this phone for the update.", problem(IOException("x"), 5 * mb, 20 * mb))
    assertEquals("The download didn't finish. Check your internet and try again.", problem(IOException("x"), 500 * mb, 20 * mb))
    assertEquals("The download was damaged. Try again.", problem(UpdateProblem("The download was damaged. Try again."), 0, 0))
  }
}
