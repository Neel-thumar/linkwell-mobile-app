package com.linkwell.app.sync

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.linkwell.app.AppContainer
import com.linkwell.app.Session
import com.linkwell.core.chat.ChangeCheck
import com.linkwell.core.hub.HubException
import com.linkwell.core.live.LiveEnd
import com.linkwell.core.live.LiveEnded
import com.linkwell.core.live.LiveFallback
import com.linkwell.core.live.LiveSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class SyncStatus { IDLE, OK, CONNECTING, OFFLINE }

/**
 * Talks to the hub only while the app is on screen (owner's rule for the current
 * free hosting: no background work, no wake-ups). On every start it reads the
 * hub's capabilities ([AppContainer.refreshHub]) and picks a mode, only ever one at a time:
 * - live connection (hub has `liveUpdates`): one WebSocket brings everything ([LiveSync]). When it is not offered or
 *   keeps failing ([LiveFallback]), the changes feed takes over for a while.
 * - changes feed (hub has `changes` + `changes-wait`): catch up once, then loop on
 *   `devices/me/changes?after=<cursor>&wait=25` and sync only the chats it names.
 *   A full catch-up repeats every [com.linkwell.core.hub.HubCapabilities.catchUpEveryMs].
 *   The open chat is re-read every `readTicksPollMs` only for read ticks.
 * - old hub: sync every chat every `chatListPollMs`, the open chat every `openChatPollMs`.
 */
class ForegroundSync(private val container: AppContainer) : DefaultLifecycleObserver {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var job: Job? = null
  private val _status = MutableStateFlow(SyncStatus.IDLE)
  val status: StateFlow<SyncStatus> = _status.asStateFlow()

  private val link = MutableStateFlow(Link())
  /** For the line on the home screen; changes by itself as time passes. */
  @OptIn(ExperimentalCoroutinesApi::class)
  val connection: StateFlow<Connection> = link.transformLatest { l ->
    while (true) {
      emit(connectionAt(l, now()))
      delay(nextConnectionChange(l, now()) ?: break)
    }
  }.stateIn(scope, SharingStarted.Eagerly, Connection.QUIET)

  private val _lastChecked = MutableStateFlow<Long?>(null)
  /** Epoch ms of the last time the hub told us everything new; null before the first. */
  val lastChecked: StateFlow<Long?> = _lastChecked.asStateFlow()

  /** Ask for an immediate full refresh (pull to refresh, after joining a chat). Also ends a pause after a failure. */
  private val kick = MutableStateFlow(0)
  fun refreshNow() { kick.update { it + 1 } }

  /** Result of the newest full check: the value of [kick] it started from, and whether it worked. */
  private val checks = MutableStateFlow(-1 to false)

  /** For "pull to check": true when a check finished, false when it failed or took over 20 s (it goes on by itself). */
  suspend fun refreshAndWait(): Boolean {
    val mine = kick.updateAndGet { it + 1 }
    return withTimeoutOrNull(20_000) { checks.first { it.first >= mine }.second } ?: false
  }

  private fun now() = SystemClock.elapsedRealtime()

  fun install() = ProcessLifecycleOwner.get().lifecycle.addObserver(this)

  override fun onStart(owner: LifecycleOwner) {
    container.network.start()
    fallback.reset()
    link.value = Link(tryingSince = now(), running = true)
    job?.cancel()
    job = scope.launch {
      launch { watchNetwork() }
      run()
    }
  }

  override fun onStop(owner: LifecycleOwner) {
    // Cancelling also aborts a waiting changes request (OkHttpHub calls are cancellable).
    job?.cancel(); job = null
    container.network.stop()
    _status.value = SyncStatus.IDLE
    link.value = Link()
  }

  private suspend fun watchNetwork() = coroutineScope {
    launch {
      container.network.online.collect { on -> link.update { it.copy(offlineSince = if (on) null else it.offlineSince ?: now()) } }
    }
    container.network.changes.drop(1).collect {
      container.session.value?.hub?.networkChanged()
      fallback.reset()
      moves.update { it + 1 } // the live connection stands on the old network
      refreshNow()
    }
  }

  private suspend fun run() {
    while (currentCoroutineContext().isActive) {
      val session = container.session.first { it != null } ?: continue
      if (_status.value != SyncStatus.OK) _status.value = SyncStatus.CONNECTING
      if (recovered !== session) {
        // First of all, before anything can be sent: settle what a kill left half done.
        if (runCatching { session.engine.recover() }.isSuccess) recovered = session
      }
      coroutineScope {
        launch { sendWaiting(session) }
        if (!session.caps.fromHub) {
          // Which way to ask depends on the hub: learn that first, instead of asking an unknown hub for every chat.
          guarded(session) {
            try {
              container.refreshHubOrThrow(session)
            } catch (e: HubException) {
              if (e is HubException.Network || e is HubException.RateLimited || (e is HubException.Server && (!e.fromHub || e.status in 502..504))) throw e
              // It answers, but not this question: go on the old way and ask again later.
              oldWay = true
            }
          }
        } else launch { runCatching { container.refreshHub(session) } } // known from before: do not wait for it
        if (session.caps.fromHub || oldWay) {
          oldWay = false
          launch { fetchFiles(session) }
          if (liveDue(session)) liveLoop(session) else if (session.caps.changesFeed) changesLoop(session) else pollLoop(session)
        }
        coroutineContext.cancelChildren()
      }
    }
  }

  private var oldWay = false

  /** Once per session: files that were waiting or interrupted (when auto-download allows). */
  private suspend fun fetchFiles(session: Session) {
    if (filesFetched === session) return
    _status.first { it == SyncStatus.OK }
    runCatching { for (chat in container.store.chats()) if (!chat.gone) session.engine.fetchPending(chat.id) }
      .onSuccess { filesFetched = session }
  }

  /** Sends what was written offline, as soon as the hub answers. */
  private suspend fun sendWaiting(session: Session) {
    while (true) {
      session.engine.queuedChats.first { it.isNotEmpty() }
      // A dead token stays dead until the user signs in again: do not keep asking.
      container.signedOutByHub.first { !it }
      container.network.online.first { it }
      _status.first { it == SyncStatus.OK }
      val token = session.identity.token
      try {
        session.engine.flushQueued()
      } catch (e: CancellationException) {
        throw e
      } catch (e: HubException.Unauthorized) {
        signedOut(session, token)
      } catch (e: Exception) {
        // The queue is stored; try again below.
      }
      delay(SEND_RETRY_MS)
    }
  }

  private fun current(session: Session) = container.session.value === session

  /** [token]: what the refused request used. An answer to an old one says nothing about the new one. */
  private fun signedOut(session: Session, token: String): Boolean {
    if (!current(session) || session.identity.token != token) return false
    container.signedOutByHub.value = true
    return true
  }

  /** The hub answered and told us everything asked for. */
  private fun worked() {
    _status.value = SyncStatus.OK
    link.update { it.copy(tryingSince = null, refused = false) }
    backoffMs = 0
  }

  /**
   * Runs [block]; maps failures to status and waits. False means: leave the loop (signed out).
   * [handled]: the newest value of [kick] that a long-running [block] has dealt with; a newer one ends the pause.
   */
  private suspend fun guarded(session: Session, handled: (() -> Int)? = null, block: suspend () -> Unit): Boolean {
    val token = session.identity.token
    val kickAtStart = kick.value
    val signInsAtStart = container.signIns.value
    fun seen() = handled?.invoke() ?: kickAtStart
    try {
      block()
      worked()
    } catch (e: CancellationException) {
      throw e
    } catch (e: HubException.Unauthorized) {
      val seenKick = seen()
      failed(seenKick)
      // The hub is there; only our token is dead. Nothing to ask until the user signs in again (or out).
      if (signedOut(session, token)) {
        link.update { it.copy(tryingSince = null, refused = false) }
        combine(container.signIns, container.session, kick) { n, s, k -> n != signInsAtStart || s !== session || k != seenKick }.first { it }
      }
    } catch (e: HubException.RateLimited) {
      failed(seen())
      delay(e.retryAfterSeconds.coerceAtLeast(1) * 1000)
    } catch (e: Exception) {
      if (!current(session)) return false // signed out meanwhile
      // Network or a sleeping hub: back off up to 30 s, keep the app usable offline.
      _status.value = SyncStatus.OFFLINE
      link.update { it.copy(tryingSince = it.tryingSince ?: now(), refused = isRefusal(e)) }
      val seenKick = seen()
      failed(seenKick)
      // A try that never reached the hub does not count against its limits: look again sooner.
      val first = if (e is HubException.Network && !e.requestSent) 1_500L else session.caps.openChatPollMs
      backoffMs = (backoffMs * 2).coerceIn(first, 30_000)
      withTimeoutOrNull(backoffMs) { kick.first { it != seenKick } }
    }
    return current(session)
  }

  private fun failed(seenKick: Int) { checks.value = seenKick to false }
  private fun checked(seenKick: Int) {
    checks.value = seenKick to true
    _lastChecked.value = System.currentTimeMillis()
  }

  private var backoffMs = 0L
  @Volatile private var recovered: Session? = null
  @Volatile private var filesFetched: Session? = null

  // ---- live connection (hubs with `live-events`) ----

  private val fallback = LiveFallback()
  /** Goes up when the phone changes networks. */
  private val moves = MutableStateFlow(0)
  private fun liveDue(session: Session) = session.caps.liveUpdates && fallback.usable(now())

  private suspend fun liveLoop(session: Session) {
    val live = LiveSync(session.engine, session.hub.live(), container.openChatId, { session.caps.catchUpEveryMs })
    var handled = kick.value
    while (currentCoroutineContext().isActive && liveDue(session)) {
      handled = kick.value
      val ok = guarded(session, { handled }) {
        // Comes back only when the phone changed networks (connect again at once) or signed out.
        while (current(session)) if (!connected(session, live) { handled = it }) break
      }
      if (!ok) return
    }
  }

  /** One live connection until its end, which is thrown as the hub failure it stands for. False: not offered here. */
  private suspend fun connected(session: Session, live: LiveSync, onChecked: (Int) -> Unit): Boolean {
    var since: Long? = null
    val moved = moves.value
    try {
      coroutineScope {
        val connection = launch {
          live.run(kick) { asked ->
            onChecked(asked)
            worked()
            checked(asked)
            if (since == null) since = now()
          }
        }
        launch {
          combine(moves, container.session) { m, s -> m != moved || s !== session }.first { it }
          connection.cancel()
        }
        // As long as it stands nothing is missing: the home screen counts from "last checked".
        launch { while (true) { delay(STILL_FINE_MS); if (since != null) _lastChecked.value = System.currentTimeMillis() } }
        connection.join()
        coroutineContext.cancelChildren()
      }
    } catch (e: LiveEnded) {
      // Without a network it says nothing about the live connection.
      if (container.network.online.value) fallback.ended(e.why, since?.let { now() - it } ?: 0, now())
      if (e.why == LiveEnd.Off) return false
      if (e.why == LiveEnd.SignedOut) {
        // While signing out here the hub ends the connection first: give that a moment to finish.
        delay(SIGNING_OUT_MS)
        // REST decides: it throws Unauthorized when the token is dead. If not (just renewed), connect again.
        if (current(session)) session.engine.catchUp()
      }
      throw e.asHubException()
    }
    return true
  }

  // ---- changes feed (new hubs) ----

  private suspend fun changesLoop(session: Session) = coroutineScope {
    // Hubs with `read-events` deliver read positions in the feed; older ones need the open chat re-read.
    val readTicks = if (session.caps.readEvents) null else launch { readTicksLoop(session) }
    var cursor: String? = null
    var lastCatchUp = 0L
    var seenKick = kick.value
    var caughtUp = false
    // Ends when the live connection may be tried (again); the loop outside then picks it.
    while (isActive && current(session) && !liveDue(session)) {
      val fullCheck = !caughtUp || kick.value != seenKick || now() - lastCatchUp >= session.caps.catchUpEveryMs
      val ok = guarded(session) {
        if (fullCheck) {
          val asked = kick.value
          // Saved only after every listed chat synced, so a failure retries the same span.
          cursor = session.engine.catchUp()
          seenKick = asked
          lastCatchUp = now(); caughtUp = true
          checked(asked)
          container.openChatId.value?.let { session.engine.markRead(it) }
        } else {
          val started = now()
          val check = waitForChanges(session, cursor, seenKick)
          if (check != null) {
            cursor = check.cursor
            _lastChecked.value = System.currentTimeMillis()
            val open = container.openChatId.value
            if (open != null && open in check.synced) session.engine.markRead(open)
            // The hub answers at once when it cannot hold the request (no chats, too many
            // waiting): never spin faster than the hub's minimum poll interval then.
            if (check.synced.isEmpty() && now() - started < 1_000) delay(session.caps.openChatPollMs)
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
      val open = container.openChatId.first { it != null } ?: continue
      runCatching { session.engine.sync(open); session.engine.markRead(open) }
        .onFailure { if (it is CancellationException) throw it }
      // Wakes early when another chat is opened.
      withTimeoutOrNull(session.caps.readTicksPollMs) { container.openChatId.first { it != open } }
    }
  }

  // ---- polling (old hubs) ----

  private suspend fun pollLoop(session: Session) {
    var lastFull = 0L
    var lastKick = -1
    val startedAt = now()
    while (currentCoroutineContext().isActive && current(session)) {
      val ok = guarded(session) {
        val open = container.openChatId.value
        if (lastFull == 0L || now() - lastFull >= session.caps.chatListPollMs || kick.value != lastKick) {
          val asked = kick.value
          val chats = session.engine.refreshChats()
          for (chat in chats) if (!chat.gone) session.engine.sync(chat.id)
          lastKick = asked
          lastFull = now()
          checked(asked)
        } else if (open != null) session.engine.sync(open)
        if (open != null) session.engine.markRead(open)
      }
      if (!ok) return
      // Capabilities unknown (the hub answered oddly at start): go back and ask again now and then.
      if (!session.caps.fromHub && now() - startedAt >= ASK_AGAIN_MS) return
      withTimeoutOrNull(session.caps.openChatPollMs) { kick.first { it != lastKick } }
    }
  }

  private companion object {
    const val SEND_RETRY_MS = 5_000L
    const val ASK_AGAIN_MS = 30_000L
    const val STILL_FINE_MS = 25_000L
    const val SIGNING_OUT_MS = 1_500L
  }
}
