package com.linkwell.core.chat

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

/**
 * Fetches and sends messages with the device token, following the hub's sync
 * recipe (/llms.txt "Sync recipe"): first load newest 100, then only `after=`
 * the highest stored cursor, always with peek=true; [markRead] tells the hub
 * separately. One lock per chat keeps send and sync from racing.
 *
 * Today this is driven by polling (see the app's ForegroundSync). When the hub
 * offers WebSocket delivery, feed its messages to [receive] instead; nothing
 * else here needs to change.
 */
class ChatEngine(
  private val api: DeviceApi,
  private val store: ChatStore,
  private val keys: ChatKeys,
  private val me: () -> Me,
  private val caps: HubCapabilities = HubCapabilities.CURRENT,
) {
  private val applier = MessageApplier(store)
  private val locks = ConcurrentHashMap<String, Mutex>()
  private fun lock(chatId: String) = locks.getOrPut(chatId) { Mutex() }

  /** Refreshes the chat list from the hub. Chats no longer listed are marked gone. */
  suspend fun refreshChats(): List<Chat> {
    val session = api.session()
    val listed = session.channels.associateBy { it.id }
    val known = store.chats().associateBy { it.id }
    for (ch in session.channels) {
      val old = known[ch.id]
      val direct = ch.name.startsWith(Chat.DIRECT_PREFIX)
      // Direct chats are named "Direct · <creator>": right for the person who joined,
      // but the creator must look up the other member to title it.
      val title = when {
        !direct -> ch.name
        old != null && old.title != me().displayName && old.title != old.name -> old.title
        else -> ch.name.removePrefix(Chat.DIRECT_PREFIX)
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

  /** A direct chat is titled with the other member's name. */
  suspend fun refreshDirectTitle(chat: Chat) {
    val mine = me().displayName
    val other = api.members(chat.id).firstOrNull { it.username != mine } ?: return
    store.upsertChat((store.chat(chat.id) ?: chat).copy(title = other.username))
  }

  /** Fetches everything new in one chat. Returns how many hub messages arrived. */
  suspend fun sync(chatId: String): Int = lock(chatId).withLock {
    val chat = store.chat(chatId) ?: return 0
    val key = keys.key(chatId)
    var count = 0
    if (chat.syncCursor == null) {
      val page = api.messages(chatId, limit = caps.pageSize, peek = true)
      store.saveDeviceNames(page.devices.associate { it.id to it.name })
      page.messages.asReversed().forEach { applier.apply(it, me().deviceId, key) }
      count = page.messages.size
      val newest = page.messages.maxOfOrNull { it.cursor.toLong() } ?: 0
      store.upsertChat(chat.copy(
        syncCursor = newest.toString(), olderCursor = page.nextCursor,
        othersReadCursor = othersRead(page.readers, chat.othersReadCursor),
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
