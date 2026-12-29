package com.linkwell.app.data.db

import androidx.room.withTransaction
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.ChatStore
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.PendingOp
import com.linkwell.core.chat.Reaction
import com.linkwell.core.chat.SendState

/** Room implementation of the core [ChatStore]. Only maps types; logic stays in core. */
class RoomChatStore(private val dao: ChatDao, private val db: AppDatabase) : ChatStore {
  /** One transaction: one disk sync and one screen update for a whole page of messages. */
  override suspend fun <T> batch(block: suspend () -> T): T = db.withTransaction { block() }
  override suspend fun deleteMessage(localId: String) = dao.deleteMessage(localId)
  override suspend fun unsentMessages(chatId: String) = dao.unsent(chatId).map { it.toModel() }
  override suspend fun hiddenUnsent(chatId: String) = dao.hiddenUnsent(chatId).map { it.toModel() }
  override suspend fun clearChat(chatId: String, keepAfter: Long) = db.withTransaction {
    dao.clearMessages(chatId, keepAfter)
    dao.emptyMessages(chatId)
    dao.deleteReactions(chatId)
    dao.deleteStarred(chatId)
    dao.deletePendingOpsOf(chatId)
    dao.deleteAttachments(chatId)
  }
  override suspend fun newestMessage(chatId: String) = dao.newest(chatId)?.toModel()
  override suspend fun localDeletes() = dao.localDeletes().map { it.toModel() }
  override suspend fun chats() = dao.chats().map { it.toModel() }
  override suspend fun chat(id: String) = dao.chat(id)?.toModel()
  override suspend fun upsertChat(chat: Chat) = dao.upsertChat(chat.toEntity())
  override suspend fun message(serverId: String) = dao.message(serverId)?.toModel()
  override suspend fun messageByLocalId(localId: String) = dao.messageByLocalId(localId)?.toModel()
  override suspend fun upsertMessage(message: ChatMessage) = dao.upsertMessage(message.toEntity())
  override suspend fun messageByRawStart(chatId: String, senderDeviceId: String, start: String) = dao.byRawStart(chatId, senderDeviceId, start)?.toModel()
  override suspend fun lockedMessages(chatId: String) = dao.locked(chatId).map { it.toModel() }
  override suspend fun otherSenderName(chatId: String) = dao.otherSenderName(chatId)
  override suspend fun attachment(messageLocalId: String) = dao.attachment(messageLocalId)?.toModel()
  override suspend fun upsertAttachment(attachment: Attachment) = dao.upsertAttachment(attachment.toEntity())
  override suspend fun deleteAttachment(messageLocalId: String) = dao.deleteAttachment(messageLocalId)
  override suspend fun attachmentsToFetch(chatId: String) = dao.attachmentsToFetch(chatId).map { it.toModel() }
  override suspend fun attachmentsInState(state: AttState) = dao.attachmentsInState(state.name).map { it.toModel() }
  override suspend fun savePendingOp(op: PendingOp) =
    dao.savePendingOp(PendingOpEntity(op.serverId, op.chatId, op.ref, op.kind, op.senderDeviceId, op.senderName, op.body, op.emoji))
  override suspend fun pendingOps(ref: String) =
    dao.pendingOps(ref).map { it.toModel() }
  override suspend fun deletePendingOps(ref: String) = dao.deletePendingOps(ref)
  override suspend fun setReaction(reaction: Reaction) =
    dao.setReaction(ReactionEntity(reaction.messageId, reaction.deviceId, reaction.chatId, reaction.senderName, reaction.emoji))
  override suspend fun removeReaction(messageId: String, deviceId: String) = dao.removeReaction(messageId, deviceId)
  override suspend fun saveDeviceNames(names: Map<String, String>) {
    if (names.isNotEmpty()) dao.saveNames(names.map { DeviceNameEntity(it.key, it.value) })
  }
  override suspend fun deviceName(deviceId: String) = dao.deviceName(deviceId)
}

fun PendingOpEntity.toModel() = PendingOp(serverId, chatId, ref, kind, senderDeviceId, senderName, body, emoji)

/** `messages.state` of a message that waits for the connection ([ChatMessage.queued]); the other values are [SendState] names. */
private const val QUEUED = "QUEUED"

fun ChatEntity.toModel() = Chat(id, type, name, encrypted, readOnly, direct, title, syncCursor, olderCursor, readCursor, othersReadCursor, gone, sharedName, nameCursor)

fun Chat.toEntity() = ChatEntity(id, type, name, encrypted, readOnly, direct, title, syncCursor, olderCursor, readCursor, othersReadCursor, gone, sharedName, nameCursor)

fun MessageEntity.toModel() = ChatMessage(
  localId, serverId, chatId, cursor, senderDeviceId, senderName, mine, body,
  runCatching { Content.valueOf(content) }.getOrDefault(Content.OTHER), replyTo, createdAt, edited, deleted, hidden,
  if (state == QUEUED) SendState.SENDING else runCatching { SendState.valueOf(state) }.getOrDefault(SendState.SENT), raw, queued = state == QUEUED,
)

fun ChatMessage.toEntity() = MessageEntity(
  localId, serverId, chatId, cursor, senderDeviceId, senderName, mine, body, content.name, replyTo, createdAt,
  edited, deleted, hidden, if (queued) QUEUED else state.name, raw,
)

fun AttachmentEntity.toModel() = Attachment(
  messageLocalId, chatId, blobId, fileKey, sha256, mime, size, name, width, height, durationMs, thumb, path,
  runCatching { AttState.valueOf(state) }.getOrDefault(AttState.FAILED),
)

fun Attachment.toEntity() = AttachmentEntity(
  messageLocalId, chatId, blobId, key, sha256, mime, size, name, width, height, durationMs, thumb, path, state.name,
)
