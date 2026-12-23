package com.linkwell.core

import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.live.LiveConnection
import com.linkwell.core.live.LiveEnd
import com.linkwell.core.live.LiveEnded
import com.linkwell.core.live.LiveFallback
import com.linkwell.core.live.LiveSocket
import com.linkwell.core.live.TypingSender
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The parts of the live connection by themselves: OkHttp client, pacing, typing, falling back to the long-poll. */
@OptIn(ExperimentalCoroutinesApi::class)
class LivePartsTest {
  // ---- OkHttp ----

  /** The server's end of one connection. */
  private class Far : WebSocketListener() {
    val opened = LinkedBlockingQueue<WebSocket>()
    val texts = LinkedBlockingQueue<String>()
    val closed = LinkedBlockingQueue<Int>()
    override fun onOpen(webSocket: WebSocket, response: Response) { opened += webSocket }
    override fun onMessage(webSocket: WebSocket, text: String) { texts += text }
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { closed += code; webSocket.close(code, null) }
  }
  private fun <T> LinkedBlockingQueue<T>.next(): T = checkNotNull(poll(10, TimeUnit.SECONDS)) { "nothing came" }

  private fun server(block: suspend (MockWebServer, OkHttpHub) -> Unit) = MockWebServer().use { s ->
    s.start(); runBlocking { block(s, OkHttpHub(s.url("/").toString(), { "tok" })) }
  }
  private suspend fun endOf(block: suspend () -> Unit): LiveEnd = (runCatching { block() }.exceptionOrNull() as LiveEnded).why

  @Test fun `connects as a device, not as a browser, and passes text both ways`() = server { s, hub ->
    val far = Far(); s.enqueue(MockResponse.Builder().webSocketUpgrade(far).build())
    val socket = hub.live().open()
    val r = s.takeRequest()
    assertEquals("/api/v1/live", r.url.encodedPath); assertEquals("Bearer tok", r.headers["Authorization"]); assertNull(r.headers["Origin"]); assertNull(r.headers["Cookie"])
    far.opened.next().send("hello")
    assertEquals("hello", socket.incoming.receive())
    socket.send("hi"); assertEquals("hi", far.texts.next())
    socket.close(); assertEquals(1000, far.closed.next())
  }

  @Test fun `close codes`() = server { s, hub ->
    for ((code, why) in listOf(4401 to LiveEnd.SignedOut, 1001 to LiveEnd.Restarting, 1008 to LiveEnd.Closed(1008))) {
      val far = Far(); s.enqueue(MockResponse.Builder().webSocketUpgrade(far).build())
      val socket = hub.live().open()
      far.opened.next().let { it.send("last"); it.close(code, "x") }
      assertEquals("last", socket.incoming.receive())
      assertEquals(why, endOf { socket.incoming.receive() })
    }
  }

  @Test fun `refused before it opened`() = server { s, hub ->
    fun no(code: Int) = s.enqueue(MockResponse.Builder().code(code).addHeader("Retry-After", "7").build())
    for ((code, why) in listOf(404 to LiveEnd.Off, 401 to LiveEnd.SignedOut, 429 to LiveEnd.Busy(7), 502 to LiveEnd.Lost, 200 to LiveEnd.Lost)) {
      no(code); assertEquals(why, endOf { hub.live().open() })
    }
    s.close()
    assertEquals(LiveEnd.Lost, endOf { hub.live().open() })
  }

  @Test fun `a line that breaks is lost, not closed`() = server { s, hub ->
    val far = Far(); s.enqueue(MockResponse.Builder().webSocketUpgrade(far).build())
    val socket = hub.live().open()
    far.opened.next(); s.close() // the server is gone without a word
    assertEquals(LiveEnd.Lost, endOf { socket.incoming.receive() })
  }

  @Test fun `without a token nothing is tried`() = server { s, _ ->
    assertTrue(runCatching { OkHttpHub(s.url("/").toString(), { null }).live().open() }.exceptionOrNull() is HubException.Unauthorized)
    assertEquals(0, s.requestCount)
  }

  @Test fun `how an ending looks to the rest of the app`() {
    assertEquals(7L, (LiveEnded(LiveEnd.Busy(7)).asHubException() as HubException.RateLimited).retryAfterSeconds)
    // Never "signed out" by itself, and a break looks like a slow hub, not like a refusal.
    val lost = LiveEnded(LiveEnd.SignedOut).asHubException() as HubException.Network
    assertFalse(lost.requestSent); assertTrue(lost.cause is java.io.InterruptedIOException)
    assertTrue((LiveEnded(LiveEnd.Lost, java.net.ConnectException()).asHubException()).cause is java.net.ConnectException)
  }

  // ---- pacing ----

  @Test fun `sending stays below what the hub allows`() = runTest {
    val at = mutableListOf<Pair<Long, String>>()
    val socket = object : LiveSocket {
      override val incoming = Channel<String>()
      override fun send(text: String) = at.add(currentTime to text)
      override fun close() = Unit
    }
    val c = LiveConnection(socket) { currentTime }
    backgroundScope.launch { c.send() }
    repeat(100) { c.tell { id -> id } }
    runCurrent()
    assertEquals(28, at.size) // at once
    advanceTimeBy(60_000)
    assertEquals((1..100).map { "r$it" }, at.map { it.second })
    for (i in at.indices) for (j in i until at.size) assertTrue(j - i + 1 <= 30 + (at[j].first - at[i].first) / 100.0)
  }

  // ---- typing ----

  @Test fun `few typing frames for many keys, and one at the end`() = runTest {
    val sent = mutableListOf<Pair<Long, Boolean>>()
    val t = TypingSender(backgroundScope) { sent += currentTime to it }
    repeat(45) { t.typed("abc"); runCurrent(); advanceTimeBy(200) } // 9 s of writing; repeated with the first key after 4 s
    assertEquals(listOf(0L, 4_200L, 8_400L), sent.map { it.first }); assertTrue(sent.all { it.second })
    t.stopped(); t.stopped(); runCurrent()
    assertEquals(listOf(true, true, true, false), sent.map { it.second })
    // A pause ends it; writing on starts it again at once.
    t.typed("abcd"); runCurrent(); advanceTimeBy(6_000)
    assertEquals(listOf(true, false), sent.drop(4).map { it.second })
    t.typed("abcde"); t.typed(""); t.typed(" ")
    assertEquals(listOf(true, false), sent.drop(6).map { it.second })
  }

  // ---- falling back ----

  @Test fun `falls back when it is not offered or keeps failing`() {
    val f = LiveFallback()
    f.ended(LiveEnd.Off, 0, 1_000)
    assertFalse(f.usable(1_000 + LiveFallback.OFF_MS - 1)); assertTrue(f.usable(1_000 + LiveFallback.OFF_MS))
    f.reset(); assertTrue(f.usable(1_000))
    f.ended(LiveEnd.Lost, 0, 0); f.ended(LiveEnd.Restarting, 5_000, 0); assertTrue(f.usable(0))
    f.ended(LiveEnd.Lost, 0, 0); assertFalse(f.usable(0)); assertTrue(f.usable(LiveFallback.PAUSE_MS))
    // Tried again once: a single failure is enough now, a good connection starts the count anew.
    f.ended(LiveEnd.Lost, 0, LiveFallback.PAUSE_MS); assertFalse(f.usable(LiveFallback.PAUSE_MS))
    f.reset()
    repeat(10) { f.ended(LiveEnd.Lost, LiveFallback.STEADY_MS, 0) }
    assertTrue(f.usable(0))
  }
}
