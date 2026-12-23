package com.linkwell.app.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Undo bar lasts exactly as long as the undo itself. */
class OfferUndoTest {
  private suspend fun SnackbarHostState.showing(text: String) { while (currentSnackbarData?.visuals?.message != text) delay(1) }

  @Test fun `the bar goes when its time is over, and a tap before counts`() = runBlocking {
    val bar = SnackbarHostState()
    val over = async { bar.offerUndo("Deleted", 60) }
    bar.showing("Deleted")
    assertFalse(over.await()); assertNull(bar.currentSnackbarData)
    val tapped = async { bar.offerUndo("Deleted", 5_000) }
    bar.showing("Deleted"); bar.currentSnackbarData!!.performAction()
    assertTrue(tapped.await())
  }

  @Test fun `another delete takes over the bar`() = runBlocking {
    val bar = SnackbarHostState()
    val first = async { bar.offerUndo("First", 5_000) }; bar.showing("First")
    val second = async { bar.offerUndo("Second", 5_000) }; bar.showing("Second")
    assertFalse(first.await())
    bar.currentSnackbarData!!.performAction(); assertTrue(second.await())
  }

  @Test fun `time spent behind another message counts, so the bar is never late`() = runBlocking {
    val bar = SnackbarHostState()
    val a = launch { bar.showSnackbar("A") }; bar.showing("A")
    val b = launch { bar.showSnackbar("B", duration = SnackbarDuration.Indefinite) }; delay(5)
    assertFalse(bar.offerUndo("Deleted", 60))
    assertEquals("B", bar.currentSnackbarData?.visuals?.message)
    a.cancel(); b.cancel()
  }
}
