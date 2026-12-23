package com.linkwell.app.data

import com.linkwell.app.data.db.HitKind
import com.linkwell.app.data.db.SearchHit
import com.linkwell.core.links.QrLink
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What waits on the phone over the end of the app: a friend's chat code and AI chat drafts. */
class HeldThingsTest {
  private class Masters : MasterKeys {
    val made = mutableMapOf<String, SecretKey>()
    var broken = false
    override fun find(alias: String): SecretKey? { if (broken) error("keystore"); return made[alias] }
    override fun create(alias: String): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { made[alias] = it }
  }

  private val prefs = MapPrefs()
  private val masters = Masters()
  private var time = 1_000_000_000_000L
  /** A new process. */
  private fun held() = HeldChatCode(SecureStore(prefs, masters)) { time }
  private val link = QrLink.Join("https://hub.example", "invite-token", "enc1.key", direct = true)
  private val bare = QrLink.Join(null, "other-token", null, direct = false)
  private val day = 24 * 3_600_000L

  @Test fun `a code comes back after a restart and is stored encrypted`() {
    held().save(link)
    assertEquals(link, held().load())
    assertFalse(prefs.map.values.any { "invite-token" in it.toString() || "enc1.key" in it.toString() })
    held().save(bare); assertEquals(bare, held().load())
    held().save(null); assertNull(held().load()); assertTrue(prefs.map.isEmpty())
  }

  @Test fun `it ends after seven days, restarts do not renew it`() {
    held().save(link)
    time += 6 * day
    val h = held(); assertEquals(link, h.load()); h.save(link)
    time += day
    assertNull(held().load()); assertTrue(prefs.map.isEmpty())
    held().save(link); time -= 30 * day
    assertNull(held().load())
  }

  @Test fun `a code that cannot be read right now is kept`() = runBlocking {
    held().save(link)
    masters.broken = true
    val h = held(); val flow = MutableStateFlow(h.load())
    assertNull(flow.value)
    val job = launch { h.keep(flow) }; repeat(5) { yield() }; job.cancel()
    masters.broken = false
    assertEquals(link, held().load())
  }

  @Test fun `every change is saved, and time runs out while the app is open`() = runBlocking {
    val h = held(); val flow = MutableStateFlow(h.load())
    val job = launch { h.keep(flow) }; yield()
    flow.value = link; repeat(5) { yield() }; assertEquals(link, held().load())
    flow.value = bare; repeat(5) { yield() }; assertEquals(bare, held().load())
    flow.value = null; repeat(5) { yield() }; assertNull(held().load())
    job.cancel()

    held().save(link); time += 7 * day - 30
    val late = held(); val last = MutableStateFlow(late.load()); assertEquals(link, last.value)
    val ending = launch { late.keep(last) }
    withTimeout(5_000) { while (last.value != null || prefs.map.isNotEmpty()) kotlinx.coroutines.delay(10) }
    ending.cancel()
  }

  @Test fun `drafts survive a restart and go with the chat and the sign-out`() {
    val p = MapPrefs()
    fun drafts() = AgentDrafts(p).apply { load() }
    val d = drafts()
    d["a"] = "half a thought"; d["b"] = "other"; d["c"] = "x"; d["c"] = ""
    assertEquals("half a thought", drafts()["a"]); assertEquals(setOf("a", "b"), p.map.keys)
    d.remove("a"); d["a"] = "given back too late"
    assertEquals("", d["a"]); assertEquals("", drafts()["a"])
    d.clear(); assertEquals("", d["b"]); assertTrue(p.map.isEmpty())
    d["new"] = "hi"; assertEquals("hi", drafts()["new"])
  }

  @Test fun `a hit says what it is`() {
    fun hit(mime: String?, name: String?) = SearchHit("1", "c", "t", "s", false, "", "t", mime, name)
    assertEquals(listOf(HitKind.TEXT, HitKind.PHOTO, HitKind.VIDEO, HitKind.AUDIO, HitKind.FILE), listOf(null, "image/png", "video/mp4", "audio/mp4", "application/pdf").map { hit(it, "n").kind })
    assertNull(hit(null, null).media); assertEquals("Photo", hit("image/jpeg", "IMG_1.jpg").media); assertEquals("Plan.pdf", hit("application/pdf", "Plan.pdf").media)
    assertEquals("File", hit("application/pdf", "").media)
  }
}
