package com.linkwell.app.sync

import com.linkwell.core.hub.HubException

/** What the home screen says about the connection (words and times: _context/redesign-behaviour.md 4.10). */
enum class Connection {
  /** The last check worked. */
  CONNECTED,
  /** Trying for a moment only, or not started: say nothing. */
  QUIET,
  CONNECTING,
  /** Taking long: the hosted hub is probably waking from sleep. */
  WAKING,
  /** Too long, or it was refused. Trying goes on. */
  CANT_CONNECT,
  /** The phone itself has no network. */
  NO_INTERNET,
}

/** What sync knows right now; times are in milliseconds of one steady clock. */
internal data class Link(
  /** Since when the hub has not answered; null = it did, last time. */
  val tryingSince: Long? = null,
  /** The last try failed in a way that is not "just slow". */
  val refused: Boolean = false,
  /** Since when the phone has no network; null = it has one. */
  val offlineSince: Long? = null,
  val running: Boolean = false,
)

private const val QUIET_MS = 3_000L
private const val WAKING_MS = 10_000L
private const val GIVE_UP_MS = 75_000L
/** Moving from Wi-Fi to mobile data has a gap without any network. */
private const val NETWORK_GAP_MS = 1_500L

internal fun connectionAt(l: Link, now: Long): Connection {
  if (!l.running) return Connection.QUIET
  if (l.offlineSince != null && now - l.offlineSince >= NETWORK_GAP_MS) return Connection.NO_INTERNET
  val waited = now - (l.tryingSince ?: return Connection.CONNECTED)
  return when {
    waited < QUIET_MS -> Connection.QUIET
    l.refused || waited >= GIVE_UP_MS -> Connection.CANT_CONNECT
    waited < WAKING_MS -> Connection.CONNECTING
    else -> Connection.WAKING
  }
}

/** How long until [connectionAt] can give another answer for the same [l]; null = never. */
internal fun nextConnectionChange(l: Link, now: Long): Long? {
  if (!l.running) return null
  val times = listOfNotNull(
    l.offlineSince?.plus(NETWORK_GAP_MS), l.tryingSince?.plus(QUIET_MS), l.tryingSince?.plus(WAKING_MS), l.tryingSince?.plus(GIVE_UP_MS),
  )
  return times.filter { it > now }.minOrNull()?.minus(now)
}

/** True unless the failure is what a slowly waking hub looks like (no answer in time, or its host's 502 to 504). */
internal fun isRefusal(e: Throwable): Boolean = when (e) {
  is HubException.Network -> !(e.requestSent || e.cause is java.io.InterruptedIOException)
  is HubException.Server -> e.status !in 502..504
  else -> true
}
