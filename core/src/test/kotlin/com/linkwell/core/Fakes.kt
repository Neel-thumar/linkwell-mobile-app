package com.linkwell.core

import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.MediaStore
import com.linkwell.core.hub.BlobAckResponse
import com.linkwell.core.hub.BlobCreateResponse
import com.linkwell.core.hub.BlobDownloadResponse
import com.linkwell.core.hub.BlobStatusResponse
import com.linkwell.core.hub.BlobUploadDto
import com.linkwell.core.hub.FileTransfer
import com.linkwell.core.hub.HubException
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.ChatStore
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.PendingOp
import com.linkwell.core.chat.Reaction
import com.linkwell.core.chat.SendState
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
import com.linkwell.core.hub.PeerDto
import com.linkwell.core.hub.PeersResponse
import com.linkwell.core.hub.AvatarResponse
import com.linkwell.core.hub.ReadEventDto
import com.linkwell.core.hub.ReadsDto
import kotlinx.serialization.json.JsonElement

class FakeStore : ChatStore {
  val chats = linkedMapOf<String, Chat>()
  val messages = linkedMapOf<String, ChatMessage>() // by localId
  val ops = mutableListOf<PendingOp>()
  val reactions = mutableMapOf<Pair<String, String>, Reaction>()
  val names = mutableMapOf<String, String>()
  val attachments = linkedMapOf<String, Attachment>()
  /** Every write of a chat row or of device names, to prove that unchanged data is not written again. */
  var chatWrites = 0
  var nameWrites = 0

  override suspend fun deleteMessage(localId: String) { messages.remove(localId) }
  override suspend fun unsentMessages(chatId: String) =
    messages.values.filter { it.chatId == chatId && it.mine && !it.hidden && it.serverId == null && it.state != SendState.SENT }.sortedBy { it.createdAt }
  override suspend fun hiddenUnsent(chatId: String) =
    messages.values.filter { it.chatId == chatId && it.mine && it.hidden && it.serverId == null && it.state != SendState.SENT }.sortedBy { it.createdAt }
  override suspend fun clearChat(chatId: String, keepAfter: Long) {
    for (m in messages.values.filter { it.chatId == chatId }) when {
      m.serverId != null && (m.cursor ?: 0) > keepAfter -> messages[m.localId] = m.copy(body = null, raw = null, content = Content.TEXT, hidden = true, deleted = true)
      m.serverId == null && m.mine && m.hidden && m.deleted -> Unit
      else -> messages.remove(m.localId)
    }
    attachments.values.removeAll { it.chatId == chatId }; ops.removeAll { it.chatId == chatId }; reactions.values.removeAll { it.chatId == chatId }
  }
  override suspend fun newestMessage(chatId: String) =
    messages.values.filter { it.chatId == chatId && it.cursor != null }.maxWithOrNull(compareBy({ it.cursor }, { it.createdAt }))
  override suspend fun localDeletes() = ops.filter { it.kind == PendingOp.LOCAL_DELETE }

  override suspend fun attachment(messageLocalId: String) = attachments[messageLocalId]
  override suspend fun upsertAttachment(attachment: Attachment) { attachments[attachment.messageLocalId] = attachment }
  override suspend fun deleteAttachment(messageLocalId: String) { attachments.remove(messageLocalId) }
  override suspend fun attachmentsToFetch(chatId: String) = attachments.values.filter { it.chatId == chatId && it.state == AttState.REMOTE }
  override suspend fun attachmentsInState(state: AttState) = attachments.values.filter { it.state == state }

  override suspend fun chats() = chats.values.toList()
  override suspend fun chat(id: String) = chats[id]
  override suspend fun upsertChat(chat: Chat) { chatWrites++; chats[chat.id] = chat }
  override suspend fun message(serverId: String) = messages.values.firstOrNull { it.serverId == serverId }
  override suspend fun messageByLocalId(localId: String) = messages[localId]
  override suspend fun upsertMessage(message: ChatMessage) { messages[message.localId] = message }
  override suspend fun messageByRawStart(chatId: String, senderDeviceId: String, start: String) =
    messages.values.firstOrNull { it.chatId == chatId && it.senderDeviceId == senderDeviceId && !it.hidden && it.content == Content.CONTROL && it.raw?.startsWith(start) == true }
  override suspend fun lockedMessages(chatId: String) = messages.values.filter { it.chatId == chatId && it.content == Content.LOCKED && !it.hidden }
  override suspend fun otherSenderName(chatId: String) =
    messages.values.lastOrNull { it.chatId == chatId && !it.mine && it.content == Content.TEXT }?.senderName
  override suspend fun savePendingOp(op: PendingOp) { ops.removeAll { it.serverId == op.serverId }; ops += op }
  override suspend fun pendingOps(ref: String) = ops.filter { it.ref == ref }
  override suspend fun deletePendingOps(ref: String) { ops.removeAll { it.ref == ref } }
  override suspend fun setReaction(reaction: Reaction) { reactions[reaction.messageId to reaction.deviceId] = reaction }
  override suspend fun removeReaction(messageId: String, deviceId: String) { reactions.remove(messageId to deviceId) }
  override suspend fun saveDeviceNames(names: Map<String, String>) { nameWrites++; this.names += names }
  override suspend fun deviceName(deviceId: String) = names[deviceId]

  fun visible(chatId: String) = messages.values.filter { it.chatId == chatId && !it.hidden }
}

class FakeKeys : ChatKeys {
  val map = mutableMapOf<String, Enc1Key>()
  private val older = mutableMapOf<String, List<Enc1Key>>()
  /** How often a send, sync or page read the keys (each is a Keystore call in the app). */
  var historyReads = 0
  override suspend fun key(chatId: String) = map[chatId]
  override suspend fun history(chatId: String): List<Enc1Key> { historyReads++; return known(chatId) }
  private fun known(chatId: String) = (listOfNotNull(map[chatId]) + older[chatId].orEmpty()).distinctBy { it.keyId }
  override suspend fun save(chatId: String, key: Enc1Key) {
    older[chatId] = known(chatId).filter { it.keyId != key.keyId }
    map[chatId] = key
  }
  override suspend fun all() = map.toMap()
  override suspend fun remove(chatId: String) { map.remove(chatId); older.remove(chatId); pending.remove(chatId) }
  val pending = mutableMapOf<String, String>()
  override suspend fun pendingKeyId(chatId: String) = pending[chatId]
  override suspend fun setPendingKeyId(chatId: String, keyId: String?) { if (keyId == null) pending.remove(chatId) else pending[chatId] = keyId }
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
  /** Read events with their own sequence, like the hub's `channel_read_event_seq`. */
  private val readEvents = mutableListOf<Pair<Long, ReadEventDto>>()
  private var readSeq = 0L
  var peers = listOf<PeerDto>()
  var peersVersion = "1"
  val avatars = mutableMapOf<String, ByteArray>()
  /** Object storage: signed url → bytes (what the hub's store holds: encrypted). */
  val objects = mutableMapOf<String, ByteArray>()
  val blobSizes = mutableMapOf<String, Long>()
  val acks = mutableListOf<Pair<String, String>>()
  val goneBlobs = mutableSetOf<String>()
  var blobExpires = ""
  private var blobSeq = 0
  /** Fails the next N uploads (network). */
  var failUploads = 0
  /** Next publishes fail with these; [storedAnyway] first stores the message (a lost answer). */
  val publishErrors = ArrayDeque<Exception>()
  var storedAnyway = false
  /** Next message reads fail with these (null = this one works). */
  val readErrors = ArrayDeque<Exception?>()
  /** The `notify` flag of every publish, in order. */
  val notifies = mutableListOf<Boolean?>()
  var published = 0
  var deviceNames = mapOf<String, String>()
  val memberErrors = ArrayDeque<Exception>()
  /** Runs while a message list is on its way back to the phone. */
  var onRead: (suspend () -> Unit)? = null

  /** Runs in the middle of an upload, with its size and the way to report progress. */
  var onUpload: (suspend (Int, (Long) -> Unit) -> Unit)? = null
  /** Runs before a message is stored. */
  var onPublish: (suspend () -> Unit)? = null
  /** Runs when a message is stored, before its sender hears of it: the live connections are told here. */
  var onStored: ((MessageDto) -> Unit)? = null
  /** Runs while the answer to a stored message is on its way to its sender. */
  var onAnswer: (suspend () -> Unit)? = null
  /** Runs while the answer of a `changes` request, already worked out, is on its way to the phone. */
  var onChanges: (suspend () -> Unit)? = null
  /** A call ringing every phone, as `changes` reports it. */
  var ringing: com.linkwell.core.hub.IncomingCallDto? = null

  val transfer = object : FileTransfer {
    override suspend fun upload(url: String, headers: Map<String, String>, bytes: ByteArray) {
      if (failUploads > 0) { failUploads--; throw HubException.Network(java.io.IOException("upload lost")) }
      objects[url] = bytes
    }
    override suspend fun upload(url: String, headers: Map<String, String>, bytes: ByteArray, onProgress: (Long) -> Unit) {
      onUpload?.invoke(bytes.size, onProgress)
      upload(url, headers, bytes)
    }
    override suspend fun download(url: String): ByteArray = objects[url] ?: throw HubException.NotFound("no object")
  }

  /** Every `changes` request, to check which cursors the app sent. */
  val changeCalls = mutableListOf<Triple<String?, String?, String?>>()

  /** [deviceId] read [channelId] up to [cursor]. */
  fun readBy(deviceId: String, channelId: String, cursor: Long) {
    readEvents += ++readSeq to ReadEventDto(channelId, deviceId, cursor.toString(), "2026-12-19T00:00:00Z")
  }

  /** Adds a message as if another device had sent it, with an explicit [cursor] (for out-of-order tests). */
  fun inject(channelId: String, cursor: Long, payload: JsonElement, from: String = "dX") {
    messages += MessageDto("m$cursor", channelId, from, "json.message", payload, "2026-12-17T00:00:00Z", cursor.toString())
    messages.sortBy { it.cursor.toLong() }
    this.cursor = maxOf(this.cursor, cursor)
    onStored?.invoke(messages.first { it.id == "m$cursor" })
  }

  fun device(deviceId: String): DeviceApi = object : DeviceApi {
    override suspend fun session() = DeviceSessionResponse(DeviceDto(deviceId, deviceId), channels = channels.toList())
    override suspend fun messages(channelId: String, limit: Int, before: String?, after: String?, peek: Boolean): MessageListResponse {
      reads += channelId
      readErrors.removeFirstOrNull()?.let { throw it }
      val devices = deviceNames.map { com.linkwell.core.hub.DeviceNameDto(it.key, it.value) }
      val all = messages.filter { it.channelId == channelId }
      onRead?.invoke()
      if (after != null) {
        // Like the real hub: the oldest ones after the cursor, but each page newest first.
        return MessageListResponse(all.filter { it.cursor.toLong() > after.toLong() }.take(limit).reversed(), devices = devices)
      }
      val older = all.filter { before == null || it.cursor.toLong() < before.toLong() }.reversed()
      val page = older.take(limit)
      return MessageListResponse(page, nextCursor = if (older.size > limit) page.last().cursor else null, devices = devices)
    }
    override suspend fun publish(channelId: String, payload: JsonElement, replyTo: String?, notify: Boolean?): MessageDto {
      notifies += notify
      onPublish?.invoke()
      val error = publishErrors.removeFirstOrNull()
      if (error != null && !storedAnyway) throw error
      published++
      val stored = MessageDto("m${++cursor}", channelId, deviceId, "json.message", payload, "2026-12-17T00:00:00Z", cursor.toString(), replyTo)
      messages += stored
      onStored?.invoke(stored)
      onAnswer?.invoke()
      if (error != null) throw error
      return stored
    }
    override suspend fun members(channelId: String): List<MemberDto> {
      memberErrors.removeFirstOrNull()?.let { throw it }
      return members[channelId].orEmpty()
    }
    // Like the hub: one global cursor; per channel the newest message after `after`.
    override suspend fun peers() = PeersResponse(peers.filter { it.deviceId != deviceId }, peersVersion)
    override suspend fun setAvatar(bytes: ByteArray, type: String): AvatarResponse { avatars[deviceId] = bytes; return AvatarResponse("v${bytes.size}", type, bytes.size) }
    override suspend fun removeAvatar() { avatars.remove(deviceId) }
    override suspend fun avatar(deviceId: String, version: String?) = avatars[deviceId]
    override suspend fun changes(after: String?, waitSeconds: Int, readsAfter: String?, peersVersion: String?, calls: Boolean): ChangesResponse {
      changeCalls += Triple(after, readsAfter, peersVersion)
      val ids = channels.map { it.id }
      val latest = ids.mapNotNull { id ->
        messages.filter { it.channelId == id && (after == null || it.cursor.toLong() > after.toLong()) }
          .maxByOrNull { it.cursor.toLong() }?.let { ChannelChangeDto(id, it.cursor) }
      }
      val cursor = (latest.map { it.latestCursor.toLong() } + listOfNotNull(after?.toLong())).maxOrNull()?.toString()
      val reads = readsAfter?.let { ra ->
        val from = ra.toLongOrNull() ?: 0L
        val fresh = readEvents.filter { it.first > from && it.second.deviceId != deviceId }
        ReadsDto(fresh.map { it.second }, readSeq.toString(), false)
      }
      return ChangesResponse(cursor, latest, ids, reads, this@FakeHub.peersVersion, ringing.takeIf { calls }).also { onChanges?.invoke() }
    }
    override suspend fun createBlob(channelId: String, size: Long): BlobCreateResponse {
      val id = "b${++blobSeq}"; blobSizes[id] = size
      return BlobCreateResponse(id, size, "2027-01-01T00:00:00Z", 1, BlobUploadDto("fake://store/$id", "PUT", mapOf("Content-Length" to size.toString())))
    }
    override suspend fun completeBlob(blobId: String): BlobStatusResponse {
      val stored = objects["fake://store/$blobId"] ?: throw HubException.Conflict("not uploaded")
      if (stored.size.toLong() != blobSizes[blobId]) throw HubException.Conflict("wrong size")
      return BlobStatusResponse(blobId, "ready", stored.size.toLong())
    }
    override suspend fun blobDownload(blobId: String): BlobDownloadResponse {
      if (blobId in goneBlobs) throw HubException.Gone("gone")
      if ("fake://store/$blobId" !in objects) throw HubException.NotFound("unknown")
      return BlobDownloadResponse(blobId, 0, blobExpires, "fake://store/$blobId")
    }
    override suspend fun ackBlob(blobId: String): Boolean { acks += blobId to deviceId; return false }
    override suspend fun signOutDevice() { signedOutDevices += deviceId }
  }
}

class FakeMedia : MediaStore {
  val files = mutableMapOf<String, ByteArray>()
  override suspend fun save(chatId: String, localId: String, bytes: ByteArray): String = "media/$chatId/$localId".also { files[it] = bytes }
  override suspend fun read(path: String) = files[path]
  override suspend fun delete(path: String) { files.remove(path) }
}
