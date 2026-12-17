package com.linkwell.app.sync

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.linkwell.app.AppContainer
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SyncStatus { IDLE, OK, CONNECTING, OFFLINE }

/**
 * Polls the hub only while the app is on screen (owner's rule for the current
 * free hosting: no background work, no wake-ups). The open chat is checked
 * every [HubCapabilities.openChatPollMs], all chats every [HubCapabilities.chatListPollMs].
 * Future: when the hub has WebSocket delivery, start a live connection here
 * instead of the loop; when it has push, add a background receiver.
 */
class ForegroundSync(private val container: AppContainer, private val caps: HubCapabilities = HubCapabilities.CURRENT) :
  DefaultLifecycleObserver {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var job: Job? = null
  private val _status = MutableStateFlow(SyncStatus.IDLE)
  val status: StateFlow<SyncStatus> = _status.asStateFlow()

  /** Ask for an immediate full refresh (pull to refresh, after joining a chat). */
  private val kick = MutableStateFlow(0)
  fun refreshNow() { kick.value++ }

  fun install() = ProcessLifecycleOwner.get().lifecycle.addObserver(this)

  override fun onStart(owner: LifecycleOwner) {
    job?.cancel()
    job = scope.launch { loop() }
  }

  override fun onStop(owner: LifecycleOwner) {
    job?.cancel(); job = null
    _status.value = SyncStatus.IDLE
  }

  private suspend fun loop() {
    var lastFull = 0L
    var lastKick = -1
    var backoffMs = 0L
    while (scope.isActive) {
      val session = container.session.value
      if (session == null) { delay(1_000); continue }
      try {
        val now = System.currentTimeMillis()
        if (now - lastFull >= caps.chatListPollMs || kick.value != lastKick) {
          if (_status.value != SyncStatus.OK) _status.value = SyncStatus.CONNECTING
          lastKick = kick.value
          val chats = session.engine.refreshChats()
          for (chat in chats) if (!chat.gone) session.engine.sync(chat.id)
          lastFull = now
        }
        container.openChatId.value?.let { id ->
          session.engine.sync(id)
          session.engine.markRead(id)
        }
        _status.value = SyncStatus.OK
        backoffMs = 0
      } catch (e: HubException.Unauthorized) {
        container.signedOutByHub.value = true
        delay(caps.openChatPollMs)
      } catch (e: HubException.RateLimited) {
        delay(e.retryAfterSeconds * 1000)
      } catch (e: Exception) {
        // Network or a sleeping hub: back off up to 30 s, keep the app usable offline.
        _status.value = SyncStatus.OFFLINE
        backoffMs = (backoffMs * 2).coerceIn(caps.openChatPollMs, 30_000)
        delay(backoffMs)
        continue
      }
      waitForNextTick(lastKick)
    }
  }

  /** Sleeps one open-chat interval, waking early on [refreshNow]. */
  private suspend fun waitForNextTick(seenKick: Int) {
    val until = System.currentTimeMillis() + caps.openChatPollMs
    while (System.currentTimeMillis() < until && kick.value == seenKick) delay(250)
  }
}
