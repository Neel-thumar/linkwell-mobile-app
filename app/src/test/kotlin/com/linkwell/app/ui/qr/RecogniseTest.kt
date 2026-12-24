package com.linkwell.app.ui.qr

import com.linkwell.core.links.QrLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecogniseTest {
  private val secret = "lwl_abcdefghijklmnopqrst"

  @Test fun `each kind of code is told apart`() {
    assertTrue(recognise(QrLink.join("https://hub.example", "tok", "key", true)) is Scanned.Chat)
    assertTrue(recognise("https://hub.example/join#tok") is Scanned.Chat)
    assertTrue(recognise(QrLink.pair("https://hub.example", "123", emptyMap(), "neel")) is Scanned.Phone)
    assertTrue(recognise("https://hub.example/agent-connect/phone#$secret") is Scanned.AiChat)
    assertEquals("https://hub.example/signup#hubi_0a.B-_c", (recognise(" https://hub.example/signup#hubi_0a.B-_c\n") as Scanned.SignUp).link)
    assertEquals(Scanned.ForAiAgent, recognise("https://hub.example/agent-connect/c/$secret"))
  }

  @Test fun `other texts are not ours`() {
    for (t in listOf("", "hello", "https://example.com", "WIFI:S:home;T:WPA;P:pass;;", "linkwell://join?v=1", "https://hub.example/join#", "https://shop.example/signup#offers", "https://hub.example/signup")) assertEquals(t, Scanned.Unknown, recognise(t))
  }

  @Test fun `a scanned secret is not in the description`() {
    assertFalse(recognise(QrLink.join("https://hub.example", "tok-secret", "key-secret", true)).toString().contains("secret"))
    assertFalse(recognise("https://hub.example/signup#hubi_secret").toString().contains("secret"))
  }
}
