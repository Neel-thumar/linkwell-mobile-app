package com.linkwell.core

import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.ChatStore
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.PendingOp
import com.linkwell.core.chat.Reaction
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChangesResponse
import com.linkwell.core.hub.ChannelChangeDto
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.DeviceApi
import com.linkwell.core.hub.DeviceDto
import com.linkwell.core.hub.DeviceSessionResponse
import com.linkwell.core.hub.MemberDto
import com.linkwell.core.hub.MessageDto
import com.linkwell.core.hub.MessageListResponse
import kotlinx.serialization.json.JsonElement

class FakeStore : ChatStore {
  val chats = linkedMapOf<String, Chat>()
  val messages = linkedMapOf<String, ChatMessage>() // by localId
  val ops = mutableListOf<PendingOp>()
  val reactions = mutableMapOf<Pair<String, String>, Reaction>()
  val names = mutableMapOf<String, String>()

  override suspend fun chats() = chats.values.toList()
  override suspend fun chat(id: String) = chats[id]
  override suspend fun upsertChat(chat: Chat) { chats[chat.id] = chat }
  override suspend fun message(serverId: String) = messages.values.firstOrNull { it.serverId == serverId }
  override suspend fun messageByLocalId(localId: String) = messages[localId]
  override suspend fun upsertMessage(message: ChatMessage) { messages[message.localId] = message }
  override suspend fun lockedMessages(chatId: String) = messages.values.filter { it.chatId == chatId && it.content == Content.LOCKED }
  override suspend fun otherSenderName(chatId: String) =
    messages.values.lastOrNull { it.chatId == chatId && !it.mine && it.content == Content.TEXT }?.senderName
  override suspend fun savePendingOp(op: PendingOp) { ops.removeAll { it.serverId == op.serverId }; ops += op }
  override suspend fun pendingOps(ref: String) = ops.filter { it.ref == ref }
  override suspend fun deletePendingOps(ref: String) { ops.removeAll { it.ref == ref } }
  override suspend fun setReaction(reaction: Reaction) { reactions[reaction.messageId to reaction.deviceId] = reaction }
  override suspend fun removeReaction(messageId: String, deviceId: String) { reactions.remove(messageId to deviceId) }
  override suspend fun saveDeviceNames(names: Map<String, String>) { this.names += names }
  override suspend fun deviceName(deviceId: String) = names[deviceId]

  fun visible(chatId: String) = messages.values.filter { it.chatId == chatId && !it.hidden }
}

class FakeKeys : ChatKeys {
  val map = mutableMapOf<String, Enc1Key>()
  override suspend fun key(chatId: String) = map[chatId]
  override suspend fun save(chatId: String, key: Enc1Key) { map[chatId] = key }
  override suspend fun all() = map.toMap()
}

/** An in-memory hub channel that several "devices" share, with the hub's cursor rules. */
class FakeHub {
  val channels = mutableListOf<ChannelDto>()
  val messages = mutableListOf<MessageDto>()
  private var cursor = 100L
  val members = mutableMapOf<String, List<MemberDto>>()
  /** Channel ids of every message-list request, to check which chats were synced. */
  val reads = mutableListOf<String>()
  val signedOutDevices = mutableSetOf<String>()

  /** Adds a message as if another device had sent it, with an explicit [cursor] (for out-of-order tests). */
  fun inject(channelId: String, cursor: Long, payload: JsonElement, from: String = "dX") {
    messages += MessageDto("m$cursor", channelId, from, "json.message", payload, "2026-12-17T00:00:00Z", cursor.toString())
    messages.sortBy { it.cursor.toLong() }
    this.cursor = maxOf(this.cursor, cursor)
  }

  fun device(deviceId: String): DeviceApi = object : DeviceApi {
    override suspend fun session() = DeviceSessionResponse(DeviceDto(deviceId, deviceId), channels = channels.toList())
    override suspend fun messages(channelId: String, limit: Int, before: String?, after: String?, peek: Boolean): MessageListResponse {
      reads += channelId
      val all = messages.filter { it.channelId == channelId }
      if (after != null) {
        return MessageListResponse(all.filter { it.cursor.toLong() > after.toLong() }.take(limit))
      }
      val older = all.filter { before == null || it.cursor.toLong() < before.toLong() }.reversed()
      val page = older.take(limit)
      return MessageListResponse(page, nextCursor = if (older.size > limit) page.last().cursor else null)
    }
    override suspend fun publish(channelId: String, payload: JsonElement, replyTo: String?): MessageDto =
      MessageDto("m${++cursor}", channelId, deviceId, "json.message", payload, "2026-12-17T00:00:00Z", cursor.toString(), replyTo)
        .also { messages += it }
    override suspend fun members(channelId: String) = members[channelId].orEmpty()
    // Like the hub: one global cursor; per channel the newest message after `after`.
    override suspend fun changes(after: String?, waitSeconds: Int): ChangesResponse {
      val ids = channels.map { it.id }
      val latest = ids.mapNotNull { id ->
        messages.filter { it.channelId == id && (after == null || it.cursor.toLong() > after.toLong()) }
          .maxByOrNull { it.cursor.toLong() }?.let { ChannelChangeDto(id, it.cursor) }
      }
      val cursor = (latest.map { it.latestCursor.toLong() } + listOfNotNull(after?.toLong())).maxOrNull()?.toString()
      return ChangesResponse(cursor, latest, ids)
    }
    override suspend fun signOutDevice() { signedOutDevices += deviceId }
  }
}
