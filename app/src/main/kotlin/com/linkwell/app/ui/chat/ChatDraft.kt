package com.linkwell.app.ui.chat

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.withTransaction
import com.linkwell.app.AppContainer
import com.linkwell.app.Session
import com.linkwell.app.data.db.toModel
import com.linkwell.app.data.db.AppDatabase
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.AppScope
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The message being answered. */
@Immutable
data class ReplyTo(val localId: String, val serverId: String, val name: String, val text: String)

/** An edit in progress. [original]: the text as it was. */
@Immutable
data class EditOf(val localId: String, val original: String, val text: String, val saving: Boolean = false)

/**
 * What is being written in one chat. Lives as long as the app's process, so rotating or leaving the chat loses nothing; [text]
 * is also stored on the phone within a moment. The chat and the send preview share it: a caption is the draft.
 * Change it only on the main thread.
 */
@Stable
class ChatDraft internal constructor(private val db: AppDatabase, private val chatId: String) {
  var text by mutableStateOf("")
    private set
  var reply by mutableStateOf<ReplyTo?>(null)
  var edit by mutableStateOf<EditOf?>(null)

  private val dao = db.chats()
  /** What is stored, as far as we know. Null: not read yet. Guarded by [writes]. */
  private var stored: String? = null
  private val writes = Mutex()
  private var timer: Job? = null

  fun type(value: String) {
    if (value == text) return
    text = value
    timer?.cancel()
    timer = AppScope.launch { delay(SAVE_AFTER_MS); save() }
  }

  /** Stores at once: the chat leaves the screen, or the app goes to the background. */
  fun flush() {
    timer?.cancel()
    AppScope.launch { save() }
  }

  // Not to be cut off by the next key press: written but not remembered in [stored], it would look like text from elsewhere
  // and bring back what was just sent or deleted.
  private suspend fun save() = withContext(NonCancellable) { writes.withLock { saveNow() } }

  private suspend fun saveNow() {
    // Not read yet: take in what is there first, or this would overwrite it.
    if (stored == null) adopt()
    val now = text.ifBlank { "" }
    if (now == stored) return
    db.withTransaction {
      // After signing out there is no chat any more, and its draft must not come back.
      if (dao.chat(chatId) != null) dao.updatePrefs(chatId) { it.copy(draft = now.ifEmpty { null }) }
    }
    stored = now
  }

  /** Follows the stored draft: the first read, and text that sharing or forwarding puts there. Runs while the chat is on screen. */
  suspend fun follow() {
    dao.prefsFlow(chatId).map { it?.draft }.distinctUntilChanged().collect {
      val more = writes.withLock { adopt() }
      if (more) flush()
    }
  }

  /** Every write of ours happens under [writes], so anything else in the database came from outside. True when it needs saving. */
  private suspend fun adopt(): Boolean {
    val found = dao.prefs(chatId)?.draft.orEmpty()
    if (found == stored) return false
    // First read after a start: the app may have ended between sending and forgetting the draft.
    val sent = stored == null && found.isNotBlank() && wasSent(found, dao.messagesFrom(chatId, dao.cursorBack(chatId, Long.MAX_VALUE, 30) ?: 0).first().map { it.toModel() })
    return withContext(Dispatchers.Main) {
      text = mergeDrafts(text, if (sent) "" else found)
      stored = found
      text.ifBlank { "" } != found
    }
  }

  private companion object { const val SAVE_AFTER_MS = 300L }
}

/** [draft] is my newest message in [messages] (oldest first): it left already, so it must not wait to be sent twice. */
internal fun wasSent(draft: String, messages: List<ChatMessage>): Boolean = messages.lastOrNull { it.mine && it.content == Content.TEXT && !it.deleted }?.body?.trim() == draft.trim()

/** [typed] is on screen, [found] came from elsewhere: keep both, unless one already holds the other. */
internal fun mergeDrafts(typed: String, found: String): String = when {
  typed.isBlank() || found.startsWith(typed) || found.endsWith(typed) -> found
  found.isBlank() || typed.startsWith(found) || typed.endsWith(found) -> typed
  else -> typed + "\n" + found
}

/** Puts [text] into the composer of [chatId], unless something is written there already. Never sends it. */
internal suspend fun suggestDraft(container: AppContainer, session: Session, chatId: String, text: String) {
  if (withContext(Dispatchers.Main) { Drafts.of(container, session, chatId).text }.isBlank()) {
    container.db.chats().updatePrefs(chatId) { if (it.draft.isNullOrBlank()) it.copy(draft = text) else it }
  }
}

/** The drafts of this process, for the signed-in session only. */
internal object Drafts {
  private var owner: Session? = null
  private val drafts = HashMap<String, ChatDraft>()

  /** Main thread. */
  fun of(container: AppContainer, session: Session, chatId: String): ChatDraft {
    if (owner !== session) { drafts.clear(); owner = session }
    return drafts.getOrPut(chatId) { ChatDraft(container.db, chatId) }
  }
}
