package com.linkwell.core.chat

import com.linkwell.core.crypto.Enc1Key

/** Local storage the sync logic needs. The app implements it with Room; tests use a fake. */
interface ChatStore {
  suspend fun chats(): List<Chat>
  suspend fun chat(id: String): Chat?
  suspend fun upsertChat(chat: Chat)

  suspend fun message(serverId: String): ChatMessage?
  suspend fun messageByLocalId(localId: String): ChatMessage?
  suspend fun upsertMessage(message: ChatMessage)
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
  suspend fun all(): Map<String, Enc1Key>
}
