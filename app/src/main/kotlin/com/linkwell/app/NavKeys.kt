package com.linkwell.app

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

// Every destination of the app. Behaviour (what back and "done" do) is in Navigation.kt; the screens are described in
// _context/redesign-screens.md.
//
// RULE: a key holds ids and choices only. Android may write the back stack to saved state, so a code, link, chat key,
// password or message text never goes into a key:
//  - code screens make their own code and keep it in memory (MyCodeKey, ChatCodeKey, PhoneCodeKey, InviteKey, ComputerSetupKey);
//  - scanned links wait in AppContainer.pendingChatCode / pendingAgentLink / pendingSignUp / newGooglePerson
//    (JoinChatKey, AgentJoinKey, SignUpKey, GoogleNameKey);
//  - other content waits in [Handoff], the key has only its ticket (SendPreviewKey, ShareKey).
// NavKeysTest checks this.

// ---- Signed out ----
/** "Private chats with people you know." The first decision. Root of the signed-out stack. */
@Serializable data object StartKey : NavKey
@Serializable data object SignUpKey : NavKey
/** "I already use LinkWell": scan from my other phone, or password. */
@Serializable data object SignInKey : NavKey

/** After Google, for a new person: choose a username. The ticket waits in AppContainer.newGooglePerson. */
@Serializable data object GoogleNameKey : NavKey

// ---- Home and connecting ----
@Serializable data object ChatsKey : NavKey
@Serializable data object ArchivedKey : NavKey
/** The question after scanning a chat code ("Chat with Priya?"). Also works signed out ("First, set up your account"). */
@Serializable data object JoinChatKey : NavKey
@Serializable data object NewGroupKey : NavKey
/** "Let your friend scan this": reuses or makes the one waiting chat. */
@Serializable data object MyCodeKey : NavKey
/** The code of an existing chat or group. [justMade]: right after "Create group" or a new chat key; Done then opens the chat. */
@Serializable data class ChatCodeKey(val chatId: String, val justMade: Boolean = false) : NavKey
/** "Scan with your new phone", ten minutes. */
@Serializable data object PhoneCodeKey : NavKey
/** "Invite someone new": sign-up links for people without an account. The links stay in the screen's memory. */
@Serializable data object InviteKey : NavKey
/** Pick a chat for shared or forwarded text; the ticket leads to a [ShareContent]. Make it with [shareKey]. */
@Serializable data class ShareKey(override val ticket: String) : NavKey, HasTicket

// ---- A chat ----
/**
 * [focus]: local id of a message to scroll to and flash (from search or starred). [visit] makes each such visit a screen of its own:
 * two equal keys would share one view model, and the second one would not jump. Make it with [messageKey].
 */
@Serializable data class ChatKey(val chatId: String, val focus: String? = null, val visit: Long = 0) : NavKey
fun messageKey(chatId: String, localId: String) = ChatKey(chatId, localId, System.nanoTime())
/** Picked photos or a file before sending; the ticket leads to a [SendContent]. */
@Serializable data class SendPreviewKey(val chatId: String, override val ticket: String) : NavKey, HasTicket
@Serializable data class ChatInfoKey(val chatId: String) : NavKey
/** Privacy in plain words, with the chat key tools behind Advanced. [enterKey] opens "Type a chat key" at once. */
@Serializable data class ChatPrivacyKey(val chatId: String, val enterKey: Boolean = false) : NavKey
/** Full-screen photo of message [localId]. */
@Serializable data class MediaKey(val chatId: String, val localId: String) : NavKey
@Serializable data class MediaFilesKey(val chatId: String) : NavKey
/** Starred messages of one chat, or of all chats when [chatId] is null. */
@Serializable data class StarredKey(val chatId: String? = null) : NavKey
/** Chat wallpaper; [chatId] null = the default for all chats. */
@Serializable data class WallpaperKey(val chatId: String? = null) : NavKey

// ---- Voice mode ----
/** Talk to a chat and hear its answers. [chatId] null: the chat chosen before, or the question which one. */
@Serializable data class VoiceKey(val chatId: String? = null) : NavKey
@Serializable data object VoiceSettingsKey : NavKey

// ---- You ----
@Serializable data object YouKey : NavKey
/** Three steps, then [PhoneCodeKey]. */
@Serializable data object AddPhoneKey : NavKey
@Serializable data object PhonesKey : NavKey
@Serializable data object LookKey : NavKey
@Serializable data object PrivacyKey : NavKey
@Serializable data object NotificationsKey : NavKey
@Serializable data object StorageKey : NavKey
@Serializable data object AdvancedKey : NavKey
@Serializable data class HelpKey(val topic: HelpTopic? = null) : NavKey
@Serializable enum class HelpTopic { Alerts, Codes, Ticks, LostPhone, Privacy, Calls }
/** About LinkWell and updates. */
@Serializable data object UpdateKey : NavKey
@Serializable data object SignOutKey : NavKey

// ---- AI chats and computer ----
/** The list of AI chats. Works signed out. */
@Serializable data object AgentRoomsKey : NavKey
@Serializable data class AgentRoomKey(val key: String) : NavKey
/** The question after opening an AI chat's phone link (it waits in AppContainer.pendingAgentLink). */
@Serializable data object AgentJoinKey : NavKey
/** "Connect a computer": name, then the numbered steps with the one-time code. [chatId]: set up the computer of this chat again, instead of a new one. */
@Serializable data class ComputerSetupKey(val chatId: String? = null) : NavKey

/** The computers whose terminal this phone opens, and adding one. */
@Serializable data object ComputersKey : NavKey
@Serializable data class TerminalKey(val computerId: String) : NavKey

// ---- Handing content over without writing it down ----

/** A key whose content is in [Handoff]. */
interface HasTicket { val ticket: String }

/**
 * Content for a screen, in memory only. Gone after Android ends the app: the screen's entry then goes back.
 * Navigation drops what no key on the stack refers to anymore.
 */
object Handoff {
  private val items = ConcurrentHashMap<String, Any>()
  fun put(content: Any): String = UUID.randomUUID().toString().also { items[it] = content }
  fun get(ticket: String): Any? = items[ticket]
  fun keepOnly(tickets: Set<String>) { items.keys.retainAll(tickets) }
}

/** Text on its way to a chat. [forward]: from inside LinkWell; the picker then ends with "Another app". [cut]: it was longer. */
class ShareContent(val text: String, val forward: Boolean, val cut: Boolean = false)
fun shareKey(text: String, forward: Boolean, cut: Boolean = false): ShareKey = ShareKey(Handoff.put(ShareContent(text, forward, cut)))

private const val MAX_SHARED = 4000
const val SHARED_CUT = "The text was too long. Only its first $MAX_SHARED characters are here."
/** The part of a text from another app that LinkWell takes. Never ends in half an emoji. */
fun shortened(text: String): String = if (text.length <= MAX_SHARED) text else text.take(MAX_SHARED).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }

/** What was picked in a chat, before the Send tap. [caption]: the draft so far. [replyTo]: server id of the message being answered. */
class SendContent(val uris: List<android.net.Uri>, val photos: Boolean, val caption: String = "", val replyTo: String? = null)
fun sendPreviewKey(chatId: String, content: SendContent): SendPreviewKey = SendPreviewKey(chatId, Handoff.put(content))

/** One sentence for the next time a chat opens ("Some older messages can't be opened on this phone."), left by the screen that led there. */
object ArrivalNote {
  private val notes = ConcurrentHashMap<String, String>()
  fun leave(chatId: String, text: String) { notes[chatId] = text }
  fun take(chatId: String): String? = notes.remove(chatId)
}

const val SOME_STAY_LOCKED = "Some older messages can't be opened on this phone."
