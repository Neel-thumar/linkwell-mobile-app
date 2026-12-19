package com.linkwell.app.data.db

import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.ChatStore
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.PendingOp
import com.linkwell.core.chat.Reaction
import com.linkwell.core.chat.SendState

/** Room implementation of the core [ChatStore]. Only maps types; logic stays in core. */
class RoomChatStore(private val dao: ChatDao) : ChatStore {
  override suspend fun chats() = dao.chats().map { it.toModel() }
  override suspend fun chat(id: String) = dao.chat(id)?.toModel()
  override suspend fun upsertChat(chat: Chat) = dao.upsertChat(chat.toEntity())
  override suspend fun message(serverId: String) = dao.message(serverId)?.toModel()
  override suspend fun messageByLocalId(localId: String) = dao.messageByLocalId(localId)?.toModel()
  override suspend fun upsertMessage(message: ChatMessage) = dao.upsertMessage(message.toEntity())
  override suspend fun lockedMessages(chatId: String) = dao.locked(chatId).map { it.toModel() }
  override suspend fun otherSenderName(chatId: String) = dao.otherSenderName(chatId)
  override suspend fun savePendingOp(op: PendingOp) =
    dao.savePendingOp(PendingOpEntity(op.serverId, op.chatId, op.ref, op.kind, op.senderDeviceId, op.senderName, op.body, op.emoji))
  override suspend fun pendingOps(ref: String) =
    dao.pendingOps(ref).map { PendingOp(it.serverId, it.chatId, it.ref, it.kind, it.senderDeviceId, it.senderName, it.body, it.emoji) }
  override suspend fun deletePendingOps(ref: String) = dao.deletePendingOps(ref)
  override suspend fun setReaction(reaction: Reaction) =
    dao.setReaction(ReactionEntity(reaction.messageId, reaction.deviceId, reaction.chatId, reaction.senderName, reaction.emoji))
  override suspend fun removeReaction(messageId: String, deviceId: String) = dao.removeReaction(messageId, deviceId)
  override suspend fun saveDeviceNames(names: Map<String, String>) {
    if (names.isNotEmpty()) dao.saveNames(names.map { DeviceNameEntity(it.key, it.value) })
  }
  override suspend fun deviceName(deviceId: String) = dao.deviceName(deviceId)
}

fun ChatEntity.toModel() = Chat(id, type, name, encrypted, readOnly, direct, title, syncCursor, olderCursor, readCursor, othersReadCursor, gone, sharedName, nameCursor)

fun Chat.toEntity() = ChatEntity(id, type, name, encrypted, readOnly, direct, title, syncCursor, olderCursor, readCursor, othersReadCursor, gone, sharedName, nameCursor)

fun MessageEntity.toModel() = ChatMessage(
  localId, serverId, chatId, cursor, senderDeviceId, senderName, mine, body,
  runCatching { Content.valueOf(content) }.getOrDefault(Content.OTHER), replyTo, createdAt, edited, deleted, hidden,
  runCatching { SendState.valueOf(state) }.getOrDefault(SendState.SENT), raw,
)

fun ChatMessage.toEntity() = MessageEntity(
  localId, serverId, chatId, cursor, senderDeviceId, senderName, mine, body, content.name, replyTo, createdAt,
  edited, deleted, hidden, state.name, raw,
)
