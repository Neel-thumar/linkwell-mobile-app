package com.linkwell.app.data

import com.linkwell.core.account.Identity
import com.linkwell.core.account.Leftover
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneOwnerTest {
  private val prefs = MapPrefs()
  private val id = Identity("https://h", "d1", "Phone", "hubt_SECRET", "priya", password = "pw", appToken = "hubs_SECRET")

  @Test fun `the owner is known without the key store, and no secret is written`() {
    PhoneOwner(prefs).note(id)
    assertEquals(Owner("https://h", "d1", "Phone", "priya"), PhoneOwner(prefs).read())
    assertFalse(prefs.map.values.any { "SECRET" in it.toString() || it == "pw" })
  }

  @Test fun `an empty phone is signed out, one with a sign-in or chats is not`() {
    val o = PhoneOwner(prefs)
    assertNull(o.unreadable(hasSignIn = false, hasChats = false, myDeviceId = null))
    // From before the note existed: my own messages tell the device.
    assertEquals(Owner(null, "d7", "", null), o.unreadable(hasSignIn = true, hasChats = true, myDeviceId = "d7"))
    assertFalse(o.unreadable(hasSignIn = true, hasChats = false, myDeviceId = null)!!.known)
    o.note(id)
    assertEquals("d1", o.unreadable(hasSignIn = false, hasChats = true, myDeviceId = "d7")!!.deviceId)
  }

  @Test fun `erasing is remembered until it is done`() {
    PhoneOwner(prefs).apply { note(id); startErasing() }
    assertTrue(PhoneOwner(prefs).erasing)
    PhoneOwner(prefs).clear()
    assertFalse(PhoneOwner(prefs).erasing); assertNull(PhoneOwner(prefs).read())
  }

  @Test fun `leftovers survive a restart`() = runBlocking {
    val a = Leftover("d2", Leftover.Kind.PHONE, 5); val b = Leftover("c2", Leftover.Kind.CHAT)
    SavedLeftovers(prefs).apply { put(a); put(b); put(a.copy(until = 9)) }
    assertEquals(setOf(a.copy(until = 9), b), SavedLeftovers(prefs).all().toSet())
    SavedLeftovers(prefs).remove("d2"); assertEquals(listOf(b), SavedLeftovers(prefs).all())
  }
}
