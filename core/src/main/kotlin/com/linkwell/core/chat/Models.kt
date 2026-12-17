package com.linkwell.core.chat

/**
 * A chat as the app knows it: the hub channel plus local state.
 * The phone is the real history; the hub keeps only the newest messages.
 */
data class Chat(
  val id: String,
  /** Hub channel type: "json" (our protocol) or "chat" (plain text). */
  val type: String,
  val name: String,
  val encrypted: Boolean,
  val readOnly: Boolean = false,
  /** One-to-one chat (name starts with [DIRECT_PREFIX]). */
  val direct: Boolean = false,
  /** Shown in the list: other person's name for direct chats, else [name]. */
  val title: String = name,
  /** Highest hub cursor stored locally; null = never synced. */
  val syncCursor: String? = null,
  /** Cursor to fetch older messages with `before=`; null = nothing older on the hub. */
  val olderCursor: String? = null,
  /** Up to which cursor this device has read (local, drives unread counts). */
  val readCursor: Long = 0,
  /** Highest cursor another device has read (drives read ticks). */
  val othersReadCursor: Long = 0,
  /** The hub no longer lists this chat for our device (left, removed, disabled). */
  val gone: Boolean = false,
) {
  companion object {
    /** Name prefix for one-to-one chats, so every device can tell them apart. */
    const val DIRECT_PREFIX = "Direct · "
  }
}

enum class Content { TEXT, LOCKED, TOO_NEW, OTHER }

enum class SendState { SENDING, SENT, FAILED }

data class ChatMessage(
  /** Stable local id (also used before the hub assigns [serverId]). */
  val localId: String,
  val serverId: String?,
  val chatId: String,
  val cursor: Long?,
  val senderDeviceId: String,
  val senderName: String,
  val mine: Boolean,
  val body: String?,
  val content: Content = Content.TEXT,
  /** Hub id of the message this replies to. */
  val replyTo: String? = null,
  val createdAt: String,
  val edited: Boolean = false,
  /** Deleted for everyone by its sender. */
  val deleted: Boolean = false,
  /** Deleted only on this phone. */
  val hidden: Boolean = false,
  val state: SendState = SendState.SENT,
  /** Original payload JSON, kept only for LOCKED messages so they can be opened once the key arrives. */
  val raw: String? = null,
)

data class Reaction(val chatId: String, val messageId: String, val deviceId: String, val senderName: String, val emoji: String)

/** An edit/delete/react whose target message is not stored (yet). Applied when it arrives. */
data class PendingOp(
  val serverId: String,
  val chatId: String,
  val ref: String,
  val kind: String,
  val senderDeviceId: String,
  val senderName: String,
  val body: String?,
  val emoji: String?,
)
