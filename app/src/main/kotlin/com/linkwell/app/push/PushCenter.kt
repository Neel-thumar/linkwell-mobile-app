package com.linkwell.app.push

import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import com.linkwell.app.AppContainer
import com.linkwell.app.AppScreen
import com.linkwell.app.Session
import com.linkwell.app.calls.CallController
import com.linkwell.app.ui.lock.AppLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Push for the app: keeps the hub's record of this phone right, turns pushes into notifications and calls, and holds the muted
 * chats. Off (and [available] false) without the Firebase values or on hubs without `push`. The decisions are in PushRules.kt.
 */
class PushCenter(
  context: Context, private val container: AppContainer, private val calls: CallController, private val screen: AppScreen, private val lock: AppLock,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val manager = context.getSystemService(NotificationManager::class.java)
  private val notices = MessageNotices(context, manager)
  private val tokens = FirebaseSource.start(context)?.let { PushTokens(it, SavedPushMemory(context.getSharedPreferences("push", Context.MODE_PRIVATE))) }
  private val saved = SavedMutes(context.getSharedPreferences("mutes", Context.MODE_PRIVATE))

  private val _available = MutableStateFlow(false)
  /** This build and this server can send notifications. */
  val available: StateFlow<Boolean> = _available.asStateFlow()

  private val _allowed = MutableStateFlow(manager.areNotificationsEnabled())
  /** Android shows LinkWell's notifications. Read again whenever the app comes to the screen, and by [look]. */
  val allowed: StateFlow<Boolean> = _allowed.asStateFlow()

  /** The chats muted now; timed ones leave by themselves. */
  val mutes: StateFlow<Mutes> get() = saved.now

  private val again = MutableStateFlow(0)

  fun install() {
    if (tokens == null) return
    scope.launch { saved.run() }
    scope.launch {
      merge(container.session, container.signIns, container.signedOutByHub, container.capsRead, screen.visible, again).collectLatest { settle(tokens) }
    }
    scope.launch {
      combine(container.openChatId, screen.visible, lock.locked) { open, visible, locked -> open.takeIf { visible && !locked } }.collect { it?.let(notices::read) }
    }
  }

  /** What the hub was last told about. */
  private data class Settled(val who: String, val signIns: Int, val allowed: Boolean, val again: Int)
  private var settled: Settled? = null
  private var settledAt = 0L

  private suspend fun settle(tokens: PushTokens) {
    val s = container.session.value
    _available.value = s?.caps?.push == true
    if (s == null || container.signedOutByHub.value) {
      // A sign-in that cannot be read right now is not over.
      if (s == null && container.unreadableSignIn.value != null) return
      if (s == null) saved.set(emptyMap())
      notices.clear()
      settled = null
      tokens.end()
      retrying { tokens.finishDrop() }
      return
    }
    look()
    if (!s.caps.push) return
    val want = Settled(who(s), container.signIns.value, _allowed.value, again.value)
    if (want == settled && SystemClock.elapsedRealtime() - settledAt < LOOK_AGAIN_MS) return
    retrying {
      try {
        val status = tokens.settle(want.who, s.hub, want.allowed) { container.session.value === s && !container.signedOutByHub.value }
        if (container.session.value === s) saved.set(mutesOf(status.mutes))
        settled = want; settledAt = SystemClock.elapsedRealtime()
        true
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        false
      }
    }
  }

  /** While the app is on screen; after that the next start goes on. */
  private suspend fun retrying(work: suspend () -> Boolean) {
    var wait = 15_000L
    while (!work() && screen.visible.value) { delay(wait); wait = (wait * 2).coerceAtMost(10 * 60_000L) }
  }

  private fun who(s: Session) = "${s.identity.server}|${s.identity.deviceId}"

  /** Asks Android again whether notifications are allowed, for example after its question or its settings page. */
  fun look() {
    val now = manager.areNotificationsEnabled()
    if (_allowed.value != now) { _allowed.value = now; again.update { it + 1 } }
  }

  fun newToken() = again.update { it + 1 }

  suspend fun received(event: PushEvent) {
    val s = withContext(Dispatchers.IO) { container.session.value }
    if (s == null || container.signedOutByHub.value) {
      // Nobody is signed in: this token should be gone. The internet works right now, so try again.
      if (container.unreadableSignIn.value == null) tokens?.run { end(); finishDrop() }
      return
    }
    // For the account that was here before: drop its token now, the internet works.
    if (tokens?.belongsTo(who(s)) != true) { tokens?.finishDrop(); return }
    when (event) {
      is PushEvent.Message -> {
        // Switched off in Android's settings while the app was closed: let the hub know that nothing arrives here.
        if (!manager.areNotificationsEnabled()) { look(); return }
        val now = ChatNow(container.store.chat(event.chatId)?.readCursor ?: 0, onScreen(event.chatId), event.chatId in saved.now.value.at(System.currentTimeMillis()))
        if (worthShowing(event, now)) notices.show(event.chatId)
      }
      is PushEvent.Call -> calls.pushed(event)
      is PushEvent.CallEnded -> calls.pushedEnd(event.callId)
      PushEvent.Test -> notices.test()
    }
  }

  private fun onScreen(chatId: String) = screen.visible.value && !lock.locked.value && container.openChatId.value == chatId

  fun missedCall(chatId: String) { if (manager.areNotificationsEnabled()) notices.missedCall(chatId) }

  /** The chat was read without opening it. */
  fun read(chatId: String) = notices.read(chatId)

  /** Throws a HubException when the hub cannot be told; then nothing changed. */
  suspend fun mute(chatId: String, how: MuteFor) {
    val until = how.until(System.currentTimeMillis())
    hub().mute(chatId, if (until == FOREVER) null else java.time.Instant.ofEpochMilli(until).toString())
    saved.set(saved.now.value + (chatId to until))
  }

  suspend fun unmute(chatId: String) {
    hub().unmute(chatId)
    saved.set(saved.now.value - chatId)
  }

  /** True: the hub handed a test to Google. */
  suspend fun test(): Boolean {
    val result = hub().testPush().result
    // The hub has forgotten a token that Google calls dead: get a new one there.
    if (result == "gone") newToken()
    return result == "sent"
  }

  private fun hub() = container.session.value?.hub ?: throw com.linkwell.core.hub.HubException.Unauthorized("Not signed in")

  private companion object { const val LOOK_AGAIN_MS = 6 * 3_600_000L }
}
