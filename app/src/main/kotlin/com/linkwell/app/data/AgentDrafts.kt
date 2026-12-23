package com.linkwell.app.data

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import java.util.concurrent.ConcurrentHashMap

/**
 * The unsent text of each AI chat, by room key; a screen that reads it is redrawn on changes. Plain preferences,
 * like the drafts and messages in the database: AI chats are not encrypted.
 */
class AgentDrafts(private val prefs: SharedPreferences) {
  private val texts = mutableStateMapOf<String, String>()
  /** Room keys are never used twice, so text given back for a removed chat can be told and dropped. */
  private val removed = ConcurrentHashMap.newKeySet<String>()

  /** Reads what is stored. Once at start, off the main thread. */
  fun load() { for ((key, text) in prefs.all) if (text is String && key !in texts) texts[key] = text }

  operator fun get(key: String): String = texts[key].orEmpty()

  /** Blank text removes the draft. */
  operator fun set(key: String, text: String) {
    if (key in removed || text == texts[key]) return
    if (text.isBlank()) {
      // Kept on screen as typed, not stored.
      if (text.isEmpty()) texts.remove(key) else texts[key] = text
      prefs.edit().remove(key).apply()
    } else {
      texts[key] = text
      prefs.edit().putString(key, text).apply()
    }
  }

  /** The chat was removed. */
  fun remove(key: String) {
    removed += key
    texts.remove(key)
    prefs.edit().remove(key).apply()
  }

  /** Sign-out. */
  fun clear() {
    removed += texts.keys
    texts.clear()
    prefs.edit().clear().commit()
  }
}
