package com.linkwell.core.chat

import com.linkwell.core.control.ControlCodec
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.crypto.FileCrypto
import com.linkwell.core.hub.ChangesResponse
import com.linkwell.core.hub.FileTransfer
import com.linkwell.core.protocol.FileInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.linkwell.core.hub.ReadsDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.linkwell.core.hub.DeviceApi
import com.linkwell.core.hub.IncomingCallDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.MessageDto
import com.linkwell.core.hub.MessageListResponse
import com.linkwell.core.crypto.KeyRing
import com.linkwell.core.protocol.Decoded
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Who this phone is on the hub. */
data class Me(val deviceId: String, val displayName: String)

/** Another device in my chats, with what the hub knows about it (feature `presence`). */
data class Peer(
  val deviceId: String,
  val name: String,
  val chatIds: Set<String>,
  val online: Boolean,
  /** ISO time, or null if never seen. */
  val lastSeenAt: String?,
  /** Null = no profile photo. */
  val avatarVersion: String?,
)

/** All peers at one moment. */
data class Peers(val version: String? = null, val list: List<Peer> = emptyList()) {
  // Asked for every row of the chat list on every draw: looked up, not searched.
  private val chats: Map<String, List<Peer>> by lazy {
    val m = HashMap<String, MutableList<Peer>>()
    for (p in list) for (c in p.chatIds) m.getOrPut(c) { mutableListOf() } += p
    m
  }
  private val devices: Map<String, Peer> by lazy { list.asReversed().associateBy { it.deviceId } }

  /** Peers in [chatId]. */
  fun inChat(chatId: String): List<Peer> = chats[chatId].orEmpty()
  fun byDevice(deviceId: String): Peer? = devices[deviceId]
}

/** Who is in a chat besides me, seen while its code is on screen. [newest] is set only when someone just joined. */
data class JoinWatch(val joined: List<String>, val newest: String? = null)

/** One answer of the hub's change feed: the cursor to wait after next, and the chats that were synced. */
data class ChangeCheck(val cursor: String?, val synced: List<String>)

/**
 * Fetches and sends messages with the device token, following the hub's sync
 * recipe (/llms.txt "Sync recipe"): first load newest 100, then only `after=`
 * the highest stored cursor, always with peek=true; [markRead] tells the hub
 * separately. One lock per chat keeps send and sync from racing.
 *
 * Driven by the app's ForegroundSync: on hubs with `changes`, [catchUp] and
 * [awaitChanges] tell which chats to [sync]; on older hubs it syncs every chat
 * on a timer. Per-chat `syncCursor` is always the source of truth; the feed's
 * global cursor is only a hint of where to wait next.
 */
class ChatEngine(
  private val api: DeviceApi,
  private val store: ChatStore,
  private val keys: ChatKeys,
  private val me: () -> Me,
  private val capsOf: () -> HubCapabilities = { HubCapabilities.CURRENT },
  /** Where received and sent files live on this phone (null: no file support, e.g. in tests). */
  private val media: MediaStore? = null,
  /** Moves file bytes to and from the hub's object storage. */
  private val transfer: FileTransfer? = null,
  /** Which received files to download as soon as they arrive (the rest wait for a tap). */
  private val autoFetch: (Attachment) -> Boolean = { false },
  private val fetchScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
  /** False when the phone knows it has no internet: messages are then queued without trying. */
  private val online: () -> Boolean = { true },
) {
  constructor(api: DeviceApi, store: ChatStore, keys: ChatKeys, me: () -> Me, caps: HubCapabilities) :
    this(api, store, keys, me, { caps })

  private val caps get() = capsOf()
  private val applier = MessageApplier(store, media)
  private val locks = ConcurrentHashMap<String, Mutex>()
  private fun lock(chatId: String) = locks.getOrPut(chatId) { Mutex() }

  /** Device names already saved, so an unchanged page writes none. */
  private val knownNames = ConcurrentHashMap<String, String>()
  /** Public key id per chat as the hub last listed it (feature `key-id`). */
  private val hubKeyIds = ConcurrentHashMap<String, String>()

  /** Chat ids the change feed reported last; a difference means the chat list changed. */
  @Volatile private var feedChatIds: Set<String>? = null

  /** Read-events cursor (feature `read-events`); null until the first answer. Not persisted: a restart asks for a fresh one. */
  @Volatile private var readsCursor: String? = null

  private val _peers = MutableStateFlow(Peers())
  /** Who is online, last seen and photo versions of the people I chat with (feature `presence`). */
  val peers: StateFlow<Peers> = _peers.asStateFlow()

  /**
   * Full check (app open/resume, and every few minutes): asks the change feed WITHOUT
   * `after` and syncs every chat whose newest message is past its local syncCursor.
   * This also catches messages committed out of cursor order, which a feed loop
   * that only waits `after` the global cursor can step over. Returns the cursor to wait after.
   */
  suspend fun catchUp(): String? {
    val r = fetchChanges(null, 0)
    feedChatIds = null // always refresh the list on a full check
    applyChanges(r)
    if (caps.presence && _peers.value.version == null) refreshPeers()
    return r.cursor
  }

  /** One changes request with the read-events cursor and presence version the hub supports. */
  private suspend fun fetchChanges(after: String?, waitSeconds: Int): ChangesResponse = api.changes(
    after, waitSeconds,
    readsAfter = if (caps.readEvents) readsCursor.orEmpty() else null,
    peersVersion = if (caps.presence) _peers.value.version else null,
    calls = caps.calls,
  )

  /**
   * Waits (up to [waitSeconds]) for messages after the global [after] cursor and syncs
   * the chats that got some. The caller stores the returned cursor only after this
   * returns, so a failed sync is retried next time.
   */
  suspend fun awaitChanges(after: String?, waitSeconds: Int): ChangeCheck {
    val r = fetchChanges(after, waitSeconds)
    return ChangeCheck(r.cursor ?: after, applyChanges(r))
  }

  private val _incomingCall = MutableStateFlow<IncomingCallDto?>(null)
  /** A call ringing this phone, as the last changes answer said (null: none). Only set on hubs with `calls`. */
  val incomingCall: StateFlow<IncomingCallDto?> = _incomingCall.asStateFlow()

  private suspend fun applyChanges(r: ChangesResponse): List<String> {
    if (caps.calls) _incomingCall.value = r.incomingCall
    applyReads(r.reads)
    if (caps.presence && r.peersVersion != null && r.peersVersion != _peers.value.version) refreshPeers()
    val ids = r.channelIds.toSet()
    if (ids != feedChatIds) {
      refreshChats()
      feedChatIds = ids
    }
    val synced = mutableListOf<String>()
    for (change in r.channels) {
      val chat = store.chat(change.channelId) ?: continue
      if (chat.gone) continue
      val local = chat.syncCursor?.toLongOrNull()
      val latest = change.latestCursor.toLongOrNull() ?: continue
      if (local != null && latest <= local) continue
      sync(chat.id)
      synced += chat.id
    }
    return synced
  }

  /** Reads, changes and saves a chat row in one step; writes nothing when nothing changed. */
  private suspend fun updateChat(chatId: String, change: (Chat) -> Chat) = store.batch {
    val now = store.chat(chatId) ?: return@batch
    val next = change(now)
    if (next != now) store.upsertChat(next)
  }

  /**
   * Moves "read by others" ticks forward from the feed's read events. Our own moves are not
   * listed. While `more`, asks again at once (reads only; nothing else is waited for).
   */
  private suspend fun applyReads(first: ReadsDto?) {
    var reads = first ?: return
    var rounds = 0
    while (true) {
      for (e in reads.events) {
        if (e.deviceId == me().deviceId) continue
        val cursor = e.latestReadCursor.toLongOrNull() ?: continue
        updateChat(e.channelId) { if (cursor > it.othersReadCursor) it.copy(othersReadCursor = cursor) else it }
      }
      readsCursor = reads.cursor ?: readsCursor
      if (!reads.more || ++rounds >= 20) return
      reads = api.changes(null, 0, readsAfter = readsCursor.orEmpty()).reads ?: return
    }
  }

  /** Reloads who is online and their photo versions. Failures keep the old picture. */
  suspend fun refreshPeers() {
    val r = runCatching { api.peers() }.getOrNull() ?: return
    val mine = me().deviceId
    _peers.value = Peers(
      r.version,
      r.peers.filter { it.deviceId != mine }.map { Peer(it.deviceId, it.name, it.channelIds.toSet(), it.online, it.lastSeenAt, it.avatarVersion) },
    )
  }

  /** Refreshes the chat list from the hub. Chats no longer listed are marked gone. */
  suspend fun refreshChats(): List<Chat> {
    val session = api.session()
    val listed = session.channels.associateBy { it.id }
    val waiting = mutableListOf<Chat>()
    store.batch {
      val known = store.chats().associateBy { it.id }
      for (ch in session.channels) {
        val old = known[ch.id]
        val direct = ch.name.startsWith(Chat.DIRECT_PREFIX)
        // Direct chats are named "Direct · <creator> #tag": right for the person who joined,
        // but the creator must learn the other member's name (see resolveDirectTitle).
        val title = when {
          !direct -> old?.sharedName ?: ch.name
          old != null && old.title != me().displayName && old.title != old.name -> old.title
          else -> Chat.directCreator(ch.name)
        }
        val updated = (old ?: Chat(ch.id, ch.type, ch.name, ch.encrypted)).copy(
          type = ch.type, name = ch.name, encrypted = ch.encrypted, readOnly = ch.readOnly == true,
          direct = direct, gone = false, title = title,
        )
        if (updated != old) store.upsertChat(updated)
        if (direct && title == me().displayName) waiting += updated
      }
      for (old in known.values) if (old.id !in listed && !old.gone) store.upsertChat(old.copy(gone = true))
    }
    for (ch in session.channels) if (ch.keyId != null) hubKeyIds[ch.id] = ch.keyId else hubKeyIds.remove(ch.id)
    for (chat in waiting) runCatching { refreshDirectTitle(chat) }
    return store.chats()
  }

  /** True while a direct chat still shows my own name: I created it and nobody else is known yet. */
  fun waitingForOther(chat: Chat): Boolean = chat.direct && chat.title == me().displayName

  /** A direct chat is titled with the other member's name. */
  suspend fun refreshDirectTitle(chat: Chat) {
    val mine = me().displayName
    val other = api.members(chat.id).firstOrNull { it.username != mine } ?: return
    updateChat(chat.id) { it.copy(title = other.username) }
  }

  /**
   * The creator of a direct chat sees their own name until they learn who joined. The
   * chat list does not change when the other person joins, so check on every sync:
   * first the name on their messages (free), else the hub's member list.
   */
  private suspend fun resolveDirectTitle(chatId: String, gotMessages: Boolean) {
    val chat = store.chat(chatId) ?: return
    if (!waitingForOther(chat)) return
    val fromMessage = store.otherSenderName(chatId)
    if (fromMessage != null && fromMessage != me().displayName) {
      updateChat(chatId) { it.copy(title = fromMessage) }
      return
    }
    // Members call only when something happened (new messages) or on the first sync, to stay cheap.
    if (gotMessages || chat.syncCursor == null) runCatching { refreshDirectTitle(chat) }
  }

  /** Fetches everything new in one chat. Returns how many hub messages arrived. */
  suspend fun sync(chatId: String): Int {
    val first = store.chat(chatId)?.syncCursor == null
    val count = syncLocked(chatId)
    resolveDirectTitle(chatId, count > 0 || first)
    if (count > 0 && media != null) fetchScope.launch { runCatching { fetchPending(chatId) } }
    return count
  }

  private suspend fun syncLocked(chatId: String): Int = lock(chatId).withLock {
    val chat = store.chat(chatId) ?: return 0
    val ring = ring(chatId)
    var after = chat.syncCursor
    if (after == null) {
      val page = api.messages(chatId, limit = caps.pageSize, peek = true)
      val newest = page.messages.maxOfOrNull { it.cursor.toLong() } ?: 0
      applyPage(chatId, page, page.messages.asReversed(), ring) {
        it.copy(syncCursor = newest.toString(), olderCursor = page.nextCursor, othersReadCursor = othersRead(page.readers, it.othersReadCursor))
      }
      return page.messages.size
    }
    var count = 0
    while (true) {
      val page = api.messages(chatId, limit = caps.pageSize, after = after, peek = true)
      count += page.messages.size
      val cursor = page.messages.lastOrNull()?.cursor ?: after
      // Page and cursor are saved together: a failure on page 5 keeps pages 1 to 4.
      applyPage(chatId, page, page.messages, ring, fresh = true) {
        it.copy(syncCursor = cursor, othersReadCursor = othersRead(page.readers, it.othersReadCursor))
      }
      after = cursor
      if (page.messages.size < caps.pageSize) break
    }
    count
  }

  /** Stores one page ([ordered] oldest first) and the chat row change in one write. */
  private suspend fun applyPage(
    chatId: String, page: MessageListResponse, ordered: List<MessageDto>, ring: KeyRing, fresh: Boolean = false, change: (Chat) -> Chat,
  ) {
    val names = page.devices.associate { it.id to it.name }.filter { (id, name) -> knownNames[id] != name }
    store.batch {
      if (names.isNotEmpty()) store.saveDeviceNames(names)
      for (dto in ordered) if (!(fresh && matchUnsent(dto, ring))) applier.apply(dto, me().deviceId, ring)
      updateChat(chatId, change)
    }
    knownNames += names
  }

  /**
   * A new message from THIS device that we have no row for can only be one whose answer got lost
   * (sends hold the chat lock until their id is stored). Gives that "not sent" row its hub id
   * instead of showing the message twice. Returns true when [dto] was such a message.
   */
  private suspend fun matchUnsent(dto: MessageDto, ring: KeyRing): Boolean {
    if (dto.senderDeviceId != me().deviceId || store.message(dto.id) != null) return false
    val unsent = store.unsentMessages(dto.channelId).filter { it.state == SendState.FAILED || it.queued }.sortedBy { it.queued }
    if (unsent.isEmpty()) return false
    val decoded = PayloadCodec.decode(dto.payload, ring)
    val match = unsent.firstOrNull { m ->
      m.replyTo == dto.replyTo && when (decoded) {
        is Decoded.Plain -> m.content == Content.TEXT && m.body == decoded.text
        is Decoded.Lw -> when (m.content) {
          Content.TEXT -> decoded.envelope.kind == Envelope.Kind.MESSAGE && m.body == decoded.envelope.body
          Content.MEDIA -> decoded.envelope.file?.blobId?.let { it.isNotEmpty() && it == store.attachment(m.localId)?.blobId } == true
          Content.CONTROL -> decoded.envelope.data?.let { ControlCodec.raw(decoded.envelope.kind, it) == m.raw } == true
          else -> false
        }
        else -> false
      }
    } ?: return false
    markSent(match, dto)
    return true
  }

  /** Loads one older page from the hub (for scrolling back). False when there is nothing older. */
  suspend fun loadOlder(chatId: String): Boolean = lock(chatId).withLock {
    val chat = store.chat(chatId) ?: return false
    val before = chat.olderCursor ?: return false
    val page = api.messages(chatId, limit = caps.pageSize, before = before, peek = true)
    applyPage(chatId, page, page.messages.asReversed(), ring(chatId)) { it.copy(olderCursor = page.nextCursor) }
    page.nextCursor != null
  }

  /** Marks the chat read here and tells the hub (one tiny non-peek read moves our read position). */
  suspend fun markRead(chatId: String) {
    var moved = false
    updateChat(chatId) {
      val newest = it.syncCursor?.toLongOrNull() ?: 0
      moved = newest > it.readCursor
      if (moved) it.copy(readCursor = newest) else it
    }
    if (moved) runCatching { api.messages(chatId, limit = 1, peek = false) }
  }

  // ---- sending ----
  // Every message is a row first. SENDING: a request is running. queued: it surely never left, and goes
  // out by itself. FAILED: rejected or unclear; only the user retries, because the hub cannot tell a
  // repeat from a new message.

  /** Per chat: decides the order of sends. Taken before [lock], never the other way round. */
  private val sendLocks = ConcurrentHashMap<String, Mutex>()
  private fun sendLock(chatId: String) = sendLocks.getOrPut(chatId) { Mutex() }
  /** Rows a running call of this process is working on; [recover] leaves them alone. */
  private val inFlight = ConcurrentHashMap.newKeySet<String>()
  /** Queued rows whose turn it is right now; a second flush must not send them again. */
  private val attempting = ConcurrentHashMap.newKeySet<String>()
  /** The hub asked us to wait (429) until this time. */
  @Volatile private var heldUntil = 0L

  private val _queuedChats = MutableStateFlow<Set<String>>(emptySet())
  /** Chats with messages that wait for the connection. The app calls [flushQueued] when the hub answers. */
  val queuedChats: StateFlow<Set<String>> = _queuedChats.asStateFlow()

  private fun canTry() = online() && System.currentTimeMillis() >= heldUntil

  /** Runs in the engine's own scope: leaving the screen must not leave a message half-sent. */
  private suspend fun <T> detached(localId: String, block: suspend () -> T): T {
    inFlight += localId
    return fetchScope.async { try { runCatching { block() } } finally { inFlight -= localId } }.await().getOrThrow()
  }

  /** Always milliseconds, like the hub's times: rows are sorted by this text. */
  private fun iso(t: Instant): String = ISO.format(t)

  private fun newLocalId() = "local-" + UUID.randomUUID()

  /**
   * Sends a text message. Shows at once. Returns it SENT, or `queued` when it surely never left
   * (it is sent later, in order); throws and marks it FAILED when unclear or rejected ([retry]).
   */
  suspend fun send(chatId: String, text: String, replyTo: String? = null): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    val local = ChatMessage(
      localId = newLocalId(), serverId = null, chatId = chatId, cursor = null,
      senderDeviceId = me().deviceId, senderName = me().displayName, mine = true,
      body = text, replyTo = replyTo, createdAt = iso(Instant.now()), state = SendState.SENDING,
    )
    return detached(local.localId) {
      val row = local.copy(queued = !canTry() || chatId in _queuedChats.value)
      store.upsertMessage(row)
      sendLock(chatId).withLock { behindQueue(chat, row) ?: attempt(chat, row) }
    }
  }

  /** Lets earlier queued messages go first. Null: nothing waits any more, so send [m] now. Call with the send lock. */
  private suspend fun behindQueue(chat: Chat, m: ChatMessage): ChatMessage? {
    if (!canTry()) return queue(m)
    if (!m.queued && chat.id !in _queuedChats.value) return null
    if (m.queued) _queuedChats.update { it + chat.id }
    val empty = flushChat(chat)
    val now = store.messageByLocalId(m.localId) ?: return m
    if (now.state != SendState.SENDING || now.hidden) return now
    return if (empty) null else if (now.queued) now else queue(m)
  }

  private suspend fun queue(m: ChatMessage): ChatMessage {
    val saved = updateMessage(m.localId) { it.copy(state = SendState.SENDING, queued = true) } ?: return m
    _queuedChats.update { it + m.chatId }
    return saved
  }

  /** Changes a message row in one step, from what is stored now. Null when it is gone (deleted meanwhile). */
  private suspend fun updateMessage(localId: String, change: (ChatMessage) -> ChatMessage): ChatMessage? = store.batch {
    store.messageByLocalId(localId)?.let { now -> change(now).also { if (it != now) store.upsertMessage(it) } }
  }

  private suspend fun markSent(m: ChatMessage, sent: MessageDto): ChatMessage {
    val change = { it: ChatMessage ->
      it.copy(serverId = sent.id, cursor = sent.cursor.toLongOrNull(), createdAt = sent.createdAt, state = SendState.SENT, queued = false)
    }
    return store.batch {
      store.attachment(m.localId)?.let { store.upsertAttachment(it.copy(state = AttState.READY, key = "")) }
      // Deleted here while it was on its way: keep an empty hidden row, or sync would show it again.
      updateMessage(m.localId, change) ?: change(erased(m)).also { store.upsertMessage(it) }
    }
  }

  private suspend fun markFailed(m: ChatMessage) = store.batch {
    store.attachment(m.localId)?.let { store.upsertAttachment(it.copy(state = AttState.FAILED)) }
    updateMessage(m.localId) { it.copy(state = SendState.FAILED, queued = false) }
    Unit
  }

  /** One try. Queues what surely never reached the hub; anything else is marked FAILED and thrown. */
  private suspend fun attempt(chat: Chat, m: ChatMessage): ChatMessage {
    // From here a kill leaves a plain SENDING row, which counts as unclear at the next start.
    val row = updateMessage(m.localId) { it.copy(state = SendState.SENDING, queued = false) } ?: return m
    return try {
      publish(chat, row)
    } catch (e: Exception) {
      if (e is HubException.RateLimited) heldUntil = System.currentTimeMillis() + e.retryAfterSeconds * 1000
      val neverLeft = e is RemovedMeanwhile || e is HubException.RateLimited || (e is HubException.Network && !e.requestSent)
      if (neverLeft && row.content != Content.CONTROL) queue(row) else { withContext(NonCancellable) { markFailed(row) }; throw e }
    }
  }

  /** Kept as queued: gone with the row, or sent after all if the delete is undone. */
  private class RemovedMeanwhile : Exception()

  private suspend fun publish(chat: Chat, m: ChatMessage): ChatMessage {
    val from = me().displayName
    val envelope = when (m.content) {
      Content.MEDIA -> Envelope(kind = Envelope.Kind.FILE, body = m.body, from = from, file = uploaded(chat, m))
      Content.CONTROL -> {
        val (kind, d) = requireNotNull(ControlCodec.rawParts(m.raw)) { "Bad control message" }
        Envelope(kind = kind, from = from, data = d)
      }
      else -> Envelope(kind = Envelope.Kind.MESSAGE, body = m.body, from = from)
    }
    return lock(chat.id).withLock {
      // Deleted here while it waited or uploaded: do not send it any more.
      if (store.messageByLocalId(m.localId)?.hidden != false) throw RemovedMeanwhile()
      val sent = api.publish(chat.id, PayloadCodec.encode(envelope, chat.format, keys.key(chat.id)), m.replyTo)
      markSent(m, sent)
    }
  }

  /**
   * Sends a FAILED message again. First looks whether it did arrive (its answer may have been lost):
   * then it just becomes SENT. Null when there is nothing to retry.
   */
  suspend fun retry(localId: String): ChatMessage? = detached(localId) {
    val m = store.messageByLocalId(localId)?.takeIf { it.state == SendState.FAILED } ?: return@detached null
    val chat = store.chat(m.chatId) ?: return@detached null
    val claimed = sendLock(chat.id).withLock {
      if (m.content != Content.CONTROL && !canTry()) return@detached queueAgain(m)
      try {
        syncLocked(chat.id)
      } catch (e: HubException.Network) {
        if (e.requestSent || m.content == Content.CONTROL) throw e
        return@detached queueAgain(m)
      }
      val now = store.messageByLocalId(localId) ?: return@detached null
      if (now.state != SendState.FAILED) return@detached now
      if (now.content == Content.MEDIA) store.attachment(localId)?.let { store.upsertAttachment(it.copy(state = AttState.UPLOADING)) }
      now.copy(state = SendState.SENDING).also { store.upsertMessage(it) }
    }
    attempt(chat, claimed)
  }

  private suspend fun queueAgain(m: ChatMessage): ChatMessage {
    store.attachment(m.localId)?.let { store.upsertAttachment(it.copy(state = AttState.UPLOADING)) }
    return queue(m)
  }

  /**
   * Sends every waiting message, oldest first per chat. Stops at the first one that still cannot
   * leave. Throws only [HubException.Unauthorized] (the queue is kept for after signing in again).
   */
  suspend fun flushQueued() {
    for (id in _queuedChats.value) {
      val chat = store.chat(id)
      if (chat == null) { _queuedChats.update { it - id }; continue }
      if (!canTry()) return
      sendLock(id).withLock { flushChat(chat) }
    }
  }

  /** Call with the send lock. True when nothing waits in [chat] any more. */
  private suspend fun flushChat(chat: Chat): Boolean {
    // Fetch first: a retried message may have arrived long ago, and a hub that does not answer must not cost any message its place.
    val reachable = try {
      syncLocked(chat.id); true
    } catch (e: HubException.Unauthorized) {
      throw e
    } catch (e: HubException.RateLimited) {
      heldUntil = System.currentTimeMillis() + e.retryAfterSeconds * 1000; return false
    } catch (e: HubException.NotFound) {
      false // no access any more: every message is refused below
    } catch (e: HubException.Forbidden) {
      false
    } catch (e: HubException) {
      return false
    }
    while (true) {
      val next = store.unsentMessages(chat.id).firstOrNull { it.queued } ?: break
      if (!reachable) { markFailed(next); continue }
      if (!canTry() || !attempting.add(next.localId)) return false
      try {
        // The app may leave the screen right now: the request already running still finishes and is noted.
        val sent = fetchScope.async { try { runCatching { attempt(chat, next) } } finally { attempting -= next.localId } }.await().getOrThrow()
        if (sent.queued) return false
      } catch (e: CancellationException) {
        throw e
      } catch (e: HubException.Unauthorized) {
        queue(next); throw e // refused at the door: surely not stored
      } catch (e: HubException.Network) {
        return false
      } catch (e: HubException.Server) {
        return false
      } catch (e: Exception) {
        // Refused for good (marked FAILED): the next one may still go.
      }
    }
    _queuedChats.update { it - chat.id }
    return true
  }

  /**
   * After a crash or kill, before anything is sent: sends that were running become FAILED (nobody knows
   * whether they arrived; the next sync corrects those that did), queued ones wait again, interrupted
   * downloads start over, and "delete for me" that was still undoable is finished.
   */
  suspend fun recover() {
    for (op in store.localDeletes()) finishDelete(op.ref.removePrefix(PendingOp.LOCAL_DELETE + ":"))
    for (chat in store.chats()) for (m in store.unsentMessages(chat.id)) when {
      m.localId in inFlight -> Unit
      m.queued -> _queuedChats.update { it + chat.id }
      m.state == SendState.SENDING -> markFailed(m)
    }
    for (a in store.attachmentsInState(AttState.DOWNLOADING)) if (fetching[a.messageLocalId]?.isLocked != true) store.upsertAttachment(a.copy(state = AttState.REMOTE))
    for (a in store.attachmentsInState(AttState.UPLOADING)) {
      if (a.messageLocalId in inFlight || store.messageByLocalId(a.messageLocalId)?.queued == true) continue
      store.upsertAttachment(a.copy(state = AttState.FAILED))
    }
  }

  /** Ends this engine's own work (sign-out). */
  fun close() = fetchScope.cancel()

  /**
   * Sends a device-control message (`cmd`, `tap`, `form`; spec: _context/device-control-protocol.md) and
   * shows it as a CONTROL row. Needs a json channel. Returns the stored message.
   */
  suspend fun sendControl(chatId: String, kind: String, d: kotlinx.serialization.json.JsonObject): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    require(chat.format.supportsProtocol) { "This chat can't carry commands (it is a plain text chat)" }
    val control = requireNotNull(ControlCodec.parse(kind, d, mine = true)) { "Bad control message" }
    val local = ChatMessage(
      localId = newLocalId(), serverId = null, chatId = chatId, cursor = null,
      senderDeviceId = me().deviceId, senderName = me().displayName, mine = true,
      body = ControlCodec.summary(control), content = Content.CONTROL, raw = ControlCodec.raw(kind, d),
      createdAt = iso(Instant.now()), state = SendState.SENDING,
    )
    // Never queued: a command that runs an hour later could surprise.
    return detached(local.localId) { store.upsertMessage(local); attempt(chat, local) }
  }

  suspend fun edit(message: ChatMessage, newText: String) = sendOp(message, Envelope(kind = Envelope.Kind.EDIT, body = newText, ref = message.serverId))

  suspend fun deleteForEveryone(message: ChatMessage) = sendOp(message, Envelope(kind = Envelope.Kind.DELETE, ref = message.serverId))

  /** Empty [emoji] removes this device's reaction. */
  suspend fun react(message: ChatMessage, emoji: String) = sendOp(message, Envelope(kind = Envelope.Kind.REACT, ref = message.serverId, emoji = emoji))

  /**
   * Renames a group for every member (protocol `name` op). Any member may; the newest wins.
   * Applied here at once; sync brings the same op back and changes nothing.
   */
  suspend fun renameGroup(chatId: String, newName: String) {
    val name = newName.trim().take(MessageApplier.MAX_NAME)
    require(name.isNotEmpty()) { "Enter a name" }
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    require(!chat.direct) { "Only groups have a shared name" }
    require(chat.format.supportsProtocol) { "This chat can't be renamed from the app" }
    lock(chatId).withLock {
      val e = Envelope(kind = Envelope.Kind.RENAME, body = name, from = me().displayName)
      val sent = api.publish(chatId, PayloadCodec.encode(e, chat.format, keys.key(chatId)))
      applier.apply(sent, me().deviceId, ring(chatId))
    }
  }

  // ---- delete on this phone only ----

  private val deleteLock = Mutex()
  private val deleteJobs = ConcurrentHashMap<String, Job>()

  /** What stays of a message deleted here: its ids, so sync cannot bring it back. `deleted` keeps later edits from filling it again. */
  private fun erased(m: ChatMessage) = m.copy(body = null, raw = null, content = Content.TEXT, hidden = true, deleted = true, queued = false)

  /** Deletes a message on this phone only, at once. */
  suspend fun deleteForMe(message: ChatMessage) = deleteLock.withLock { erase(message.localId) }

  /**
   * Hides a message at once and erases text and file after [windowMs], unless [undoDelete] comes first.
   * The pending delete is stored, so a kill in between finishes it at the next start ([recover]).
   */
  suspend fun deleteWithUndo(localId: String, windowMs: Long = 6_000) {
    deleteLock.withLock {
      store.batch {
        val m = store.messageByLocalId(localId) ?: return@batch
        store.savePendingOp(PendingOp.localDelete(m))
        store.upsertMessage(m.copy(hidden = true))
      }
      deleteJobs.remove(localId)?.cancel()
      deleteJobs[localId] = fetchScope.launch { delay(windowMs); finishDelete(localId) }
    }
  }

  /** Brings the message back; false when it is already erased. */
  suspend fun undoDelete(localId: String): Boolean = deleteLock.withLock {
    val ref = "${PendingOp.LOCAL_DELETE}:$localId"
    val back = store.batch {
      if (store.pendingOps(ref).isEmpty()) return@batch false
      store.deletePendingOps(ref)
      val m = updateMessage(localId) { it.copy(hidden = false) }
      if (m?.queued == true) _queuedChats.update { it + m.chatId }
      m != null
    }
    if (back) deleteJobs.remove(localId)?.cancel()
    back
  }

  internal suspend fun finishDelete(localId: String) = deleteLock.withLock {
    val ref = "${PendingOp.LOCAL_DELETE}:$localId"
    if (store.pendingOps(ref).isEmpty()) return@withLock
    erase(localId)
    store.deletePendingOps(ref) // last: a kill before this runs the whole step again
    deleteJobs.remove(localId)
  }

  private suspend fun erase(localId: String) {
    applier.dropAttachment(localId)
    store.batch {
      val m = store.messageByLocalId(localId) ?: return@batch
      if (m.serverId == null) store.deleteMessage(localId) else store.upsertMessage(erased(m))
    }
  }

  private suspend fun sendOp(target: ChatMessage, envelope: Envelope) {
    val chat = requireNotNull(store.chat(target.chatId)) { "Unknown chat" }
    require(chat.format.supportsProtocol) { "This chat only supports plain messages" }
    requireNotNull(target.serverId) { "Message is not sent yet" }
    lock(chat.id).withLock {
      val e = envelope.copy(from = me().displayName)
      val sent = api.publish(chat.id, PayloadCodec.encode(e, chat.format, keys.key(chat.id)))
      // Apply now so the change shows at once; when sync brings the same op back, applying it again changes nothing.
      val op = PendingOp(sent.id, chat.id, target.serverId, e.kind, me().deviceId, e.from.orEmpty(), e.body, e.emoji)
      store.message(target.serverId)?.let { applier.applyOp(op, it) }
    }
  }

  // ---- shared files (feature `blobs`; spec: _context/files.md) ----

  private val fetching = ConcurrentHashMap<String, Mutex>()

  /**
   * Sends a photo, voice note or file. [bytes] is the original; it is saved on this phone, then
   * encrypted with a fresh key and uploaded, and a `file` message tells the chat where it is.
   * Shows at once as SENDING; FAILED can be retried with [retry]. Needs an encrypted chat.
   */
  suspend fun sendFile(chatId: String, bytes: ByteArray, meta: FileMeta, caption: String? = null, replyTo: String? = null): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    val files = requireNotNull(media) { "Files are not available" }
    require(caps.blobs) { "This server can't share files yet" }
    require(chat.encrypted && chat.format.supportsProtocol) { "Files can only be sent in end-to-end encrypted chats" }
    require(bytes.isNotEmpty()) { "That file is empty" }
    val limit = caps.blobMaxBytes - FileCrypto.OVERHEAD
    require(bytes.size <= limit) { "That file is too big. The limit is ${limit / (1024 * 1024)} MB." }
    val localId = newLocalId()
    return detached(localId) { startFile(chat, files, localId, bytes, meta, caption, replyTo) }
  }

  private suspend fun startFile(
    chat: Chat, files: MediaStore, localId: String, bytes: ByteArray, meta: FileMeta, caption: String?, replyTo: String?,
  ): ChatMessage {
    val chatId = chat.id
    val path = files.save(chatId, localId, bytes)
    store.upsertAttachment(Attachment(
      localId, chatId, blobId = "", key = FileCrypto.newKey(), sha256 = "", mime = meta.mime, size = bytes.size.toLong(),
      name = meta.name, width = meta.width, height = meta.height, durationMs = meta.durationMs, thumb = meta.thumb,
      path = path, state = AttState.UPLOADING,
    ))
    val local = ChatMessage(
      localId = localId, serverId = null, chatId = chatId, cursor = null, senderDeviceId = me().deviceId, senderName = me().displayName,
      mine = true, body = caption?.trim()?.takeIf { it.isNotEmpty() }, content = Content.MEDIA, replyTo = replyTo,
      createdAt = iso(Instant.now()), state = SendState.SENDING,
    )
    val row = local.copy(queued = !canTry() || chatId in _queuedChats.value)
    store.upsertMessage(row)
    // Only waits for its turn under the lock: texts may overtake a long upload.
    sendLock(chatId).withLock { behindQueue(chat, row) }?.let { return it }
    justPicked = localId to bytes
    try { return attempt(chat, row) } finally { if (justPicked?.first == localId) justPicked = null }
  }

  /** The file being sent right now, so it is not read back from disk. */
  @Volatile private var justPicked: Pair<String, ByteArray>? = null

  /** Encrypts and uploads the file of [m] once (a retry after a failed publish reuses the uploaded one); what to tell the chat. */
  private suspend fun uploaded(chat: Chat, m: ChatMessage): FileInfo {
    val files = requireNotNull(media); val net = requireNotNull(transfer) { "Files are not available" }
    var att = requireNotNull(store.attachment(m.localId)) { "Attachment missing" }
    if (att.blobId.isEmpty()) {
      val plain = justPicked?.takeIf { it.first == m.localId }?.second
        ?: files.read(att.path ?: error("The file is no longer on this phone")) ?: error("The file is no longer on this phone")
      val enc = withContext(Dispatchers.Default) { FileCrypto.encrypt(plain, att.key) }
      val made = api.createBlob(chat.id, enc.bytes.size.toLong())
      try {
        net.upload(made.upload.url, made.upload.headers, enc.bytes)
        api.completeBlob(made.blobId)
      } catch (e: HubException.Network) {
        throw HubException.Network(e, requestSent = true) // a big upload is retried by the user, not over and over by itself
      }
      att = att.copy(blobId = made.blobId, sha256 = enc.sha256)
      store.batch { if (store.attachment(m.localId) != null) store.upsertAttachment(att) }
    }
    return FileInfo(att.blobId, att.key, att.sha256, att.mime, att.size, att.name, att.width, att.height, att.durationMs, att.thumb)
  }

  /**
   * Downloads, verifies and decrypts a received file, saves it on this phone, then tells the hub
   * so it can delete its copy once everyone has it. Never throws for hub or network trouble:
   * look at the returned [Attachment.state] (EXPIRED: gone from the hub; FAILED: tap to retry;
   * REMOTE: the sender's upload is still finishing).
   */
  suspend fun downloadAttachment(messageLocalId: String): Attachment? {
    val files = media ?: return null; val net = transfer ?: return null
    return fetching.getOrPut(messageLocalId) { Mutex() }.withLock {
      var a = store.attachment(messageLocalId) ?: return@withLock null
      if (a.state == AttState.READY || a.state == AttState.UPLOADING || a.blobId.isEmpty()) return@withLock a
      a = a.copy(state = AttState.DOWNLOADING).also { store.upsertAttachment(it) }
      try {
        val link = api.blobDownload(a.blobId)
        val enc = net.download(link.url)
        val plain = withContext(Dispatchers.Default) {
          check(FileCrypto.sha256Hex(enc) == a.sha256) { "The file arrived damaged" }
          checkNotNull(FileCrypto.decrypt(enc, a.key)) { "The file could not be opened" }
        }
        val path = files.save(a.chatId, a.messageLocalId, plain)
        a = a.copy(path = path, state = AttState.READY, key = "").also { store.upsertAttachment(it) }
        runCatching { api.ackBlob(a.blobId) } // best effort: the hub also deletes it at its expiry
        a
      } catch (e: kotlinx.coroutines.CancellationException) {
        store.upsertAttachment(a.copy(state = AttState.REMOTE)); throw e
      } catch (e: HubException.Gone) {
        a.copy(state = AttState.EXPIRED).also { store.upsertAttachment(it) }
      } catch (e: HubException.NotFound) {
        a.copy(state = AttState.EXPIRED).also { store.upsertAttachment(it) }
      } catch (e: HubException.Conflict) {
        a.copy(state = AttState.REMOTE).also { store.upsertAttachment(it) }
      } catch (e: HubException.Unauthorized) {
        a.copy(state = AttState.REMOTE).also { store.upsertAttachment(it) }.also { throw e }
      } catch (e: Exception) {
        a.copy(state = AttState.FAILED).also { store.upsertAttachment(it) }
      }
    }
  }

  /** Downloads this chat's waiting files that [autoFetch] allows. */
  suspend fun fetchPending(chatId: String) {
    for (a in store.attachmentsToFetch(chatId)) if (autoFetch(a)) downloadAttachment(a.messageLocalId)
  }

  /** Old name of [recover]. */
  suspend fun recoverFiles() = recover()

  // ---- chat keys ----

  /** After a chat key arrives, opens the messages that were locked. Returns how many stay locked. */
  suspend fun unlock(chatId: String): Int {
    val ring = ring(chatId)
    if (ring.current != null) lock(chatId).withLock { store.batch { applier.unlock(chatId, ring) } }
    return store.lockedMessages(chatId).size
  }

  /**
   * A key from a scanned code. Becomes the chat's key when the chat has none, or when the hub says it is
   * the current one; an older code must not make this phone write with a key others left behind.
   * When the hub does not say, [preferNew] decides. Returns how many messages stay locked.
   * Call after [refreshChats], which learns the hub's key id.
   */
  suspend fun addKey(chatId: String, key: Enc1Key, preferNew: Boolean = true): Int {
    val mine = keys.key(chatId)
    val current = hubKeyIds[chatId]
    if (mine == null || current == key.keyId || (current == null && preferNew)) keys.save(chatId, key) else keys.saveOlder(chatId, key)
    return unlock(chatId)
  }

  private suspend fun ring(chatId: String) = KeyRing(keys.history(chatId))

  /**
   * Makes [key] this chat's key (a new one, or one pasted/scanned) and opens messages it can read.
   * Older keys are kept so past messages stay readable. Other members and scripts need the same key.
   * Returns how many messages stay locked.
   */
  suspend fun changeKey(chatId: String, key: Enc1Key): Int {
    keys.save(chatId, key)
    return unlock(chatId)
  }

  // ---- code screen ----

  /** A two-person chat I made that nobody joined or wrote in, to show its code again. Asks the hub, so it may throw. */
  suspend fun unusedWaitingChat(): Chat? {
    for (chat in store.chats()) {
      if (chat.gone || !waitingForOther(chat) || store.newestMessage(chat.id) != null || store.unsentMessages(chat.id).isNotEmpty()) continue
      if (chat.encrypted && keys.key(chat.id) == null) continue
      val other = try {
        api.members(chat.id).firstOrNull { it.username != me().displayName }
      } catch (e: HubException.NotFound) {
        continue // switched off meanwhile
      }
      if (other == null) return chat
      updateChat(chat.id) { it.copy(title = other.username) }
    }
    return null
  }

  /**
   * Who is in [chatId] besides me, now and as people join. Asks the hub every poll interval, only while
   * collected; network trouble just makes it wait. A two-person chat gets its title from the first joiner.
   */
  fun watchJoins(chatId: String): Flow<JoinWatch> = flow {
    var before: List<String>? = null
    while (true) {
      var pause = maxOf(caps.openChatPollMs, 5_000)
      try {
        val others = api.members(chatId).map { it.username }.filter { it != me().displayName }
        if (others != before) {
          val chat = store.chat(chatId)
          if (chat != null && others.isNotEmpty() && waitingForOther(chat)) updateChat(chatId) { it.copy(title = others.first()) }
          emit(JoinWatch(others, newest = before?.let { old -> others.lastOrNull { it !in old } }))
          before = others
        }
      } catch (e: HubException.RateLimited) {
        pause = maxOf(pause, e.retryAfterSeconds * 1000)
      } catch (e: HubException.Network) {
        // Keep waiting.
      } catch (e: HubException.Server) {
        // Keep waiting.
      }
      delay(pause)
    }
  }

  /** Remembers a finished call as a line in the chat, on this phone only. It sorts after the newest message. */
  suspend fun addCallLine(chatId: String, line: CallLine) = lock(chatId).withLock {
    store.batch {
      if (store.chat(chatId) == null) return@batch
      val last = store.newestMessage(chatId)
      val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
      val after = last?.createdAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
      // The hub's clock may be ahead of this phone's.
      val at = if (after != null && !now.isAfter(after)) after.plusMillis(1) else now
      store.upsertMessage(ChatMessage(
        localId = "call-" + UUID.randomUUID(), serverId = null, chatId = chatId, cursor = last?.cursor ?: 0,
        senderDeviceId = "", senderName = "", mine = false, body = line.text, content = Content.SYSTEM,
        createdAt = iso(at), raw = line.raw(),
      ))
    }
  }

  private fun othersRead(readers: List<com.linkwell.core.hub.ReaderDto>, current: Long): Long =
    maxOf(current, readers.filter { it.deviceId != me().deviceId }.maxOfOrNull { it.lastReadCursor.toLongOrNull() ?: 0 } ?: 0)

  companion object {
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    /** True when sending failed because the device token is dead (user must sign in again). */
    fun isSignedOut(e: Throwable) = e is HubException.Unauthorized
  }
}

val Chat.format: ChannelFormat get() = ChannelFormat(type, encrypted)
