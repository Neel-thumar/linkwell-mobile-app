package com.linkwell.app.calls

import android.content.SharedPreferences
import androidx.core.content.edit

/** The call that rings right now, kept over the end of the process: ids only. Gone once it was answered, declined or noted as missed. */
class RungCall(private val sp: SharedPreferences) {
  fun note(callId: String, chatId: String, video: Boolean) = sp.edit(commit = true) { putString("call", callId); putString("chat", chatId); putString("video", if (video) "1" else null) }

  /** The chat and whether it was a video call; only once, and only for this call. */
  @Synchronized
  fun take(callId: String): Pair<String, Boolean>? {
    if (sp.getString("call", null) != callId) return null
    val found = sp.getString("chat", null)?.let { it to (sp.getString("video", null) != null) }
    clear(callId)
    return found
  }

  @Synchronized
  fun clear(callId: String) { if (sp.getString("call", null) == callId) sp.edit(commit = true) { clear() } }
}
