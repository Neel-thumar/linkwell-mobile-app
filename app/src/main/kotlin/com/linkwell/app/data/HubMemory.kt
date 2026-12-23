package com.linkwell.app.data

import android.content.SharedPreferences
import com.linkwell.core.hub.CapabilitiesResponse
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubJson

/**
 * What each hub said last in `/capabilities`, so a start without internet (or while the hub wakes up)
 * still knows that it can share files. Public information, kept on sign-out.
 */
class HubMemory(private val prefs: SharedPreferences) {
  fun capabilities(server: String): HubCapabilities? = prefs.getString(server, null)?.let { text ->
    runCatching { HubCapabilities.from(HubJson.decodeFromString<CapabilitiesResponse>(text)) }.getOrNull()
  }

  /** Null: the hub has no `/capabilities`. */
  fun remember(server: String, answer: CapabilitiesResponse?) {
    val text = answer?.let { HubJson.encodeToString(it) }
    if (prefs.getString(server, null) == text) return
    prefs.edit().apply { if (text == null) remove(server) else putString(server, text) }.apply()
  }
}
