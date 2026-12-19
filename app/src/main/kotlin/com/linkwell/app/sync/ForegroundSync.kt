package com.linkwell.app.sync

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.linkwell.app.AppContainer
import com.linkwell.app.Session
import com.linkwell.core.chat.ChangeCheck
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SyncStatus { IDLE, OK, CONNECTING, OFFLINE }

/**
 * Talks to the hub only while the app is on screen (owner's rule for the current
 * free hosting: no background work, no wake-ups). On every start it reads the
 * hub's capabilities ([AppContainer.refreshHub]) and picks a mode:
 * - changes feed (hub has `changes` + `changes-wait`): catch up once, then loop on
 *   `devices/me/changes?after=<cursor>&wait=25` and sync only the chats it names.
 *   A full catch-up repeats every [com.linkwell.core.hub.HubCapabilities.catchUpEveryMs].
 *   The open chat is re-read every `readTicksPollMs` only for read ticks.
 * - old hub: sync every chat every `chatListPollMs`, the open chat every `openChatPollMs`.
 * Future: WebSocket delivery would replace the feed loop here; push would add a background receiver.
 */
class ForegroundSync(private val container: AppContainer) : DefaultLifecycleObserver {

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
    job = scope.launch { run() }
  }

  override fun onStop(owner: LifecycleOwner) {
    // Cancelling also aborts a waiting changes request (OkHttpHub calls are cancellable).
    job?.cancel(); job = null
    _status.value = SyncStatus.IDLE
  }

  private suspend fun run() {
    while (scope.isActive) {
      val session = container.session.value
      if (session == null) { delay(1_000); continue }
      if (_status.value != SyncStatus.OK) _status.value = SyncStatus.CONNECTING
      container.refreshHub(session)
      if (recovered !== session) {
        recovered = session
        // Files interrupted by a kill restart; waiting ones are fetched (when auto-download allows).
        scope.launch {
          runCatching {
            session.engine.recoverFiles()
            for (chat in container.store.chats()) if (!chat.gone) session.engine.fetchPending(chat.id)
          }
        }
      }
      if (session.caps.changesFeed) changesLoop(session) else pollLoop(session)
    }
  }

  private fun current(session: Session) = container.session.value === session

  /** Runs [block]; maps failures to status and waits. False means: leave the loop (signed out). */
  private suspend fun guarded(session: Session, block: suspend () -> Unit): Boolean {
    try {
      block()
      _status.value = SyncStatus.OK
      backoffMs = 0
    } catch (e: CancellationException) {
      throw e
    } catch (e: HubException.Unauthorized) {
      container.signedOutByHub.value = true
      delay(session.caps.openChatPollMs)
    } catch (e: HubException.RateLimited) {
      delay(e.retryAfterSeconds * 1000)
    } catch (e: Exception) {
      // Network or a sleeping hub: back off up to 30 s, keep the app usable offline.
      _status.value = SyncStatus.OFFLINE
      backoffMs = (backoffMs * 2).coerceIn(session.caps.openChatPollMs, 30_000)
      delay(backoffMs)
    }
    return current(session)
  }

  private var backoffMs = 0L
  @Volatile private var recovered: Session? = null

  // ---- changes feed (new hubs) ----

  private suspend fun changesLoop(session: Session) = coroutineScope {
    // Hubs with `read-events` deliver read positions in the feed; older ones need the open chat re-read.
    val readTicks = if (session.caps.readEvents) null else launch { readTicksLoop(session) }
    var cursor: String? = null
    var lastCatchUp = 0L
    var seenKick = kick.value
    var caughtUp = false
    while (isActive && current(session)) {
      val fullCheck = !caughtUp || kick.value != seenKick ||
        System.currentTimeMillis() - lastCatchUp >= session.caps.catchUpEveryMs
      val ok = guarded(session) {
        if (fullCheck) {
          seenKick = kick.value
          // Saved only after every listed chat synced, so a failure retries the same span.
          cursor = session.engine.catchUp()
          lastCatchUp = System.currentTimeMillis(); caughtUp = true
          markOpenChatRead(session)
        } else {
          val started = System.currentTimeMillis()
          val check = waitForChanges(session, cursor, seenKick)
          if (check != null) {
            cursor = check.cursor
            val open = container.openChatId.value
            if (open != null && open in check.synced) session.engine.markRead(open)
            // The hub answers at once when it cannot hold the request (no chats, too many
            // waiting): never spin faster than the hub's minimum poll interval then.
            if (check.synced.isEmpty() && System.currentTimeMillis() - started < 1_000) delay(session.caps.openChatPollMs)
          }
        }
      }
      if (!ok) break
    }
    readTicks?.cancel()
  }

  /** One long-poll; returns null if [refreshNow] interrupted it (the next turn does a full check). */
  private suspend fun waitForChanges(session: Session, cursor: String?, seenKick: Int): ChangeCheck? = coroutineScope {
    val poll = async { session.engine.awaitChanges(cursor, session.caps.changesWaitSeconds) }
    val watch = launch { kick.first { it != seenKick }; poll.cancel() }
    try {
      poll.await()
    } catch (e: CancellationException) {
      if (!isActive) throw e
      null
    } finally {
      watch.cancel()
    }
  }

  /** Hubs without `read-events`: the open chat is re-read now and then for ✓✓. */
  private suspend fun readTicksLoop(session: Session) {
    while (current(session)) {
      val open = container.openChatId.value
      if (open != null) {
        runCatching { session.engine.sync(open); session.engine.markRead(open) }
          .onFailure { if (it is CancellationException) throw it }
        // Wake early when another chat is opened.
        val until = System.currentTimeMillis() + session.caps.readTicksPollMs
        while (System.currentTimeMillis() < until && container.openChatId.value == open) delay(250)
      } else {
        container.openChatId.first { it != null }
      }
    }
  }

  private suspend fun markOpenChatRead(session: Session) {
    container.openChatId.value?.let { session.engine.sync(it); session.engine.markRead(it) }
  }

  // ---- polling (old hubs) ----

  private suspend fun pollLoop(session: Session) {
    var lastFull = 0L
    var lastKick = -1
    val startedAt = System.currentTimeMillis()
    while (scope.isActive && current(session)) {
      val ok = guarded(session) {
        val now = System.currentTimeMillis()
        if (now - lastFull >= session.caps.chatListPollMs || kick.value != lastKick) {
          lastKick = kick.value
          val chats = session.engine.refreshChats()
          for (chat in chats) if (!chat.gone) session.engine.sync(chat.id)
          lastFull = now
        }
        markOpenChatRead(session)
      }
      if (!ok) return
      // Capabilities unknown (hub unreachable at start): go back and ask again now and then.
      if (!session.caps.fromHub && System.currentTimeMillis() - startedAt >= session.caps.catchUpEveryMs) return
      waitForNextTick(session, lastKick)
    }
  }

  /** Sleeps one open-chat interval, waking early on [refreshNow]. */
  private suspend fun waitForNextTick(session: Session, seenKick: Int) {
    val until = System.currentTimeMillis() + session.caps.openChatPollMs
    while (System.currentTimeMillis() < until && kick.value == seenKick) delay(250)
  }
}
