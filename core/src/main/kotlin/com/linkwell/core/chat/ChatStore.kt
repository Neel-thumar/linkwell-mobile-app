package com.linkwell.core.chat

import com.linkwell.core.crypto.Enc1Key

/** Local storage the sync logic needs. The app implements it with Room; tests use a fake. */
interface ChatStore {
  /** Runs [block] as one all-or-nothing write (a database transaction in the app). No network calls inside. */
  suspend fun <T> batch(block: suspend () -> T): T = block()

  suspend fun chats(): List<Chat>
  suspend fun chat(id: String): Chat?
  suspend fun upsertChat(chat: Chat)

  suspend fun message(serverId: String): ChatMessage?
  suspend fun messageByLocalId(localId: String): ChatMessage?
  suspend fun upsertMessage(message: ChatMessage)
  /** Removes the row. Only for messages the hub surely never saw; others keep an empty hidden row so sync cannot bring them back. */
  suspend fun deleteMessage(localId: String)
  /** My visible messages of [chatId] without a hub id that are not SENT (sending, queued or failed), oldest first. */
  suspend fun unsentMessages(chatId: String): List<ChatMessage>
  /** Like [unsentMessages], but the hidden ones: deleted on this phone while nobody knew whether they had arrived. */
  suspend fun hiddenUnsent(chatId: String): List<ChatMessage>
  /**
   * Empties [chatId]: messages, files' rows, reactions, stars and waiting ops. Messages with a hub id and a
   * cursor above [keepAfter] stay as empty hidden rows (sync reads those again), and so do hidden deleted
   * rows without a hub id.
   */
  suspend fun clearChat(chatId: String, keepAfter: Long)
  /** The last row of [chatId] in chat order that has a cursor, hidden ones included; null when the chat is empty. */
  suspend fun newestMessage(chatId: String): ChatMessage?
  /** The visible message of [chatId] from [senderDeviceId] whose raw text begins with [start] (an agent's card), or null. */
  suspend fun messageByRawStart(chatId: String, senderDeviceId: String, start: String): ChatMessage?
  suspend fun lockedMessages(chatId: String): List<ChatMessage>
  /** Sender name of the newest readable message from another device in [chatId], or null. */
  suspend fun otherSenderName(chatId: String): String?

  suspend fun attachment(messageLocalId: String): Attachment?
  suspend fun upsertAttachment(attachment: Attachment)
  suspend fun deleteAttachment(messageLocalId: String)
  /** Attachments of [chatId] still to download (state REMOTE). */
  suspend fun attachmentsToFetch(chatId: String): List<Attachment>
  suspend fun attachmentsInState(state: AttState): List<Attachment>

  suspend fun savePendingOp(op: PendingOp)
  suspend fun pendingOps(ref: String): List<PendingOp>
  suspend fun deletePendingOps(ref: String)
  /** Pending ops of [PendingOp.LOCAL_DELETE], in every chat. */
  suspend fun localDeletes(): List<PendingOp>

  suspend fun setReaction(reaction: Reaction)
  suspend fun removeReaction(messageId: String, deviceId: String)

  /** Hub device id to display name, learned from message lists. */
  suspend fun saveDeviceNames(names: Map<String, String>)
  suspend fun deviceName(deviceId: String): String?
}

/** Encryption keys per chat. The app keeps them encrypted with the Android Keystore. */
interface ChatKeys {
  /** The newest key: used to encrypt. */
  suspend fun key(chatId: String): Enc1Key?
  /** Every key this chat has had, newest first (includes [key]). Needed to read older messages. */
  suspend fun history(chatId: String): List<Enc1Key> = listOfNotNull(key(chatId))
  /** Makes [key] the newest key. Older keys stay in [history]. */
  suspend fun save(chatId: String, key: Enc1Key)
  /** Keeps [key] for reading old messages without making it the newest one. */
  suspend fun saveOlder(chatId: String, key: Enc1Key) {
    val current = key(chatId)
    save(chatId, key)
    if (current != null) save(chatId, current)
  }
  suspend fun all(): Map<String, Enc1Key>
  /** Forgets every key of [chatId]. Only for a chat that was given up while it was being made: keys exist nowhere else. */
  suspend fun remove(chatId: String)

  /**
   * Id of a key made on this phone that the hub may or may not have heard of yet; the key itself is in
   * [history]. Must survive a kill. Null: none.
   */
  suspend fun pendingKeyId(chatId: String): String?
  suspend fun setPendingKeyId(chatId: String, keyId: String?)

  /** The hub names [hubKeyId] as the chat's key: if that is the pending one, it becomes the newest. True when it did. */
  suspend fun settle(chatId: String, hubKeyId: String?): Boolean {
    if (hubKeyId == null || pendingKeyId(chatId) != hubKeyId) return false
    save(chatId, history(chatId).firstOrNull { it.keyId == hubKeyId } ?: return false)
    setPendingKeyId(chatId, null)
    return true
  }
}
