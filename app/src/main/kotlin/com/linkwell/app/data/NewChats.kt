package com.linkwell.app.data

import android.content.Context
import com.linkwell.app.data.db.ChatRow
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * When a chat was made or joined on this phone. The list is sorted by the last message, so without this a brand-new
 * chat would stand below all others. Only chat ids and times; forgotten at sign-out.
 */
class NewChats(context: Context) {
  private val sp = context.getSharedPreferences("new_chats", Context.MODE_PRIVATE)
  private val _since = MutableStateFlow(sp.all.mapNotNull { (id, at) -> (at as? String)?.let { id to it } }.toMap())
  /** Chat id to its time, written like a message's `createdAt`. */
  val since: StateFlow<Map<String, String>> = _since.asStateFlow()

  fun add(chatId: String) {
    val at = Instant.ofEpochMilli(System.currentTimeMillis()).toString()
    sp.edit().putString(chatId, at).apply()
    _since.update { it + (chatId to at) }
  }

  fun clear() { sp.edit().clear().commit(); _since.value = emptyMap() }
}

/** The order of the query (over ones last, pinned first, then the newest), where an empty chat counts from [since]. */
internal fun inOrder(rows: List<ChatRow>, since: Map<String, String>): List<ChatRow> {
  if (since.isEmpty() || rows.none { it.lastAt == null && it.id in since }) return rows
  return rows.sortedWith(
    compareBy<ChatRow> { it.gone }.thenBy { it.pinnedAt == null }.thenByDescending { it.pinnedAt }.thenByDescending { it.lastAt ?: since[it.id].orEmpty() },
  )
}
