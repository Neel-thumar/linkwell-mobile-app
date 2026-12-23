package com.linkwell.core.live

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Requests on one [LiveSocket]: ids, answers, and never faster than the hub allows. [send] must run while it is used. */
internal class LiveConnection(private val socket: LiveSocket, private val now: () -> Long) {
  private val out = Channel<String>(Channel.UNLIMITED)
  private val waiting = ConcurrentHashMap<String, CompletableDeferred<LiveFrame.Answer>>()
  private val ids = AtomicInteger()
  private fun newId() = "r" + ids.incrementAndGet()

  /** Sends what [ask] and [tell] hand over, in order and paced. Runs until cancelled. */
  suspend fun send() {
    var room = BURST
    var at = now()
    fun refill() { val t = now(); room = min(BURST, room + (t - at) * PER_SECOND / 1000); at = t }
    for (text in out) {
      refill()
      while (room < 1) { delay(ceil((1 - room) * 1000 / PER_SECOND).toLong()); refill() }
      room -= 1
      socket.send(text)
    }
  }

  /** Sends a request and waits for its answer. An answer that never comes means the connection is not usable. */
  suspend fun ask(frame: (id: String) -> String): LiveFrame.Answer {
    val id = newId()
    val answer = CompletableDeferred<LiveFrame.Answer>()
    waiting[id] = answer
    try {
      out.trySend(frame(id))
      return withTimeoutOrNull(ANSWER_MS) { answer.await() } ?: throw noAnswer()
    } finally {
      waiting -= id
    }
  }

  /** Sends without waiting for anything. */
  fun tell(frame: (id: String) -> String) { out.trySend(frame(newId())) }

  fun answered(a: LiveFrame.Answer) { a.requestId?.let { waiting[it] }?.complete(a) }

  companion object {
    // The hub takes 30 at once, then 10 a second, and closes after 10 frames too many. A little less, as its clock is not ours.
    const val BURST = 28.0
    const val PER_SECOND = 8.0
    /** The hub's database may have to wake up first. */
    const val ANSWER_MS = 30_000L
  }
}
