package com.linkwell.app.ui.settings

import com.linkwell.core.hub.AppSessionDto
import com.linkwell.core.hub.DeviceDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneListTest {
  private fun said(p: MyPhone, known: Boolean) = signOutWords(p, known).let { it.short + " " + it.more }
  private fun session(id: String, label: String?, current: Boolean = false, seen: String = "2026-12-20T10:00:00Z") = AppSessionDto(id, label, lastSeenAt = seen, current = current)

  @Test fun `this phone first, switched off ones hidden, computers known`() {
    val list = myPhones(
      listOf(DeviceDto("old", "LinkWell · Old", "disabled"), DeviceDto("pc", "Den script"), DeviceDto("b", "LinkWell · OPPO B"), DeviceDto("me", "LinkWell · Pixel 9", createdAt = "2026-10-21T10:00:00Z")),
      listOf(session("s1", "LinkWell · Pixel 9", current = true), session("s2", "LinkWell · OPPO B")), "me",
    )
    assertEquals(listOf("Pixel 9", "OPPO B", "Den"), list.map { it.name })
    assertTrue(list[0].current)
    assertEquals("2026-10-21T10:00:00Z", list[0].added); assertNull(list[1].added)
    assertEquals(emptyList<String>(), list[0].sessionIds)
    assertEquals(listOf("s2"), list[1].sessionIds)
    assertEquals(PhoneKind.Computer, list[2].kind)
  }

  @Test fun `two phones with one name end every sign-in of that name, but never mine`() {
    val list = myPhones(
      listOf(DeviceDto("me", "LinkWell · X"), DeviceDto("a", "LinkWell · X"), DeviceDto("b", "LinkWell · X")),
      listOf(session("mine", "LinkWell · X", current = true), session("s1", "LinkWell · X"), session("s2", "LinkWell · X")), "me",
    )
    val other = list.filter { !it.current }
    assertEquals(2, other.size)
    other.forEach { assertEquals(listOf("s1", "s2"), it.sessionIds); assertTrue(it.sameName); assertNull(it.lastUsed) }
    assertTrue("ask for your password too" in said(other[0], true))
  }

  @Test fun `a sign-in without its device is still listed`() {
    val list = myPhones(listOf(DeviceDto("me", "LinkWell · X"), DeviceDto("gone", "LinkWell · Y", "disabled")), listOf(session("s", "LinkWell · Y"), session("n", null)), "me")
    assertEquals(listOf("X", "Y", "Phone"), list.map { it.name })
    assertNull(list[1].deviceId)
    assertTrue("can't tell whether it still gets messages" in said(list[1], true))
  }

  @Test fun `long names match their shortened sign-in`() {
    val long = "LinkWell · " + "x".repeat(70)
    assertEquals(listOf("s"), myPhones(listOf(DeviceDto("a", long)), listOf(session("s", long.take(60))), "me").single().sessionIds)
  }

  @Test fun `the text claims account access only when a sign-in is ended`() {
    val phone = MyPhone("a", "OPPO", PhoneKind.Phone)
    assertFalse("start chats" in said(phone, true))
    assertTrue("can't start chats" in said(phone.copy(sessionIds = listOf("s")), true))
    assertTrue("may still be able to start chats" in said(phone, false))
    listOf(phone, phone.copy(deviceId = null), phone.copy(kind = PhoneKind.Computer)).forEach { assertTrue("already on it stay there" in signOutWords(it, true).short) }
  }
}
