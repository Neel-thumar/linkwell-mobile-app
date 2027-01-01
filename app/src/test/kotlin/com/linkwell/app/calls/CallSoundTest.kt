package com.linkwell.app.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallSoundTest {
  private val phone = SoundPlace(SoundKind.Phone, "Phone")
  private val speaker = SoundPlace(SoundKind.Speaker, "Speaker")
  private val buds = SoundPlace(SoundKind.Bluetooth, "Buds")
  private val watch = SoundPlace(SoundKind.Bluetooth, "Watch")
  private val wired = SoundPlace(SoundKind.Wired, "Headphones")

  @Test fun `connected buds are used for voice and video`() {
    for (video in listOf(true, false)) assertEquals(buds, automaticPlace(listOf(phone, speaker, wired, buds), video))
    assertEquals(wired, automaticPlace(listOf(speaker, wired), video = true))
  }

  @Test fun `without a headset voice is at the ear and video on the speaker`() {
    assertEquals(phone, automaticPlace(listOf(speaker, phone), video = false))
    assertEquals(speaker, automaticPlace(listOf(phone, speaker), video = true))
    assertEquals("a tablet has no ear piece", speaker, automaticPlace(listOf(speaker), video = false))
    assertNull(automaticPlace(emptyList(), video = false))
  }

  @Test fun `buds that connect during a call take over`() {
    assertEquals(buds, chosenAfter(listOf(phone, speaker), listOf(phone, speaker, buds), speaker))
    assertEquals(watch, chosenAfter(listOf(phone, buds), listOf(phone, buds, watch), null))
  }

  @Test fun `a choice stays until its place is gone`() {
    val all = listOf(phone, speaker, buds)
    assertEquals(speaker, chosenAfter(all, all, speaker))
    assertEquals(speaker, chosenAfter(all, listOf(phone, speaker), speaker))
    assertNull(chosenAfter(all, listOf(phone, speaker), buds))
    assertNull("the start of a call is no news", chosenAfter(null, all, null))
  }
}
