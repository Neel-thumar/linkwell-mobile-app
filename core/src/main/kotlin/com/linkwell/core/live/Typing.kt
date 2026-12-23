package com.linkwell.core.live

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Who is writing right now. Known only while the live connection stands. */
class TypingPeers {
  private val _chats = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
  /** Chat id to the ids of the devices writing in it; a chat where nobody writes is not in here. */
  val chats: StateFlow<Map<String, Set<String>>> = _chats.asStateFlow()
  private val timers = ConcurrentHashMap<Pair<String, String>, Job>()

  /** The hub repeats `active` every few seconds; without a repeat it ends by itself, in case the "stopped" got lost. */
  internal fun heard(scope: CoroutineScope, chatId: String, deviceId: String, active: Boolean) {
    timers.remove(chatId to deviceId)?.cancel()
    if (!active) return remove(chatId, deviceId)
    _chats.update { it + (chatId to it[chatId].orEmpty() + deviceId) }
    timers[chatId to deviceId] = scope.launch { delay(HIDE_AFTER_MS); remove(chatId, deviceId) }
  }

  internal fun clear() {
    timers.values.forEach { it.cancel() }
    timers.clear()
    _chats.value = emptyMap()
  }

  private fun remove(chatId: String, deviceId: String) = _chats.update { all ->
    val left = all[chatId].orEmpty() - deviceId
    if (left.isEmpty()) all - chatId else all + (chatId to left)
  }

  companion object { const val HIDE_AFTER_MS = 6_000L }
}

/** Turns key presses in one chat into few `typing` frames: at the first one, every 4 s while it goes on, and once at the end. One thread. */
class TypingSender(private val scope: CoroutineScope, private val send: (active: Boolean) -> Unit) {
  private var quiet: Job? = null
  private var idle: Job? = null
  private var said = false

  /** A key was pressed; [text] is what is written now. */
  fun typed(text: String) {
    if (text.isBlank()) return stopped()
    if (quiet?.isActive != true) {
      send(true)
      said = true
      quiet = scope.launch { delay(REPEAT_MS) }
    }
    idle?.cancel()
    idle = scope.launch { delay(IDLE_MS); stopped() }
  }

  /** Sent, emptied, left the chat, or paused. */
  fun stopped() {
    val was = said
    said = false
    quiet?.cancel(); quiet = null
    if (was) send(false)
    idle?.cancel(); idle = null
  }

  companion object {
    const val REPEAT_MS = 4_000L
    const val IDLE_MS = 5_000L
  }
}
