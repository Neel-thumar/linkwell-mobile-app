package com.linkwell.core.chat

import com.linkwell.core.control.ControlCodec
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.crypto.FileCrypto
import com.linkwell.core.hub.ChangesResponse
import com.linkwell.core.hub.FileTransfer
import com.linkwell.core.live.LiveOut
import com.linkwell.core.live.TypingPeers
import com.linkwell.core.protocol.FileInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.linkwell.core.hub.ReadsDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.linkwell.core.hub.CallDto
import com.linkwell.core.hub.DeviceApi
import com.linkwell.core.hub.IncomingCallDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.HubJson
import com.linkwell.core.hub.MessageDto
import com.linkwell.core.hub.MessageListResponse
import com.linkwell.core.crypto.KeyRing
import com.linkwell.core.protocol.Decoded
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import com.linkwell.core.voice.VoiceText
import java.io.InterruptedIOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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

/** Everyone else here is a computer connected with this app: such devices are called "<name> script" (AccountFlows.scriptName). */
fun onlyComputers(here: List<Peer>) = here.isNotEmpty() && here.all { it.name.endsWith(" script") }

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
 * global cursor is only a hint of where to wait next. On hubs with a live connection
 * [com.linkwell.core.live.LiveSync] drives it: [catchUp] once per connection, then [receive].
 */
class ChatEngine(
  private val api: DeviceApi,
  store: ChatStore,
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

  private val store = ClosableStore(store)
  private val caps get() = capsOf()
  private val applier = MessageApplier(this.store, media)
  private val locks = ConcurrentHashMap<String, Mutex>()
  private fun lock(chatId: String) = locks.getOrPut(chatId) { Mutex() }

  /** Device names already saved, so an unchanged page writes none. */
  private val knownNames = ConcurrentHashMap<String, String>()
  /** Public key id per chat as the hub last listed it (feature `key-id`). */
  private val hubKeyIds = ConcurrentHashMap<String, String>()

  /** Chat ids the change feed reported last; a difference means the chat list changed. */
  @Volatile private var feedChatIds: Set<String>? = null

  /** Chats that got messages, with the time: a message with a lower cursor may still be on its way into the hub. */
  private val unsettled = ConcurrentHashMap<String, Long>()
  /** False until the first full check: messages stored just before the last kill may be unsettled too. */
  @Volatile private var checkedOnce = false
  /** How often each chat was cleared; an older page asked for before that is thrown away. */
  private val clears = ConcurrentHashMap<String, Int>()

  /** Read-events cursor (feature `read-events`); null until the first answer. Not persisted: a restart asks for a fresh one. */
  @Volatile private var readsCursor: String? = null

  private val _peers = MutableStateFlow(Peers())
  /** Who is online, last seen and photo versions of the people I chat with (feature `presence`). */
  val peers: StateFlow<Peers> = _peers.asStateFlow()

  /** The live connection while it stands. */
  @Volatile internal var live: LiveOut? = null
  /** Who is writing right now (live connection only). */
  val typing = TypingPeers()
  /** Tells the others in [chatId] that I am writing, or stopped. Does nothing without a live connection. */
  fun sendTyping(chatId: String, active: Boolean) { live?.typing(chatId, active) }

  /**
   * Full check (app open/resume, and every few minutes): asks the change feed WITHOUT
   * `after` and syncs every chat whose newest message is past its local syncCursor.
   * This also catches messages committed out of cursor order, which a feed loop
   * that only waits `after` the global cursor can step over. Returns the cursor to wait after.
   */
  suspend fun catchUp(): String? {
    val r = fetchChanges(null, 0)
    feedChatIds = null // always refresh the list on a full check
    applyChanges(r, full = true)
    checkedOnce = true
    if (caps.presence && _peers.value.version == null) refreshPeers()
    for ((id, cursor) in unsaidReads.toMap()) if (store.chat(id)?.gone == false) tellRead(id, cursor) else unsaidReads.remove(id)
    return r.cursor
  }

  /** One changes request with the read-events cursor and presence version the hub supports. */
  private suspend fun fetchChanges(after: String?, waitSeconds: Int): ChangesResponse {
    val heard = callFrames.get()
    val r = api.changes(
      after, waitSeconds,
      readsAfter = if (caps.readEvents) readsCursor.orEmpty() else null,
      peersVersion = if (caps.presence) _peers.value.version else null,
      calls = caps.calls,
    )
    // A call frame that came meanwhile is newer than this answer: it must not stop that ring, or start one that ended.
    if (caps.calls && callFrames.get() == heard) _incomingCall.value = r.incomingCall
    return r
  }

  /**
   * Waits (up to [waitSeconds]) for messages after the global [after] cursor and syncs
   * the chats that got some. The caller stores the returned cursor only after this
   * returns, so a failed sync is retried next time.
   */
  suspend fun awaitChanges(after: String?, waitSeconds: Int): ChangeCheck {
    val r = fetchChanges(after, waitSeconds)
    val synced = applyChanges(r).toMutableList()
    // A message that was committed late has a cursor the feed has already passed: look once more when a chat went quiet.
    val due = System.currentTimeMillis() - SETTLE_MS
    for ((id, at) in unsettled.toMap()) {
      if (at > due || id in synced) continue
      if (store.chat(id)?.gone != false) { unsettled.remove(id); continue }
      try {
        if (sync(id) > 0) synced += id
      } catch (e: HubException.NotFound) {
        unsettled.remove(id) // no access any more; the chat list will say so
      } catch (e: HubException.Forbidden) {
        unsettled.remove(id)
      }
    }
    return ChangeCheck(r.cursor ?: after, synced)
  }

  private val _incomingCall = MutableStateFlow<IncomingCallDto?>(null)
  /** A call ringing this phone, as the last changes answer said (null: none). Only set on hubs with `calls`. */
  val incomingCall: StateFlow<IncomingCallDto?> = _incomingCall.asStateFlow()

  // ---- live connection ----
  // Called by LiveSync only; messages one at a time, in the order the hub sent them.

  private val callFrames = AtomicInteger()

  /** A call of mine rings, was answered or ended. */
  internal fun callChanged(event: String, call: CallDto) {
    if (!caps.calls) return
    callFrames.incrementAndGet()
    if (event == "ringing") {
      if (call.role != "callee") return
      val seconds = maxOf(caps.callRingSeconds, caps.callPushedRingSeconds ?: 0)
      _incomingCall.value = IncomingCallDto(call.id, call.channelId, call.peer, seconds, call.media)
    } else _incomingCall.update { if (it?.id == call.id) null else it }
  }

  /** Another device read [chatId] up to [cursor]. */
  internal suspend fun readByOther(chatId: String, deviceId: String, cursor: Long) {
    if (deviceId != me().deviceId) updateChat(chatId) { if (cursor > it.othersReadCursor) it.copy(othersReadCursor = cursor) else it }
  }

  /** Someone came online or left. False: not known here, so [refreshPeers] is needed. */
  internal fun presenceChanged(deviceId: String, online: Boolean, at: String?): Boolean {
    if (deviceId == me().deviceId) return true
    peerFrames[deviceId] = online to at
    if (_peers.value.byDevice(deviceId) == null) return false
    _peers.update { it.with(peerFrames) }
    return true
  }

  /** What presence frames said since the last [refreshPeers] was asked for. */
  private val peerFrames = ConcurrentHashMap<String, Pair<Boolean, String?>>()
  /** The hub's version only describes a state and comes back with it. After a frame ours describes nothing any more: null asks for a new list. */
  private fun Peers.with(heard: Map<String, Pair<Boolean, String?>>) = if (heard.isEmpty()) this else copy(version = null, list = list.map { p -> heard[p.deviceId]?.let { (on, at) -> p.copy(online = on, lastSeenAt = at ?: p.lastSeenAt) } ?: p })

  internal suspend fun liveChats(): List<Chat> = store.chats().filter { !it.gone }

  /** Ids of hub messages applied lately. Edits and reactions leave no row, and doing an old one again could undo a newer one. */
  private val applied = object : LinkedHashMap<String, Unit>() {
    override fun removeEldestEntry(eldest: Map.Entry<String, Unit>) = size > APPLIED_KEPT
  }
  private fun wasApplied(id: String) = synchronized(applied) { id in applied }
  private fun noteApplied(id: String) { synchronized(applied) { applied[id] = Unit } }
  /** Messages that just came over the live connection behind a newer one: surely new, whatever [applyPage] would think. */
  private val justSent = ConcurrentHashMap.newKeySet<String>()

  /**
   * Stores one message from the live connection. Only for a chat that was caught up on this connection: it moves
   * `syncCursor`, so an earlier gap would never be found again. False: could not be stored alone, [sync] the chat.
   */
  internal suspend fun receive(dto: MessageDto): Boolean {
    val chatId = dto.channelId
    val at = dto.cursor.toLongOrNull() ?: return false
    // Waits for a send that is running: its answer must name the row before this echo looks for it.
    val new = lock(chatId).withLock {
      val synced = store.chat(chatId)?.syncCursor?.toLongOrNull() ?: return false
      val known = wasApplied(dto.id) || store.message(dto.id) != null
      if (at <= synced) {
        // Committed late: the last few are read again together, so that they are applied in order.
        if (!known) justSent += dto.id
        return known
      }
      // Only a page carries device names.
      if (!known && dto.senderDeviceId != me().deviceId && store.deviceName(dto.senderDeviceId) == null) return false
      unsettled[chatId] = System.currentTimeMillis()
      if (known) { updateChat(chatId) { it.copy(syncCursor = dto.cursor) }; return true }
      applyPage(chatId, MessageListResponse(listOf(dto)), ring(chatId), Page.NEWER) { it.copy(syncCursor = dto.cursor) }
    }
    afterSync(chatId, new, first = false)
    return true
  }

  private suspend fun applyChanges(r: ChangesResponse, full: Boolean = false): List<String> {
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
      if (local != null && latest <= local && !(full && maybeUnsettled(chat.id))) continue
      sync(chat.id)
      synced += chat.id
    }
    return synced
  }

  private suspend fun maybeUnsettled(chatId: String): Boolean {
    if (unsettled.containsKey(chatId)) return true
    if (checkedOnce) return false
    val newest = store.newestMessage(chatId)?.createdAt?.let(::instant) ?: return false
    return newest.isAfter(Instant.now().minusSeconds(600))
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
        readByOther(e.channelId, e.deviceId, e.latestReadCursor.toLongOrNull() ?: continue)
      }
      readsCursor = reads.cursor ?: readsCursor
      if (!reads.more || ++rounds >= 20) return
      reads = api.changes(null, 0, readsAfter = readsCursor.orEmpty()).reads ?: return
    }
  }

  /** Reloads who is online and their photo versions. Failures keep the old picture. */
  suspend fun refreshPeers() {
    peerFrames.clear() // the answer knows about these; those that come from now on are newer than it may be
    val r = runCatching { api.peers() }.getOrNull() ?: return
    val mine = me().deviceId
    _peers.value = Peers(
      r.version,
      r.peers.filter { it.deviceId != mine }.map { Peer(it.deviceId, it.name, it.channelIds.toSet(), it.online, it.lastSeenAt, it.avatarVersion) },
    ).with(peerFrames)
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
    for (ch in session.channels) {
      if (ch.keyId != null) hubKeyIds[ch.id] = ch.keyId else hubKeyIds.remove(ch.id)
      // A new key made here whose publishing was cut off: the hub did hear of it.
      if (keys.settle(ch.id, ch.keyId)) unlock(ch.id)
    }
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
    afterSync(chatId, count, first)
    return count
  }

  private suspend fun afterSync(chatId: String, new: Int, first: Boolean) {
    resolveDirectTitle(chatId, new > 0 || first)
    if (new > 0 && media != null) fetchScope.launch { runCatching { fetchPending(chatId) } }
  }

  private suspend fun syncLocked(chatId: String): Int = lock(chatId).withLock {
    val chat = store.chat(chatId) ?: return 0
    val ring = ring(chatId)
    val asked = System.currentTimeMillis()
    val start = chat.syncCursor
    if (start == null) {
      val page = api.messages(chatId, limit = caps.pageSize, peek = true)
      val newest = page.messages.maxOfOrNull { it.cursor.toLong() } ?: 0
      applyPage(chatId, page, ring, Page.FIRST) {
        it.copy(syncCursor = newest.toString(), olderCursor = page.nextCursor, othersReadCursor = othersRead(page.readers, it.othersReadCursor))
      }
      if (page.messages.isNotEmpty()) unsettled[chatId] = asked
      return page.messages.size
    }
    var count = 0
    // Cursors are handed out before a message is committed, so a lower one can appear after a higher one was
    // read. The last few numbers are therefore read again; it is the same request, with a few more messages.
    var cursor = start.toLongOrNull() ?: 0
    var after = maxOf(0, cursor - OVERLAP)
    while (true) {
      val page = api.messages(chatId, limit = caps.pageSize, after = after.toString(), peek = true)
      // The page holds the oldest messages after [after], but newest first.
      val newest = page.messages.maxOfOrNull { it.cursor.toLong() } ?: after
      cursor = maxOf(cursor, newest)
      // Page and cursor are saved together: a failure on page 5 keeps pages 1 to 4.
      count += applyPage(chatId, page, ring, Page.NEWER) {
        it.copy(syncCursor = cursor.toString(), othersReadCursor = othersRead(page.readers, it.othersReadCursor))
      }
      if (page.messages.size < caps.pageSize || newest <= after) break
      after = newest
    }
    if (count > 0) unsettled[chatId] = asked else unsettled[chatId]?.let { if (asked - it >= SETTLE_MS) unsettled.remove(chatId, it) }
    count
  }

  private enum class Page { FIRST, NEWER, OLDER }

  /** Stores one page, oldest message first whatever order the hub used, and the chat row change in one write. Returns how many messages were new. */
  private suspend fun applyPage(
    chatId: String, page: MessageListResponse, ring: KeyRing, kind: Page, cleared: Int? = null, change: (Chat) -> Chat,
  ): Int {
    val ordered = page.messages.sortedBy { it.cursor.toLong() }
    val names = page.devices.associate { it.id to it.name }.filter { (id, name) -> knownNames[id] != name }
    val done = mutableListOf<String>()
    val count = store.batch {
      val chat = store.chat(chatId) ?: return@batch 0 // removed from this phone meanwhile
      if (cleared != null && cleared != (clears[chatId] ?: 0)) return@batch 0
      if (names.isNotEmpty()) store.saveDeviceNames(names)
      val synced = if (kind == Page.NEWER) chat.syncCursor?.toLongOrNull() ?: 0 else 0
      val known = if (synced > 0) ordered.filter { it.cursor.toLong() <= synced && store.message(it.id) != null } else emptyList()
      var new = 0
      var lateUnread: Long? = null
      for (dto in ordered) {
        val at = dto.cursor.toLong()
        val late = at <= synced
        // An unknown message below the cursor came late only if one stored after it is about as old. Otherwise
        // it was cleared here by a version of the app that kept no trace of cleared messages.
        if (late && dto.id !in justSent && store.message(dto.id) == null && known.none { it.cursor.toLong() > at && closeInTime(it, dto) }) {
          matchUnsent(dto, ring, first = true) // one of mine that waits to be recognised is welcome in any case
          continue
        }
        val isNew = !late || store.message(dto.id) == null
        if (kind == Page.OLDER || !matchUnsent(dto, ring, first = kind == Page.FIRST)) applier.apply(dto, me().deviceId, ring)
        done += dto.id
        if (!isNew) continue
        val row = if (late) store.message(dto.id) ?: continue else null // edits and reactions leave no row: nothing to count
        new++
        if (row != null && !row.mine && !row.hidden && at <= chat.readCursor) lateUnread = minOf(lateUnread ?: at, at)
      }
      updateChat(chatId) { c -> change(c).let { n -> lateUnread?.let { n.copy(readCursor = minOf(n.readCursor, it - 1)) } ?: n } }
      new
    }
    knownNames += names
    if (kind != Page.OLDER) for (id in done) { noteApplied(id); justSent -= id }
    return count
  }

  private fun closeInTime(a: MessageDto, b: MessageDto): Boolean {
    val x = instant(a.createdAt); val y = instant(b.createdAt)
    return x == null || y == null || Duration.between(x, y).abs() <= Duration.ofMinutes(2)
  }

  private fun instant(iso: String): Instant? = runCatching { Instant.parse(iso) }.getOrNull()

  /**
   * A new message from THIS device that we have no row for can only be one whose answer got lost
   * (sends hold the chat lock until their id is stored). Gives that "not sent" row its hub id
   * instead of showing the message twice; a row deleted here meanwhile stays hidden.
   * On the [first] page the chat may hold older messages of this device, so there the time must fit too.
   */
  private suspend fun matchUnsent(dto: MessageDto, ring: KeyRing, first: Boolean): Boolean {
    if (dto.senderDeviceId != me().deviceId || store.message(dto.id) != null) return false
    val shown = store.unsentMessages(dto.channelId).filter { it.state == SendState.FAILED || it.queued || it.localId in unclear }.sortedBy { it.queued }
    val unsent = shown + store.hiddenUnsent(dto.channelId)
    if (unsent.isEmpty()) return false
    val decoded = PayloadCodec.decode(dto.payload, ring)
    val sent = when (decoded) {
      is Decoded.Plain -> trace(Content.TEXT, decoded.text)
      is Decoded.Lw -> when (decoded.envelope.kind) {
        Envelope.Kind.MESSAGE -> trace(Content.TEXT, decoded.envelope.body)
        Envelope.Kind.FILE -> trace(Content.MEDIA, decoded.envelope.file?.blobId)
        else -> decoded.envelope.data?.let { trace(Content.CONTROL, ControlCodec.raw(decoded.envelope.kind, it)) }
      }
      else -> null
    } ?: return false
    val match = unsent.firstOrNull { m ->
      m.replyTo == dto.replyTo && (if (m.hidden && m.deleted) m.raw else traceOf(m)) == sent && (!first || !madeAfter(m, dto))
    } ?: return false
    markSent(match, dto)
    return true
  }

  /** [m] was written clearly after [dto] was sent, so it is another message with the same words. An hour for wrong clocks. */
  private fun madeAfter(m: ChatMessage, dto: MessageDto): Boolean {
    val made = instant(m.createdAt) ?: return false; val sent = instant(dto.createdAt) ?: return false
    return made.isAfter(sent.plusSeconds(3600))
  }

  /** What a message said, as a hash: enough to recognise it, without keeping the text of a deleted one. */
  private fun trace(content: Content, what: String?): String? =
    what?.takeIf { it.isNotEmpty() }?.let { "sha256:" + FileCrypto.sha256Hex("$content\n$it".toByteArray()) }

  private suspend fun traceOf(m: ChatMessage): String? = when (m.content) {
    Content.TEXT -> trace(m.content, m.body)
    Content.MEDIA -> trace(m.content, store.attachment(m.localId)?.blobId)
    Content.CONTROL -> trace(m.content, m.raw)
    else -> null
  }

  /** Loads one older page from the hub (for scrolling back). False when there is nothing older. */
  suspend fun loadOlder(chatId: String): Boolean = lock(chatId).withLock {
    val cleared = clears[chatId] ?: 0
    val chat = store.chat(chatId) ?: return false
    val before = chat.olderCursor ?: return false
    val page = api.messages(chatId, limit = caps.pageSize, before = before, peek = true)
    applyPage(chatId, page, ring(chatId), Page.OLDER, cleared) { it.copy(olderCursor = page.nextCursor) }
    page.nextCursor != null && cleared == (clears[chatId] ?: 0)
  }

  /** Marks the chat read here and tells the hub: over the live connection, else with one tiny non-peek read. */
  suspend fun markRead(chatId: String) {
    var moved: Long? = null
    updateChat(chatId) {
      val newest = it.syncCursor?.toLongOrNull() ?: 0
      moved = newest.takeIf { n -> n > it.readCursor }
      if (moved != null) it.copy(readCursor = newest) else it
    }
    moved?.let { tellRead(chatId, it) }
  }

  /** Read positions the hub has not confirmed. Said again with the next full check, or the others would never see the ticks. */
  private val unsaidReads = ConcurrentHashMap<String, Long>()

  private suspend fun tellRead(chatId: String, cursor: Long) {
    unsaidReads[chatId] = cursor
    val socket = live
    if (socket != null) socket.read(chatId, cursor) else runCatching { api.messages(chatId, limit = 1, peek = false) }.onSuccess { readSaved(chatId, cursor) }
  }

  internal fun readSaved(chatId: String, cursor: Long) { unsaidReads.computeIfPresent(chatId) { _, c -> if (c <= cursor) null else c } }

  // ---- sending ----
  // Every message is a row first. SENDING: a request is running. queued: it surely never left, and goes
  // out by itself. FAILED: rejected or unclear; only the user retries, because the hub cannot tell a
  // repeat from a new message.

  /** Per chat: decides the order of sends. Taken before [lock], never the other way round. */
  private val sendLocks = ConcurrentHashMap<String, Mutex>()
  private fun sendLock(chatId: String) = sendLocks.getOrPut(chatId) { Mutex() }
  /** Rows a running call of this process is working on; [recover] leaves them alone. */
  private val inFlight = ConcurrentHashMap.newKeySet<String>()
  /** SENDING rows whose request may have arrived: sync may match them, see [matchUnsent]. */
  private val unclear = ConcurrentHashMap.newKeySet<String>()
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
   * [spoken]: from voice mode; the other side is told (`via`).
   */
  suspend fun send(chatId: String, text: String, replyTo: String? = null, spoken: Boolean = false): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    val local = ChatMessage(
      localId = newLocalId(), serverId = null, chatId = chatId, cursor = null,
      senderDeviceId = me().deviceId, senderName = me().displayName, mine = true,
      body = text, replyTo = replyTo, createdAt = iso(Instant.now()), state = SendState.SENDING,
      raw = if (spoken) VoiceText.meta(VoiceText.VOICE, null) else null,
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
    // Signed out by the hub: wait with the others.
    val empty = try { flushChat(chat) } catch (e: HubException.Unauthorized) { return queue(m) }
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

  /** Changes an attachment row in one step. Null when it is gone: a message deleted meanwhile must not get its file back. */
  private suspend fun updateAttachment(localId: String, change: (Attachment) -> Attachment): Attachment? = store.batch {
    store.attachment(localId)?.let { now -> change(now).also { if (it != now) store.upsertAttachment(it) } }
  }

  private suspend fun markSent(m: ChatMessage, sent: MessageDto): ChatMessage {
    val change = { it: ChatMessage ->
      it.copy(serverId = sent.id, cursor = sent.cursor.toLongOrNull(), createdAt = sent.createdAt, state = SendState.SENT, queued = false,
        raw = if (it.hidden && it.deleted) null else it.raw)
    }
    return store.batch {
      updateAttachment(m.localId) { it.copy(state = AttState.READY, key = "") }
      // Deleted here while it was on its way: keep an empty hidden row, or sync would show it again.
      updateMessage(m.localId, change) ?: change(erased(m)).also { store.upsertMessage(it) }
    }
  }

  private suspend fun markFailed(m: ChatMessage) = store.batch {
    updateAttachment(m.localId) { it.copy(state = AttState.FAILED) }
    updateMessage(m.localId) { it.copy(state = SendState.FAILED, queued = false) }
    Unit
  }

  /**
   * One try. Queues what the hub surely did not take: it never arrived, or was refused because the sign-in had
   * ended (it goes out after signing in again). Anything else is marked FAILED and thrown. [fromQueue]: the
   * end of the sign-in is thrown as well, so that the queue stops and the app asks for the password.
   */
  private suspend fun attempt(chat: Chat, m: ChatMessage, fromQueue: Boolean = false): ChatMessage {
    // From here a kill leaves a plain SENDING row, which counts as unclear at the next start.
    val row = updateMessage(m.localId) { it.copy(state = SendState.SENDING, queued = false) } ?: return m
    return try {
      publish(chat, row, fromQueue)
    } catch (e: Exception) {
      if (e is HubException.RateLimited) heldUntil = System.currentTimeMillis() + e.retryAfterSeconds * 1000
      val neverLeft = e is RemovedMeanwhile || e is NotTried || e is HubException.RateLimited || (e is HubException.Network && !e.requestSent) || atTheDoor(e)
      if (e is HubException.Unauthorized && row.content != Content.CONTROL) {
        return withContext(NonCancellable) { queue(row) }.also { if (fromQueue) throw e }
      }
      if (neverLeft && row.content != Content.CONTROL) queue(row) else { withContext(NonCancellable) { markFailed(row) }; throw e.takeIf { it !is NotTried } ?: e.cause!! }
    } finally {
      unclear -= row.localId
    }
  }

  /** The hosting in front of the hub answered instead of the hub, so the hub never saw the request. */
  private fun atTheDoor(e: Exception) = e is HubException.Server && !e.fromHub && e.status in setOf(401, 403, 404)

  /** The hub could not be asked what had to be known first; the message itself was not sent. */
  private class NotTried(cause: HubException) : Exception(cause)

  /** Kept as queued: gone with the row, or sent after all if the delete is undone. */
  private class RemovedMeanwhile : Exception()

  /** [fromQueue]: the queue is in order already, and holds the send lock that the file before may be waiting for. */
  private suspend fun publish(chat: Chat, m: ChatMessage, fromQueue: Boolean): ChatMessage {
    // A chat's first message: note where the chat stands, so that a lost answer can be told from older messages.
    if (store.chat(chat.id)?.syncCursor == null) {
      try {
        sync(chat.id)
      } catch (e: HubException) {
        throw if (e is HubException.Network || e is HubException.Server) NotTried(e) else e
      }
    }
    val from = me().displayName
    val envelope = when (m.content) {
      Content.MEDIA -> Envelope(kind = Envelope.Kind.FILE, body = m.body, from = from, file = uploaded(chat, m, fromQueue))
      Content.CONTROL -> {
        val (kind, d) = requireNotNull(ControlCodec.rawParts(m.raw)) { "Bad control message" }
        Envelope(kind = kind, from = from, data = d)
      }
      else -> Envelope(kind = Envelope.Kind.MESSAGE, body = m.body, from = from, via = VoiceText.via(m))
    }
    return try {
      publishOnce(chat, m, envelope)
    } catch (e: HubException.Network) {
      // The connection broke, typically one that had been idle: no reason to bother the user before looking.
      // A command is never repeated by itself, and after a timeout the first request may still be on its way.
      if (m.content == Content.CONTROL || !e.dropped || !surelyAbsent(chat, m)) throw e
      publishOnce(chat, m, envelope)
    }.let { sent -> sent ?: store.messageByLocalId(m.localId) ?: m }
  }

  /** Null: it is stored already (an earlier try had arrived). */
  private suspend fun publishOnce(chat: Chat, m: ChatMessage, envelope: Envelope): ChatMessage? = lock(chat.id).withLock {
    val now = store.messageByLocalId(m.localId)
    if (now?.serverId != null) return@withLock null
    // Deleted here while it waited or uploaded: do not send it any more.
    if (now?.hidden != false) throw RemovedMeanwhile()
    val sent = try {
      api.publish(chat.id, PayloadCodec.encode(envelope, chat.format, keys.key(chat.id)), m.replyTo, notify = notifies(chat, m.content != Content.CONTROL))
    } catch (e: Throwable) {
      unclear += m.localId // before the lock opens: a sync that brings it must recognise it
      throw e
    }
    markSent(m, sent)
  }

  /**
   * Only the sender knows whether a locked message is worth a notification. Null (left out) on hubs that do not ask, and for
   * edits, reactions and the like in JSON chats, which then push nothing; a plain `chat` channel would push without the `false`.
   */
  private fun notifies(chat: Chat, worthIt: Boolean): Boolean? =
    if (!caps.pushNotify) null else if (worthIt) true else false.takeIf { !chat.format.supportsProtocol }

  private val HubException.Network.dropped get() = requestSent && cause !is InterruptedIOException

  /**
   * After a broken connection: fetches the chat. True when [m] is stored now or surely never will be, so
   * another [publishOnce] is right. A hub that takes long to answer may be waking up with the first
   * request still in its queue: then nobody knows.
   */
  private suspend fun surelyAbsent(chat: Chat, m: ChatMessage): Boolean {
    delay(1_000)
    val asked = System.nanoTime()
    try { syncLocked(chat.id) } catch (e: HubException) { return false }
    return store.messageByLocalId(m.localId)?.serverId != null || System.nanoTime() - asked < 5_000_000_000
  }

  /**
   * Sends a FAILED message again. First looks whether it did arrive (its answer may have been lost):
   * then it just becomes SENT. Null when there is nothing to retry. Not for commands: [sendControlAgain].
   */
  suspend fun retry(localId: String): ChatMessage? = detached(localId) {
    val m = store.messageByLocalId(localId)?.takeIf { it.state == SendState.FAILED } ?: return@detached null
    require(m.content != Content.CONTROL) { "Send the command again instead" }
    val chat = store.chat(m.chatId) ?: return@detached null
    val claimed = sendLock(chat.id).withLock {
      if (!canTry()) return@detached queueAgain(m)
      try {
        syncLocked(chat.id)
      } catch (e: HubException.Network) {
        if (e.requestSent) throw e
        return@detached queueAgain(m)
      }
      val now = store.messageByLocalId(localId) ?: return@detached null
      if (now.state != SendState.FAILED) return@detached now
      if (now.content == Content.MEDIA) updateAttachment(localId) { it.copy(state = AttState.UPLOADING) }
      now.copy(state = SendState.SENDING).also { store.upsertMessage(it) }
    }
    attempt(chat, claimed)
  }

  private suspend fun queueAgain(m: ChatMessage): ChatMessage {
    updateAttachment(m.localId) { it.copy(state = AttState.UPLOADING) }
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
      try {
        sendLock(id).withLock { flushChat(chat) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: HubException.Unauthorized) {
        throw e
      } catch (e: Exception) {
        // Trouble with one chat must not hold up the others; it stays queued.
      }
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
        val sent = fetchScope.async { try { runCatching { attempt(chat, next, fromQueue = true) } } finally { attempting -= next.localId } }.await().getOrThrow()
        if (sent.queued) return false
      } catch (e: CancellationException) {
        throw e
      } catch (e: HubException.Unauthorized) {
        throw e // it waits again, see [attempt]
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
   * whether they arrived; the next sync corrects those that did), except files whose turn had not come:
   * they go out by themselves. Queued ones wait again, interrupted
   * downloads start over, and "delete for me" that was still undoable is finished.
   */
  suspend fun recover() {
    for (op in store.localDeletes()) finishDelete(op.ref.removePrefix(PendingOp.LOCAL_DELETE + ":"))
    for (chat in store.chats()) for (m in store.unsentMessages(chat.id)) when {
      m.localId in inFlight -> Unit
      m.queued -> _queuedChats.update { it + chat.id }
      m.state == SendState.SENDING -> if (neverAnnounced(m)) queueAgain(m) else markFailed(m)
    }
    for (a in store.attachmentsInState(AttState.DOWNLOADING)) if (fetching[a.messageLocalId]?.isLocked != true) store.upsertAttachment(a.copy(state = AttState.REMOTE))
    for (a in store.attachmentsInState(AttState.UPLOADING)) {
      if (a.messageLocalId in inFlight || store.messageByLocalId(a.messageLocalId)?.queued == true) continue
      store.upsertAttachment(a.copy(state = AttState.FAILED))
    }
  }

  /** This file was not up yet or still waited for its turn, so the chat surely was not told: sending it again cannot double it. */
  private suspend fun neverAnnounced(m: ChatMessage) =
    m.content == Content.MEDIA && store.attachment(m.localId)?.let { it.blobId.isEmpty() && it.path != null } == true

  /** Ends this engine (sign-out): nothing it still does can change the store any more. */
  fun close() { store.close(); fetchScope.cancel() }

  /**
   * Sends a device-control message (`cmd`, `tap`, `form`; spec: _context/device-control-protocol.md) and
   * shows it as a CONTROL row. Needs a json channel. Returns the stored message.
   */
  suspend fun sendControl(chatId: String, kind: String, d: kotlinx.serialization.json.JsonObject): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    require(chat.format.supportsProtocol) { "This chat can't carry commands (it is a plain text chat)" }
    val local = controlRow(newLocalId(), chatId, kind, d)
    // Never queued: a command that runs an hour later could surprise.
    return detached(local.localId) { store.upsertMessage(local); attempt(chat, local) }
  }

  private fun controlRow(localId: String, chatId: String, kind: String, d: kotlinx.serialization.json.JsonObject) = ChatMessage(
    localId = localId, serverId = null, chatId = chatId, cursor = null,
    senderDeviceId = me().deviceId, senderName = me().displayName, mine = true,
    body = ControlCodec.summary(requireNotNull(ControlCodec.parse(kind, d, mine = true)) { "Bad control message" }),
    content = Content.CONTROL, raw = ControlCodec.raw(kind, d), createdAt = iso(Instant.now()), state = SendState.SENDING,
  )

  /**
   * Sends a FAILED command again as a new one (fresh id and time), which takes the place of the failed row.
   * First looks whether it did arrive: then that row becomes SENT and nothing is sent. Null when there is
   * nothing to send again. The caller has asked for the phone's lock, as for the first time.
   */
  suspend fun sendControlAgain(localId: String): ChatMessage? {
    val newId = newLocalId()
    return detached(newId) {
      val failed = store.messageByLocalId(localId)?.takeIf { it.isFailedControl } ?: return@detached null
      val chat = store.chat(failed.chatId) ?: return@detached null
      val fresh = sendLock(chat.id).withLock {
        syncLocked(chat.id)
        val now = store.messageByLocalId(localId) ?: return@detached null
        if (!now.isFailedControl) return@detached now.takeIf { it.state == SendState.SENT && !it.hidden }
        val (kind, d) = requireNotNull(ControlCodec.rawParts(now.raw)) { "Bad control message" }
        val row = controlRow(newId, chat.id, kind, ControlCodec.again(kind, d, System.currentTimeMillis()))
        // Without a trace: should the old one arrive late after all, the chat must show that it ran as well.
        store.batch { store.deleteMessage(localId); store.upsertMessage(row) }
        row
      }
      attempt(chat, fresh)
    }
  }

  private val ChatMessage.isFailedControl get() = mine && !hidden && content == Content.CONTROL && state == SendState.FAILED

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
      val sent = api.publish(chatId, PayloadCodec.encode(e, chat.format, keys.key(chatId)), notify = notifies(chat, false))
      applier.apply(sent, me().deviceId, ring(chatId))
      noteApplied(sent.id)
    }
  }

  // ---- delete on this phone only ----

  private val deleteLock = Mutex()
  private val deleteJobs = ConcurrentHashMap<String, Job>()

  /**
   * What stays of a message deleted here: its ids, so sync cannot bring it back. `deleted` keeps later
   * edits from filling it again. Without a hub id nobody knows whether it arrived, so [trace] stays too.
   */
  private fun erased(m: ChatMessage, trace: String? = null) = m.copy(
    body = null, raw = trace, content = Content.TEXT, hidden = true, deleted = true, queued = false,
    state = if (m.serverId == null) SendState.FAILED else m.state,
  )

  /** Deletes a message on this phone only, at once. */
  suspend fun deleteForMe(message: ChatMessage) = deleteLock.withLock { erase(message.localId) }

  /**
   * Hides a message at once and erases text and file after [windowMs], unless [undoDelete] comes first.
   * The pending delete is stored, so a kill in between finishes it at the next start ([recover]).
   */
  suspend fun deleteWithUndo(localId: String, windowMs: Long = UNDO_MS) {
    // Leaving the chat at this very moment must not leave a hidden message that nothing erases.
    withContext(NonCancellable) {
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
    val file = store.attachment(localId)?.path
    store.batch { store.messageByLocalId(localId)?.let { eraseRow(it) }; store.deleteAttachment(localId) }
    file?.let { runCatching { media?.delete(it) } }
  }

  /** Call inside a batch, before the attachment row goes. */
  private suspend fun eraseRow(m: ChatMessage) {
    if (m.serverId != null) { store.upsertMessage(erased(m)); return }
    if (m.deleted) return
    val trace = traceOf(m)
    // No trace: a file that was never uploaded, so it was never announced either.
    if (trace == null) store.deleteMessage(m.localId) else store.upsertMessage(erased(m, trace))
  }

  /**
   * Empties the chat on this phone. The hub's copy is not fetched again; messages waiting to be sent are
   * dropped. Does not wait for a running request. The caller deletes the files.
   */
  suspend fun clearHistory(chatId: String) {
    store.batch {
      val chat = store.chat(chatId) ?: return@batch
      clears[chatId] = (clears[chatId] ?: 0) + 1
      for (m in store.unsentMessages(chatId) + store.hiddenUnsent(chatId)) eraseRow(m)
      // Those that sync reads again stay as empty hidden rows, or they would come back.
      store.clearChat(chatId, keepAfter = (chat.syncCursor?.toLongOrNull() ?: 0) - OVERLAP)
      updateChat(chatId) { it.copy(olderCursor = null) } // no older paging either
    }
    _queuedChats.update { it - chatId }
  }

  private suspend fun sendOp(target: ChatMessage, envelope: Envelope) {
    val chat = requireNotNull(store.chat(target.chatId)) { "Unknown chat" }
    require(chat.format.supportsProtocol) { "This chat only supports plain messages" }
    requireNotNull(target.serverId) { "Message is not sent yet" }
    lock(chat.id).withLock {
      val e = envelope.copy(from = me().displayName)
      val payload = PayloadCodec.encode(e, chat.format, keys.key(chat.id))
      val sent = try {
        api.publish(chat.id, payload, notify = notifies(chat, false))
      } catch (x: HubException.Network) {
        if (!x.dropped) throw x
        api.publish(chat.id, payload, notify = notifies(chat, false)) // doing the same edit, delete or reaction twice changes nothing
      }
      // Apply now so the change shows at once; when sync brings the same op back, applying it again changes nothing.
      val op = PendingOp(sent.id, chat.id, target.serverId, e.kind, me().deviceId, e.from.orEmpty(), e.body, e.emoji)
      store.message(target.serverId)?.let { applier.applyOp(op, it) }
      noteApplied(sent.id)
    }
  }

  // ---- shared files (feature `blobs`; spec: _context/files.md) ----

  private val fetching = ConcurrentHashMap<String, Mutex>()

  /**
   * Sends a photo, voice note or file. [bytes] is the original; it is saved on this phone, then
   * encrypted with a fresh key and uploaded, and a `file` message tells the chat where it is.
   * Shows at once as SENDING; FAILED can be retried with [retry]. Needs an encrypted chat.
   * [after]: the send of the file picked before this one. Uploads run side by side, but the chat hears of
   * them in the order they were picked.
   */
  suspend fun sendFile(chatId: String, bytes: ByteArray, meta: FileMeta, caption: String? = null, replyTo: String? = null, after: Job? = null): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    val files = requireNotNull(media) { "Files are not available" }
    require(caps.blobs) { "This server can't share files yet" }
    require(chat.encrypted && chat.format.supportsProtocol) { "Files can only be sent in end-to-end encrypted chats" }
    require(bytes.isNotEmpty()) { "That file is empty" }
    val limit = caps.blobMaxBytes - FileCrypto.OVERHEAD
    require(bytes.size <= limit) { "That file is too big. The limit is ${limit / (1024 * 1024)} MB." }
    val localId = newLocalId()
    val at = iso(Instant.now()) // before the file is saved: a small one must not overtake a big one picked earlier
    if (after != null) turns[localId] = after
    return try { detached(localId) { startFile(chat, files, localId, at, bytes, meta, caption, replyTo) } } finally { turns -= localId }
  }

  /** Files that may be announced only once another send has ended, see [sendFile]. */
  private val turns = ConcurrentHashMap<String, Job>()

  private suspend fun startFile(
    chat: Chat, files: MediaStore, localId: String, at: String, bytes: ByteArray, meta: FileMeta, caption: String?, replyTo: String?,
  ): ChatMessage {
    val chatId = chat.id
    val path = files.save(chatId, localId, bytes)
    val attachment = Attachment(
      localId, chatId, blobId = "", key = FileCrypto.newKey(), sha256 = "", mime = meta.mime, size = bytes.size.toLong(),
      name = meta.name, width = meta.width, height = meta.height, durationMs = meta.durationMs, thumb = meta.thumb,
      path = path, state = AttState.UPLOADING,
    )
    try { store.upsertAttachment(attachment) } catch (e: Exception) { withContext(NonCancellable) { files.delete(path) }; throw e }
    val local = ChatMessage(
      localId = localId, serverId = null, chatId = chatId, cursor = null, senderDeviceId = me().deviceId, senderName = me().displayName,
      mine = true, body = caption?.trim()?.takeIf { it.isNotEmpty() }, content = Content.MEDIA, replyTo = replyTo,
      createdAt = at, state = SendState.SENDING,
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
  private suspend fun uploaded(chat: Chat, m: ChatMessage, fromQueue: Boolean): FileInfo {
    val files = requireNotNull(media); val net = requireNotNull(transfer) { "Files are not available" }
    var att = store.attachment(m.localId) ?: throw RemovedMeanwhile()
    val relay = if (att.blobId.isEmpty()) Relay.GONE else relayState(att.blobId)
    val plain = if (relay == Relay.FRESH) null else justPicked?.takeIf { it.first == m.localId }?.second ?: att.path?.let { files.read(it) }
    if (relay != Relay.FRESH && (plain != null || relay == Relay.GONE)) {
      checkNotNull(plain) { "The file is no longer on this phone" }
      val (blobId, sha256) = watched(m.localId) { progress ->
        val enc = withContext(Dispatchers.Default) { FileCrypto.encrypt(plain, att.key) }
        val made = api.createBlob(chat.id, enc.bytes.size.toLong())
        try {
          net.upload(made.upload.url, made.upload.headers, enc.bytes) { progress(it.toFloat() / enc.bytes.size) }
          api.completeBlob(made.blobId)
        } catch (e: HubException.Network) {
          throw HubException.Network(e, requestSent = true) // a big upload is retried by the user, not over and over by itself
        }
        made.blobId to enc.sha256
      }
      // Noted only when it is this file's turn: until then a kill leaves no doubt that the chat was not told, see [neverAnnounced].
      if (!fromQueue) turns[m.localId]?.join()
      att = att.copy(blobId = blobId, sha256 = sha256)
      updateAttachment(m.localId) { it.copy(blobId = att.blobId, sha256 = att.sha256) }
    }
    return FileInfo(att.blobId, att.key, att.sha256, att.mime, att.size, att.name, att.width, att.height, att.durationMs, att.thumb)
  }

  private val _uploads = MutableStateFlow<Map<String, Float>>(emptyMap())
  /**
   * Files being uploaded right now: message local id to how much is done (0..1, in steps of 1%). A message
   * that waits for the connection or for its turn is not in here.
   */
  val uploads: StateFlow<Map<String, Float>> = _uploads.asStateFlow()
  private val uploadJobs = ConcurrentHashMap<String, Job>()

  /** Runs one upload so that [cancelUpload] can stop it and [uploads] shows it. */
  private suspend fun <T> watched(localId: String, work: suspend ((Float) -> Unit) -> T): T = coroutineScope {
    val job = async(start = CoroutineStart.LAZY) {
      // Deleted or cancelled just before the job was known.
      if (store.messageByLocalId(localId)?.hidden != false) throw RemovedMeanwhile()
      work { part ->
        val step = (part.coerceIn(0f, 1f) * 100).toInt() / 100f
        _uploads.update { now -> now[localId]?.let { if (step > it) now + (localId to step) else null } ?: now }
      }
    }
    uploadJobs[localId] = job
    _uploads.update { it + (localId to 0f) }
    try {
      job.await()
    } catch (e: CancellationException) {
      ensureActive() // this whole send was stopped (signed out)
      throw RemovedMeanwhile()
    } finally {
      uploadJobs -= localId
      _uploads.update { it - localId }
    }
  }

  /**
   * Takes back a photo, voice note or file that is still on its way: stops the upload and deletes the message
   * and its file here. True: nobody will get it. False: too late, it was sent (or may have been), or there is
   * nothing to cancel; the message stays as it is.
   */
  suspend fun cancelUpload(localId: String): Boolean {
    val m = store.messageByLocalId(localId)?.takeIf { it.content == Content.MEDIA && it.mine } ?: return false
    // The lock is held while the message is announced: after it, we know.
    return withContext(NonCancellable) {
      lock(m.chatId).withLock {
        val now = store.messageByLocalId(localId)
        if (now == null || now.serverId != null || now.state != SendState.SENDING || now.hidden || localId in unclear) return@withLock false
        deleteForMe(now)
        uploadJobs[localId]?.cancel()
        true
      }
    }
  }

  private enum class Relay { FRESH, OLD, GONE }

  /** A file uploaded by an earlier try: the relay drops it after some days, which may be before the others open the message. */
  private suspend fun relayState(blobId: String): Relay {
    val until = try {
      instant(api.blobDownload(blobId).expiresAt) ?: return Relay.FRESH
    } catch (e: HubException) {
      if (e is HubException.Gone || e is HubException.NotFound || e is HubException.Conflict) return Relay.GONE else throw e
    }
    return if (Duration.between(Instant.now(), until) < Duration.ofDays(1).multipliedBy(caps.blobTtlDays.toLong()).dividedBy(2)) Relay.OLD else Relay.FRESH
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
      a = updateAttachment(messageLocalId) { it.copy(state = AttState.DOWNLOADING) } ?: return@withLock null
      // Each state is set only while the row exists: the message may be deleted at any moment.
      suspend fun end(state: AttState) = updateAttachment(messageLocalId) { it.copy(state = state) }
      try {
        val link = api.blobDownload(a.blobId)
        val enc = net.download(link.url)
        val plain = withContext(Dispatchers.Default) {
          check(FileCrypto.sha256Hex(enc) == a.sha256) { "The file arrived damaged" }
          checkNotNull(FileCrypto.decrypt(enc, a.key)) { "The file could not be opened" }
        }
        // From saving to noting the path nothing may stop us, or the file would stay without an owner.
        val done = withContext(NonCancellable) {
          val path = files.save(a.chatId, a.messageLocalId, plain)
          val saved = runCatching { updateAttachment(messageLocalId) { it.copy(path = path, state = AttState.READY, key = "") } }
          if (saved.getOrNull() == null) runCatching { files.delete(path) }
          saved.getOrThrow()
        }
        runCatching { api.ackBlob(a.blobId) } // best effort: the hub also deletes it at its expiry
        done
      } catch (e: CancellationException) {
        withContext(NonCancellable) { runCatching { end(AttState.REMOTE) } }; throw e
      } catch (e: EngineClosedException) {
        null
      } catch (e: HubException.Gone) {
        end(AttState.EXPIRED)
      } catch (e: HubException.NotFound) {
        end(AttState.EXPIRED)
      } catch (e: HubException.Conflict) {
        end(AttState.REMOTE)
      } catch (e: HubException.Unauthorized) {
        end(AttState.REMOTE); throw e
      } catch (e: Exception) {
        end(AttState.FAILED)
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
   * It also does when the chat went on with it after messages this phone can read: then others use it, whatever the hub's
   * label says (an owner's phone may not have been able to update it). When the hub does not say,
   * [preferNew] decides. Returns how many messages stay locked.
   * Call after [refreshChats], which learns the hub's key id.
   */
  suspend fun addKey(chatId: String, key: Enc1Key, preferNew: Boolean = true): Int {
    val current = hubKeyIds[chatId]
    val newest = store.newestMessage(chatId)?.takeIf { it.content == Content.LOCKED }?.raw
    val inUse = newest != null && store.otherSenderName(chatId) != null && runCatching { PayloadCodec.decode(HubJson.parseToJsonElement(newest), key) }.getOrNull().let { it is Decoded.Lw || it is Decoded.Plain }
    // saveOlder makes it the current key too when the chat has none.
    if (current == key.keyId || (current == null && preferNew) || inUse) keys.save(chatId, key) else keys.saveOlder(chatId, key)
    return unlock(chatId)
  }

  private suspend fun ring(chatId: String) = KeyRing(keys.history(chatId))

  /**
   * Makes [key] this chat's key on this phone (typed or pasted; any member may) and opens messages it can read.
   * Older keys are kept so past messages stay readable. Other members and scripts need the same key.
   * Returns how many messages stay locked.
   */
  suspend fun changeKey(chatId: String, key: Enc1Key): Int {
    keys.save(chatId, key)
    keys.setPendingKeyId(chatId, null) // chosen by hand: an unfinished new key must not take over later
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
    /** How many cursor numbers sync reads again: more than the hub ever has in work at one
     * moment, and well below a page, so the first page always covers them. */
    private const val OVERLAP = 20L
    /** After this long nothing with a lower cursor appears any more. */
    private const val SETTLE_MS = 10_000L
    private const val APPLIED_KEPT = 500
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    /** True when sending failed because the device token is dead (user must sign in again). */
    /** How long "Undo" is offered after a delete on this phone only. */
    const val UNDO_MS = 8_000L
    fun isSignedOut(e: Throwable) = e is HubException.Unauthorized
  }
}

val Chat.format: ChannelFormat get() = ChannelFormat(type, encrypted)
