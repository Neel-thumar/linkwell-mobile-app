package com.linkwell.core.live

import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.hub.HubException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the engine says over the live connection while there is one. */
internal interface LiveOut {
  fun read(chatId: String, cursor: Long)
  fun typing(chatId: String, active: Boolean)
}

/**
 * Keeps [engine] up to date over one WebSocket instead of the long-poll (spec: _context/live-and-push.md).
 *
 * Order on every connection: `hello`, `watch`, `subscribe` to every chat, and only then one [ChatEngine.catchUp] over
 * REST. Being subscribed first means that nothing falls between; the catch-up brings what was missed before. From then
 * on a chat is "covered" and its messages are stored as they come. A message in any other chat only triggers a sync:
 * storing moves the chat's `syncCursor`, and a gap below it would never be noticed.
 */
class LiveSync(
  private val engine: ChatEngine,
  private val connector: LiveConnector,
  /** The chat on screen: its messages are read as they come, and it is always subscribed. */
  private val openChat: StateFlow<String?>,
  /** How often to look after chats beyond [maxChats]. */
  private val slowCheckMs: () -> Long,
  private val now: () -> Long = { System.nanoTime() / 1_000_000 },
  /** The hub's limit of subscriptions per connection. */
  private val maxChats: Int = 50,
) {
  /**
   * One connection, until it ends: always throws, [LiveEnded] or what a REST call threw. Cancelling closes it at once.
   * A new number in [asks] asks for a full check; [onChecked] gets the number each finished one belongs to, first the one at the start.
   */
  suspend fun run(asks: StateFlow<Int>, onChecked: (Int) -> Unit): Nothing {
    val asked = asks.value
    val socket = connector.open()
    try {
      withTimeoutOrNull(LiveConnection.ANSWER_MS) { while (LiveFrame.parse(socket.incoming.receive()) != LiveFrame.Hello) Unit } ?: throw noAnswer()
      coroutineScope { Connected(LiveConnection(socket, now), this, onChecked).run(socket, asks, asked) }
    } finally {
      socket.close()
    }
  }

  private inner class Connected(private val hub: LiveConnection, private val scope: CoroutineScope, private val onChecked: (Int) -> Unit) : LiveOut {
    /** Chats asked for on this connection, whatever the answer. */
    private val tried = HashSet<String>()
    private val subscribed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val covered = HashSet<String>()
    /** Everything that stores messages or changes the sets above: one at a time, in the order it came. */
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private fun later(block: suspend () -> Unit) { work.trySend(block) }

    suspend fun run(socket: LiveSocket, asks: StateFlow<Int>, asked: Int): Nothing {
      engine.live = this
      try {
        later {
          if (hub.ask(LiveRequests::watch) is LiveFrame.Refused) throw LiveEnded(LiveEnd.Closed(0))
          check(asked)
        }
        scope.launch { hub.send() }
        scope.launch { for (job in work) job() }
        scope.launch { var last = asked; asks.collect { n -> if (n != last) { last = n; later { check(n) } } } }
        scope.launch { openChat.collect { id -> if (id != null) later { cover(id) } } }
        scope.launch { while (true) { delay(slowCheckMs()); later { if (chats().any { it.id !in covered }) engine.catchUp() } } }
        for (text in socket.incoming) handle(LiveFrame.parse(text))
        throw LiveEnded(LiveEnd.Lost)
      } finally {
        if (engine.live === this) engine.live = null
        engine.typing.clear()
        socket.close() // before anything else that is still running here has ended
      }
    }

    // Nothing in here may wait for the hub: a ringing call must not stand behind a slow request.
    private suspend fun handle(f: LiveFrame) {
      when (f) {
        is LiveFrame.Answer -> { if (f is LiveFrame.ReadSaved) engine.readSaved(f.channelId, f.cursor); hub.answered(f) }
        is LiveFrame.Message -> {
          f.message?.let { engine.typing.heard(scope, f.channelId, it.senderDeviceId, active = false) }
          later { store(f) }
        }
        is LiveFrame.Read -> engine.readByOther(f.channelId, f.deviceId, f.cursor)
        is LiveFrame.Presence -> if (!engine.presenceChanged(f.deviceId, f.online, f.at)) scope.launch { engine.refreshPeers() }
        is LiveFrame.Typing -> engine.typing.heard(scope, f.channelId, f.deviceId, f.active)
        is LiveFrame.Call -> engine.callChanged(f.event, f.call)
        LiveFrame.ChannelsChanged -> later { tried.retainAll(subscribed); check(null) }
        is LiveFrame.SubscriptionEnded -> later { forget(f.channelId); engine.refreshChats() }
        LiveFrame.Hello, LiveFrame.Unknown -> Unit
      }
    }

    private suspend fun store(f: LiveFrame.Message) {
      val id = f.channelId
      if (f.message == null || id !in covered || !engine.receive(f.message)) {
        try {
          engine.sync(id)
          if (id in subscribed) covered += id
        } catch (e: HubException.NotFound) {
          engine.refreshChats() // no access any more
        } catch (e: HubException.Forbidden) {
          engine.refreshChats()
        }
      }
      if (openChat.value == id) engine.markRead(id)
    }

    /**
     * The full check: subscribes to chats that are not yet (the first check may bring new ones), then catches up over
     * REST. In steps, so that somebody with many chats does not wait for the hub's frame limit before seeing anything new.
     */
    private suspend fun check(asked: Int?) {
      var first = true
      while (true) {
        val next = chats().map { it.id }.filter { it !in tried }.take(minOf(STEP, maxChats - subscribed.size))
        if (next.isEmpty() && !first) return
        subscribe(next)
        val before = subscribed.toSet()
        engine.catchUp()
        covered += before
        if (first) {
          asked?.let(onChecked)
          openChat.value?.let { engine.markRead(it) }
        }
        first = false
      }
    }

    /** The opened chat gets the place of the quietest one when all are taken. */
    private suspend fun cover(id: String) {
      val all = chats()
      if (id in tried || all.none { it.id == id }) return
      if (subscribed.size >= maxChats) {
        val quietest = all.lastOrNull { it.id in subscribed && it.id != id }?.id ?: subscribed.first()
        hub.ask { LiveRequests.unsubscribe(it, quietest) }
        forget(quietest)
      }
      subscribe(listOf(id))
      engine.sync(id)
      if (id in subscribed) covered += id
      if (openChat.value == id) engine.markRead(id)
    }

    private suspend fun subscribe(ids: List<String>) = coroutineScope {
      tried += ids
      // A refused chat is looked after by the slow check, or is gone with the next chat list.
      subscribed += ids.map { id -> async { id.takeIf { hub.ask { r -> LiveRequests.subscribe(r, id) } !is LiveFrame.Refused } } }.awaitAll().filterNotNull()
    }

    private fun forget(id: String) { subscribed -= id; covered -= id; tried -= id }

    /** The open chat, chats never read yet, then the newest. */
    private suspend fun chats(): List<Chat> {
      val open = openChat.value
      return engine.liveChats().sortedByDescending { if (it.id == open) Long.MAX_VALUE else it.syncCursor?.toLongOrNull() ?: (Long.MAX_VALUE - 1) }
    }

    override fun read(chatId: String, cursor: Long) = hub.tell { LiveRequests.read(it, chatId, cursor) }
    override fun typing(chatId: String, active: Boolean) { if (chatId in subscribed) hub.tell { LiveRequests.typing(it, chatId, active) } }
  }

  private companion object {
    /** Fits into the hub's burst together with `watch` and a few reads. */
    const val STEP = 25
  }
}
