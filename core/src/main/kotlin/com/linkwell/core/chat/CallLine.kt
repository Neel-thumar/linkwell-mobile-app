package com.linkwell.core.chat

import com.linkwell.core.hub.HubJson
import kotlinx.serialization.Serializable

enum class CallResult {
  /** Both heard each other. */
  ANSWERED,
  /** I called, nobody answered. */
  NO_ANSWER,
  /** The other person said no, or I did ([CallLine.outgoing] tells). */
  DECLINED,
  /** I gave up before it connected. */
  CANCELLED,
  /** They called and I did not answer. */
  MISSED,
  /** They did not have LinkWell open. */
  OFFLINE,
  BUSY,
  /** Answered, but the phones could not connect, or something went wrong. */
  FAILED,
}

/** One call, as remembered in the chat on this phone only. */
@Serializable
data class CallLine(val outgoing: Boolean, val video: Boolean, val result: CallResult, val seconds: Long = 0) {
  /** Plain words, also for the chat list and saved copies. */
  val text: String get() {
    val call = if (video) "video call" else "call"
    val who = if (outgoing) "You called" else if (video) "Video call" else "Voice call"
    return when (result) {
      CallResult.ANSWERED -> "$who · ${length(seconds)}"
      CallResult.NO_ANSWER -> "You called · No answer"
      CallResult.DECLINED -> if (outgoing) "You called · Declined" else "You declined a $call"
      CallResult.CANCELLED -> "You called · Cancelled"
      CallResult.MISSED -> "Missed $call"
      CallResult.OFFLINE -> "You called · They didn't have LinkWell open"
      CallResult.BUSY -> "You called · Busy"
      CallResult.FAILED -> "$who · Couldn't connect"
    }
  }

  internal fun raw(): String = PREFIX + HubJson.encodeToString(serializer(), this)

  internal companion object {
    private const val PREFIX = "call:"
    fun parse(raw: String?): CallLine? =
      raw?.takeIf { it.startsWith(PREFIX) }?.let { runCatching { HubJson.decodeFromString(serializer(), it.removePrefix(PREFIX)) }.getOrNull() }

    private fun length(s: Long) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
  }
}

/** The call this row stands for, or null when it is not a call line. */
val ChatMessage.call: CallLine? get() = if (content == Content.SYSTEM) CallLine.parse(raw) else null
