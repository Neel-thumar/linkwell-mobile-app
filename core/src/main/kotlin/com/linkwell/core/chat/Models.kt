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
  /** Group name set by a member with a `name` op (shown instead of the hub channel name). */
  val sharedName: String? = null,
  /** Hub cursor of the `name` op that set [sharedName]; a newer op wins. */
  val nameCursor: Long = 0,
) {
  companion object {
    /** Name prefix for one-to-one chats, so every device can tell them apart. */
    const val DIRECT_PREFIX = "Direct · "

    /**
     * Hub channel name for a new direct chat: "Direct · alice #3f9a". The tag keeps
     * names unique, because the hub refuses two channels with the same name per owner.
     */
    fun directName(creator: String): String =
      DIRECT_PREFIX + creator + " #" + java.util.UUID.randomUUID().toString().take(4)

    /** The creator's name from a direct chat's channel name (works with and without the tag). */
    fun directCreator(channelName: String): String =
      channelName.removePrefix(DIRECT_PREFIX).replace(Regex(" #[0-9a-f]{4}$"), "")
  }
}

/** SYSTEM: an event shown as a centered note (group renamed), [ChatMessage.body] is its text. MEDIA: a photo, voice note or file ([Attachment]); [ChatMessage.body] is the caption. CONTROL: a device-control message (menu, reply, job card...); [ChatMessage.raw] holds `{"k","d"}`, [ChatMessage.body] a one-line summary. */
enum class Content { TEXT, LOCKED, TOO_NEW, OTHER, SYSTEM, MEDIA, CONTROL }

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
  /** Original payload JSON for LOCKED messages (opened once the key arrives), the `{"k","d"}` of a CONTROL message, or `{"via","say"}` of a TEXT message ([com.linkwell.core.voice.VoiceText]). */
  val raw: String? = null,
  /**
   * Mine, and surely never left this phone: goes out by itself when the hub can be reached.
   * [state] is SENDING meanwhile (so code that only knows the three states shows a clock).
   */
  val queued: Boolean = false,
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
) {
  companion object {
    /** [kind] and [ref] prefix of a "delete for me" that can still be undone (never sent, never from the hub). */
    const val LOCAL_DELETE = "local-delete"
    fun localDelete(m: ChatMessage) = "$LOCAL_DELETE:${m.localId}".let { PendingOp(it, m.chatId, it, LOCAL_DELETE, "", "", null, null) }
  }
}
