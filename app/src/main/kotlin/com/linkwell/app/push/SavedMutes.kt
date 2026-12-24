package com.linkwell.app.push

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

/** The muted chats as the hub last told them, so that the list shows them before it answers. The hub's own list decides. */
class SavedMutes(private val sp: SharedPreferences) {
  private val _now = MutableStateFlow(sp.all.mapNotNull { (id, until) -> (until as? Long)?.let { id to it } }.toMap().at(System.currentTimeMillis()))
  val now: StateFlow<Mutes> = _now.asStateFlow()

  fun set(mutes: Mutes) {
    val left = mutes.at(System.currentTimeMillis())
    if (left == _now.value) return
    sp.edit { clear(); left.forEach { (id, until) -> putLong(id, until) } }
    _now.value = left
  }

  /** Lets timed mutes end by themselves. */
  suspend fun run(): Unit = _now.collectLatest { all ->
    while (true) {
      delay(all.nextEnd(System.currentTimeMillis()) ?: break)
      set(all.at(System.currentTimeMillis()))
    }
  }
}
