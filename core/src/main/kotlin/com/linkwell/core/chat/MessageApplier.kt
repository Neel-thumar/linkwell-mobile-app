package com.linkwell.core.chat

import com.linkwell.core.control.CardCodec
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import com.linkwell.core.control.ControlKind
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.crypto.KeyRing
import com.linkwell.core.hub.MessageDto
import com.linkwell.core.protocol.Decoded
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import com.linkwell.core.voice.VoiceText

/**
 * Turns hub messages into local state. Rules (spec: _context/message-protocol.md):
 *  - msg / plain text / unreadable payloads become messages.
 *  - edit and del only count when sent by the same device that sent the target,
 *    because the hub identifies devices, not people.
 *  - react: one emoji per device per message; empty emoji removes it.
 *  - name: renames a group for everyone (any member may); the highest cursor wins. Shown as a SYSTEM row.
 *  - An op whose target is not stored yet waits in pending ops.
 *  - Applying the same hub message twice changes nothing.
 */
class MessageApplier(private val store: ChatStore, private val media: MediaStore? = null) {
  companion object {
    /** Longest group name a `name` op may set. */
    const val MAX_NAME = 80
  }

  suspend fun apply(dto: MessageDto, myDeviceId: String, key: Enc1Key?) = apply(dto, myDeviceId, KeyRing.of(key))

  suspend fun apply(dto: MessageDto, myDeviceId: String, ring: KeyRing) {
    if (store.message(dto.id) != null) return
    val fallbackName = store.deviceName(dto.senderDeviceId) ?: "Unknown device"
    val base = ChatMessage(
      localId = dto.id,
      serverId = dto.id,
      chatId = dto.channelId,
      cursor = dto.cursor.toLongOrNull(),
      senderDeviceId = dto.senderDeviceId,
      senderName = fallbackName,
      mine = dto.senderDeviceId == myDeviceId,
      body = null,
      replyTo = dto.replyTo,
      createdAt = dto.createdAt,
    )
    when (val d = PayloadCodec.decode(dto.payload, ring)) {
      is Decoded.Lw -> applyEnvelope(d.envelope, dto, base)
      is Decoded.Plain -> insert(base.copy(body = d.text))
      is Decoded.Locked -> insert(base.copy(content = Content.LOCKED, raw = dto.payload.toString()))
      is Decoded.TooNew -> insert(base.copy(content = Content.TOO_NEW))
      is Decoded.Other -> insert(base.copy(content = Content.OTHER, body = d.raw.take(2000)))
    }
  }

  /** Re-reads LOCKED messages of a chat after its key arrived. */
  suspend fun unlock(chatId: String, key: Enc1Key) = unlock(chatId, KeyRing.of(key))

  suspend fun unlock(chatId: String, ring: KeyRing) {
    for (m in store.lockedMessages(chatId)) {
      val raw = m.raw ?: continue
      val payload = runCatching { com.linkwell.core.hub.HubJson.parseToJsonElement(raw) }.getOrNull() ?: continue
      val dto = MessageDto(m.serverId ?: continue, chatId, m.senderDeviceId, "", payload, m.createdAt, m.cursor?.toString() ?: "0", m.replyTo)
      when (val d = PayloadCodec.decode(payload, ring)) {
        is Decoded.Lw -> if (d.envelope.kind == Envelope.Kind.MESSAGE) {
          insert(m.copy(content = Content.TEXT, body = d.envelope.body.orEmpty(), senderName = d.envelope.from ?: m.senderName, raw = VoiceText.meta(d.envelope.via, d.envelope.say)))
        } else {
          // It was an edit/delete/react, not a message: hide the placeholder row, apply the op.
          store.upsertMessage(m.copy(content = Content.TEXT, hidden = true, raw = null))
          applyEnvelope(d.envelope, dto, m)
        }
        is Decoded.Plain -> store.upsertMessage(m.copy(content = Content.TEXT, body = d.text, raw = null))
        else -> Unit
      }
    }
  }

  private suspend fun applyEnvelope(e: Envelope, dto: MessageDto, base: ChatMessage) {
    val name = e.from ?: base.senderName
    when (e.kind) {
      Envelope.Kind.MESSAGE -> insert(base.copy(body = e.body.orEmpty(), senderName = name, raw = VoiceText.meta(e.via, e.say)))
      Envelope.Kind.EDIT, Envelope.Kind.DELETE, Envelope.Kind.REACT -> {
        val ref = e.ref ?: return
        val op = PendingOp(dto.id, dto.channelId, ref, e.kind, dto.senderDeviceId, name, e.body, e.emoji)
        val target = store.message(ref)
        when {
          target != null -> applyOp(op, target)
          // The newest messages are read again and again: do not write what already waits.
          op !in store.pendingOps(ref) -> store.savePendingOp(op)
        }
      }
      Envelope.Kind.FILE -> {
        val f = e.file ?: return
        // The attachment first: a delete that was waiting for this message then finds and removes it.
        store.upsertAttachment(Attachment(
          base.localId, dto.channelId, f.blobId, f.key, f.sha256, f.mime, f.size, f.name.take(200), f.width, f.height, f.durationMs, f.thumb,
          path = null, state = AttState.REMOTE,
        ))
        insert(base.copy(content = Content.MEDIA, body = e.body?.takeIf { it.isNotBlank() }, senderName = name, raw = null))
      }
      Envelope.Kind.RENAME -> {
        val newName = e.body?.trim()?.take(MAX_NAME).orEmpty()
        if (newName.isEmpty()) return
        insert(base.copy(content = Content.SYSTEM, senderName = name, body = "$name renamed the group to \u201C$newName\u201D"))
        val chat = store.chat(dto.channelId) ?: return
        val cursor = dto.cursor.toLongOrNull() ?: 0
        if (cursor >= chat.nameCursor) store.upsertChat(chat.copy(sharedName = newName, nameCursor = cursor, title = if (chat.direct) chat.title else newName))
      }
      else -> if (ControlKind.isControl(e.kind)) applyControl(e, dto, base.copy(senderName = name)) // else: unknown kind from a newer app: ignore, keep syncing.
    }
  }

  /** A device-control message: stored as a CONTROL row; `hello` (the command list) is kept but not shown. */
  private suspend fun applyControl(e: Envelope, dto: MessageDto, base: ChatMessage) {
    val d = e.data ?: return
    val control = ControlCodec.parse(e.kind, d, base.mine) ?: return
    if (control is Control.Card) return applyCard(control, ControlCodec.raw(e.kind, CardCodec.ordered(d)), base)
    insert(base.copy(
      content = Content.CONTROL, body = ControlCodec.summary(control).take(2000),
      raw = ControlCodec.raw(e.kind, d), hidden = e.kind == ControlKind.HELLO,
    ))
  }

  /** A card with a known id replaces that one where it stands (like an edit), unless it is older. Only its own sender can. */
  private suspend fun applyCard(card: Control.Card, raw: String, base: ChatMessage) {
    val body = ControlCodec.summary(card).take(2000)
    val shown = store.messageByRawStart(base.chatId, base.senderDeviceId, CardCodec.rawStart(card.id))
    if (shown == null) return insert(base.copy(content = Content.CONTROL, body = body, raw = raw, hidden = false))
    val rev = (ControlCodec.parseRaw(shown.raw) as? Control.Card)?.rev ?: 0
    if (card.rev > rev) store.upsertMessage(shown.copy(body = body, raw = raw))
  }

  private suspend fun insert(message: ChatMessage) {
    store.upsertMessage(message)
    val sid = message.serverId ?: return
    val ops = store.pendingOps(sid)
    if (ops.isEmpty()) return
    var current = message
    for (op in ops) current = applyOp(op, current)
    store.deletePendingOps(sid)
  }

  /** Applies [op] to [target]; returns the target as stored afterwards. */
  suspend fun applyOp(op: PendingOp, target: ChatMessage): ChatMessage {
    val sameSender = op.senderDeviceId == target.senderDeviceId
    return when (op.kind) {
      Envelope.Kind.EDIT -> if (sameSender && !target.deleted) {
        target.copy(body = op.body.orEmpty(), edited = true, raw = if (target.content == Content.TEXT) null else target.raw).also { if (it != target) store.upsertMessage(it) }
      } else target
      Envelope.Kind.DELETE -> if (sameSender) {
        dropAttachment(target.localId)
        target.copy(body = null, deleted = true, raw = null).also { if (it != target) store.upsertMessage(it) }
      } else target
      Envelope.Kind.REACT -> {
        val sid = target.serverId ?: return target
        if (op.emoji.isNullOrEmpty()) store.removeReaction(sid, op.senderDeviceId)
        else store.setReaction(Reaction(op.chatId, sid, op.senderDeviceId, op.senderName, op.emoji))
        target
      }
      else -> target
    }
  }

  /** Removes a message's file from this phone (deleted for everyone, or just for me). */
  suspend fun dropAttachment(messageLocalId: String) {
    val a = store.attachment(messageLocalId) ?: return
    a.path?.let { runCatching { media?.delete(it) } }
    store.deleteAttachment(messageLocalId)
  }
}
