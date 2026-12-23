package com.linkwell.core.live

/**
 * When to stop trying the live connection and use the long-poll for a while: at once when the hub does not offer it,
 * else after several failures in a row (a network that blocks WebSockets, for example). Times are in ms of one steady clock.
 */
class LiveFallback {
  private var failures = 0
  private var offUntil = Long.MIN_VALUE

  @Synchronized fun usable(now: Long) = now >= offUntil

  /** A connection ended (or was not made) after working for [workedMs]; 0 = it never worked. */
  @Synchronized fun ended(why: LiveEnd, workedMs: Long, now: Long) {
    if (why == LiveEnd.Off) { offUntil = now + OFF_MS; return }
    if (workedMs >= STEADY_MS) { failures = 0; return }
    if (++failures < MAX_FAILURES) return
    offUntil = now + PAUSE_MS
    failures = MAX_FAILURES - 1 // the next try decides alone: no row of failures every few minutes
  }

  /** The app came on screen or the phone changed networks: everything may be different. */
  @Synchronized fun reset() { failures = 0; offUntil = Long.MIN_VALUE }

  companion object {
    const val MAX_FAILURES = 3
    /** A connection that lasted this long was a good one. */
    const val STEADY_MS = 60_000L
    const val PAUSE_MS = 5 * 60_000L
    const val OFF_MS = 30 * 60_000L
  }
}
