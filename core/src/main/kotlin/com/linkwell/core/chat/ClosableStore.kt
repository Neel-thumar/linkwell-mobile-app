package com.linkwell.core.chat

/** Thrown when an engine that was closed (signed out) still tries to write. */
class EngineClosedException : IllegalStateException("Signed out")

/**
 * The store of one signed-in session. After [close] nothing is written any more: a page that was on its
 * way during sign-out must not land in the emptied database. Each write checks inside its transaction,
 * so it is either finished before the database is cleared or refused.
 */
internal class ClosableStore(private val inner: ChatStore) : ChatStore by inner {
  @Volatile private var closed = false
  fun close() { closed = true }

  override suspend fun <T> batch(block: suspend () -> T): T = inner.batch {
    if (closed) throw EngineClosedException()
    block()
  }

  override suspend fun upsertChat(chat: Chat) = batch { inner.upsertChat(chat) }
  override suspend fun upsertMessage(message: ChatMessage) = batch { inner.upsertMessage(message) }
  override suspend fun deleteMessage(localId: String) = batch { inner.deleteMessage(localId) }
  override suspend fun clearChat(chatId: String, keepAfter: Long) = batch { inner.clearChat(chatId, keepAfter) }
  override suspend fun upsertAttachment(attachment: Attachment) = batch { inner.upsertAttachment(attachment) }
  override suspend fun deleteAttachment(messageLocalId: String) = batch { inner.deleteAttachment(messageLocalId) }
  override suspend fun savePendingOp(op: PendingOp) = batch { inner.savePendingOp(op) }
  override suspend fun deletePendingOps(ref: String) = batch { inner.deletePendingOps(ref) }
  override suspend fun setReaction(reaction: Reaction) = batch { inner.setReaction(reaction) }
  override suspend fun removeReaction(messageId: String, deviceId: String) = batch { inner.removeReaction(messageId, deviceId) }
  override suspend fun saveDeviceNames(names: Map<String, String>) = batch { inner.saveDeviceNames(names) }
}
