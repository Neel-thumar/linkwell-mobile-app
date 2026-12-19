package com.linkwell.core.chat

import com.linkwell.core.hub.ChangesResponse
import com.linkwell.core.hub.ReadsDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.linkwell.core.hub.DeviceApi
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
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
  /** Peers in [chatId]. */
  fun inChat(chatId: String): List<Peer> = list.filter { chatId in it.chatIds }
  fun byDevice(deviceId: String): Peer? = list.firstOrNull { it.deviceId == deviceId }
}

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
) {
  constructor(api: DeviceApi, store: ChatStore, keys: ChatKeys, me: () -> Me, caps: HubCapabilities) :
    this(api, store, keys, me, { caps })

  private val caps get() = capsOf()
  private val applier = MessageApplier(store)
  private val locks = ConcurrentHashMap<String, Mutex>()
  private fun lock(chatId: String) = locks.getOrPut(chatId) { Mutex() }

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

  private suspend fun applyChanges(r: ChangesResponse): List<String> {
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
        val chat = store.chat(e.channelId) ?: continue
        val cursor = e.latestReadCursor.toLongOrNull() ?: continue
        if (cursor > chat.othersReadCursor) store.upsertChat(chat.copy(othersReadCursor = cursor))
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
      store.upsertChat(updated)
      if (direct && title == me().displayName) runCatching { refreshDirectTitle(updated) }
    }
    for (old in known.values) if (old.id !in listed && !old.gone) store.upsertChat(old.copy(gone = true))
    return store.chats()
  }

  /** True while a direct chat still shows my own name: I created it and nobody else is known yet. */
  fun waitingForOther(chat: Chat): Boolean = chat.direct && chat.title == me().displayName

  /** A direct chat is titled with the other member's name. */
  suspend fun refreshDirectTitle(chat: Chat) {
    val mine = me().displayName
    val other = api.members(chat.id).firstOrNull { it.username != mine } ?: return
    store.upsertChat((store.chat(chat.id) ?: chat).copy(title = other.username))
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
      store.upsertChat(chat.copy(title = fromMessage))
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
    return count
  }

  private suspend fun syncLocked(chatId: String): Int = lock(chatId).withLock {
    val chat = store.chat(chatId) ?: return 0
    val key = keys.key(chatId)
    var count = 0
    if (chat.syncCursor == null) {
      val page = api.messages(chatId, limit = caps.pageSize, peek = true)
      store.saveDeviceNames(page.devices.associate { it.id to it.name })
      page.messages.asReversed().forEach { applier.apply(it, me().deviceId, key) }
      count = page.messages.size
      val newest = page.messages.maxOfOrNull { it.cursor.toLong() } ?: 0
      // Re-read: applying the page may have changed the chat (a group rename).
      val now = store.chat(chatId) ?: chat
      store.upsertChat(now.copy(
        syncCursor = newest.toString(), olderCursor = page.nextCursor,
        othersReadCursor = othersRead(page.readers, now.othersReadCursor),
      ))
      return count
    }
    var cursor = chat.syncCursor
    var othersRead = chat.othersReadCursor
    while (true) {
      val page = api.messages(chatId, limit = caps.pageSize, after = cursor, peek = true)
      store.saveDeviceNames(page.devices.associate { it.id to it.name })
      page.messages.forEach { applier.apply(it, me().deviceId, key) }
      count += page.messages.size
      othersRead = othersRead(page.readers, othersRead)
      page.messages.lastOrNull()?.let { cursor = it.cursor }
      if (page.messages.size < caps.pageSize) break
    }
    store.upsertChat((store.chat(chatId) ?: chat).copy(syncCursor = cursor, othersReadCursor = othersRead))
    count
  }

  /** Loads one older page from the hub (for scrolling back). False when there is nothing older. */
  suspend fun loadOlder(chatId: String): Boolean = lock(chatId).withLock {
    val chat = store.chat(chatId) ?: return false
    val before = chat.olderCursor ?: return false
    val page = api.messages(chatId, limit = caps.pageSize, before = before, peek = true)
    store.saveDeviceNames(page.devices.associate { it.id to it.name })
    page.messages.asReversed().forEach { applier.apply(it, me().deviceId, keys.key(chatId)) }
    store.upsertChat((store.chat(chatId) ?: chat).copy(olderCursor = page.nextCursor))
    page.nextCursor != null
  }

  /** Marks the chat read here and tells the hub (one tiny non-peek read moves our read position). */
  suspend fun markRead(chatId: String) {
    val chat = store.chat(chatId) ?: return
    val newest = chat.syncCursor?.toLongOrNull() ?: return
    if (chat.readCursor >= newest) return
    store.upsertChat(chat.copy(readCursor = newest))
    runCatching { api.messages(chatId, limit = 1, peek = false) }
  }

  /** Sends a text message. Shows at once as SENDING; FAILED can be retried with [retry]. */
  suspend fun send(chatId: String, text: String, replyTo: String? = null): ChatMessage {
    val chat = requireNotNull(store.chat(chatId)) { "Unknown chat" }
    val local = ChatMessage(
      localId = "local-" + UUID.randomUUID(), serverId = null, chatId = chatId, cursor = null,
      senderDeviceId = me().deviceId, senderName = me().displayName, mine = true,
      body = text, replyTo = replyTo, createdAt = java.time.Instant.now().toString(), state = SendState.SENDING,
    )
    store.upsertMessage(local)
    return publishLocal(chat, local)
  }

  suspend fun retry(localId: String): ChatMessage? {
    val m = store.messageByLocalId(localId)?.takeIf { it.state == SendState.FAILED } ?: return null
    val chat = store.chat(m.chatId) ?: return null
    store.upsertMessage(m.copy(state = SendState.SENDING))
    return publishLocal(chat, m)
  }

  private suspend fun publishLocal(chat: Chat, local: ChatMessage): ChatMessage = lock(chat.id).withLock {
    val envelope = Envelope(kind = Envelope.Kind.MESSAGE, body = local.body, from = me().displayName)
    try {
      val payload = PayloadCodec.encode(envelope, chat.format, keys.key(chat.id))
      val sent = api.publish(chat.id, payload, local.replyTo)
      local.copy(serverId = sent.id, cursor = sent.cursor.toLongOrNull(), createdAt = sent.createdAt, state = SendState.SENT)
        .also { store.upsertMessage(it) }
    } catch (e: Exception) {
      store.upsertMessage(local.copy(state = SendState.FAILED))
      throw e
    }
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
      applier.apply(sent, me().deviceId, keys.key(chatId))
    }
  }

  /** Hides a message on this phone only. */
  suspend fun deleteForMe(message: ChatMessage) = store.upsertMessage(message.copy(hidden = true))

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

  /** After a chat key arrives (QR scan), opens the messages that were locked. */
  suspend fun unlock(chatId: String) {
    val key = keys.key(chatId) ?: return
    lock(chatId).withLock { applier.unlock(chatId, key) }
  }

  private fun othersRead(readers: List<com.linkwell.core.hub.ReaderDto>, current: Long): Long =
    maxOf(current, readers.filter { it.deviceId != me().deviceId }.maxOfOrNull { it.lastReadCursor.toLongOrNull() ?: 0 } ?: 0)

  /** True when sending failed because the device token is dead (user must sign in again). */
  companion object {
    fun isSignedOut(e: Throwable) = e is HubException.Unauthorized
  }
}

val Chat.format: ChannelFormat get() = ChannelFormat(type, encrypted)
