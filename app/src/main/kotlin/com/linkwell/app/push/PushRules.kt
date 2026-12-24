package com.linkwell.app.push

import com.linkwell.core.hub.MuteDto
import java.time.Instant

// Every decision about pushes, without Android, so that it can be tested.

/** What the hub can say through a push. Never any content: the hub cannot read it, and Google carries these. */
sealed interface PushEvent {
  data class Message(val chatId: String, val cursor: Long?) : PushEvent
  /** [expiresAt]: epoch ms by the hub's clock; null when it was missing or odd. */
  data class Call(val callId: String, val chatId: String, val from: String, val video: Boolean, val expiresAt: Long?) : PushEvent
  data class CallEnded(val callId: String) : PushEvent
  data object Test : PushEvent
}

/** Null for kinds this version does not know, and for pushes without the ids they need. */
fun pushEventOf(data: Map<String, String>): PushEvent? {
  fun id(name: String) = data[name]?.trim()?.takeIf { it.isNotEmpty() }
  return when (data["type"]) {
    "message" -> id("channelId")?.let { PushEvent.Message(it, id("cursor")?.toLongOrNull()) }
    "call" -> {
      val chat = id("channelId") ?: return null
      id("callId")?.let { PushEvent.Call(it, chat, id("fromDeviceId").orEmpty(), data["media"] == "video", timeOf(id("expiresAt"))) }
    }
    "call.ended" -> id("callId")?.let(PushEvent::CallEnded)
    "test" -> PushEvent.Test
    else -> null
  }
}

private fun timeOf(iso: String?): Long? = iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

/** [readCursor]: how far the chat was read on this phone; 0 for a chat it does not know yet. [onScreen]: somebody is looking at it now. */
data class ChatNow(val readCursor: Long = 0, val onScreen: Boolean = false, val muted: Boolean = false)

fun worthShowing(message: PushEvent.Message, chat: ChatNow): Boolean =
  !chat.onScreen && !chat.muted && (message.cursor == null || message.cursor > chat.readCursor)

/**
 * How long a call reported by a push may still ring, at most [maxMs]. Null: over by this phone's clock, or no usable time.
 * That clock may be wrong, so the caller then asks the hub instead of dropping the call.
 */
fun ringMs(expiresAt: Long?, now: Long, maxMs: Long): Long? = expiresAt?.let { it - now }?.takeIf { it > 0 }?.coerceAtMost(maxMs)

// ---- the one notification for all chats ----

/**
 * The chats with something new, oldest first. They share one notification: every one of them would only say "New message", and
 * a column of equal lines helps nobody. [soundedAt]: when it last made a sound.
 */
data class Waiting(val chats: List<String>, val soundedAt: Long) {
  val text: String get() = if (chats.size <= 1) "New message" else "New messages in ${chats.size} chats"
  /** The chat a tap opens; null = the list. */
  val opens: String? get() = chats.singleOrNull()
}

/** A lively chat must not ring again with every message. */
const val QUIET_MS = 60_000L

/** Adds a chat. True: make a sound. */
fun Waiting?.with(chatId: String, now: Long): Pair<Waiting, Boolean> {
  val again = this != null && chatId in chats && now - soundedAt in 0 until QUIET_MS
  return Waiting(this?.chats.orEmpty() - chatId + chatId, if (again) soundedAt else now) to !again
}

/** Null: nothing is left to show. */
fun Waiting.without(chatId: String): Waiting? = copy(chats = chats - chatId).takeIf { it.chats.isNotEmpty() }

// ---- muted chats ----

/** When the mute ends, in epoch ms. */
typealias Mutes = Map<String, Long>

const val FOREVER = Long.MAX_VALUE

/** An end this app cannot read counts as "until I turn it on": quiet is what was asked for, and it can be undone. */
fun mutesOf(list: List<MuteDto>): Mutes = list.associate { it.channelId to (if (it.until == null) FOREVER else timeOf(it.until) ?: FOREVER) }

fun Mutes.at(now: Long): Mutes = filterValues { it > now }

/** Ms until the next mute ends by itself; null when none does. */
fun Mutes.nextEnd(now: Long): Long? = values.filter { it != FOREVER && it > now }.minOrNull()?.let { it - now }

enum class MuteFor(val label: String, val ms: Long?) {
  Hour("For 1 hour", 3_600_000), Night("For 8 hours", 8 * 3_600_000), Always("Until I turn it on", null);

  fun until(now: Long): Long = ms?.let { now + it } ?: FOREVER
}

// ---- asking for the permission ----

enum class AlertsNote {
  /** Notifications work, or the note was closed. */
  None,
  /** This server cannot send any. */
  NotYet,
  /** They can work: say why and offer to turn them on. */
  TurnOn,
}

/** The note above the chat list. [closed] is remembered for each of the two, so it asks at most once. */
fun alertsNoteFor(available: Boolean, allowed: Boolean, closed: (AlertsNote) -> Boolean): AlertsNote =
  (if (!available) AlertsNote.NotYet else if (!allowed) AlertsNote.TurnOn else AlertsNote.None).takeIf { it == AlertsNote.None || !closed(it) } ?: AlertsNote.None
