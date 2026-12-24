package com.linkwell.core.account

import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.AccountApi
import com.linkwell.core.hub.AppSessionDto
import com.linkwell.core.hub.DeviceApi
import com.linkwell.core.hub.DeviceDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.hub.PublicApi
import com.linkwell.core.hub.SignUpInviteDto
import com.linkwell.core.links.QrLink
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.terminal.PairedComputer
import com.linkwell.core.terminal.Pairing
import com.linkwell.core.terminal.PhoneKey
import com.linkwell.core.terminal.sshLine
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The user needs a password sign-in for this (phone was added by QR). */
class NeedsAccountException(message: String = "Sign in to do this.") : Exception(message)

/** The login is valid, or the code real, but it belongs to another account than this phone's. Nothing was changed. */
class DifferentAccountException(message: String = "That is a different account. This phone's chats belong to another one.") : Exception(message)

/** The code was made on another server than the one this phone uses. */
class OtherServerException(val server: String) : Exception("This code is for another LinkWell server.")

/** The group owner has to approve first; the request was filed. */
class ApprovalNeededException : Exception("Your request was sent. The group's owner has to approve it first.")

/** A chat's code as shown on screen. [qr] holds secrets: draw it, never log or share it. */
data class ChatCode(val chatId: String, val qr: String, val expiresAt: Long)

/** An invite this phone made and can show again. [solo]: made while nobody else was in the two-person chat. */
data class SavedInvite(val token: String, val expiresAt: Long, val solo: Boolean)

/** Keeps the invites this phone made (they are secrets), because the hub shows a token once and allows 20 live ones per chat. */
interface InviteStore {
  suspend fun get(chatId: String): SavedInvite?
  suspend fun put(chatId: String, invite: SavedInvite?)
}

/** Something made on the hub that is of no use unless the flow that made it is finished. */
data class Leftover(val id: String, val kind: Kind, /** Phone time; until then somebody may still use it. */ val until: Long = 0) {
  enum class Kind {
    /** A device made for a phone: useless when nobody redeemed its code in time. */
    PHONE,
    /** A device made for a script whose chat could not be finished. */
    COMPUTER,
    /** A chat that was not finished. */
    CHAT,
  }
}

/** Remembers [Leftover]s across a kill. Holds no secrets. */
interface LeftoverStore {
  suspend fun all(): List<Leftover>
  suspend fun put(leftover: Leftover)
  suspend fun remove(id: String)
}

private class MemoryLeftovers : LeftoverStore {
  private val map = java.util.concurrent.ConcurrentHashMap<String, Leftover>()
  override suspend fun all() = map.values.toList()
  override suspend fun put(leftover: Leftover) { map[leftover.id] = leftover }
  override suspend fun remove(id: String) { map.remove(id) }
}

/** The code another phone scans to join this account. [qr] holds secrets: draw it, never log or share it. [expiresAt] in this phone's time. */
data class PhoneCode(val qr: String, val expiresAt: Long, val deviceId: String)

/** The chat has no computer of this account, so there is nothing to set up again. */
class NoComputerException : Exception("This chat has no computer of yours.")

private class MemoryInvites : InviteStore {
  private val map = java.util.concurrent.ConcurrentHashMap<String, SavedInvite>()
  override suspend fun get(chatId: String) = map[chatId]
  override suspend fun put(chatId: String, invite: SavedInvite?) { if (invite == null) map.remove(chatId) else map[chatId] = invite }
}

/** Another phone gets no more messages, but ending its account sign-in failed: it may still start chats. */
class HalfSignedOut(cause: Throwable) : Exception(cause)

/** What came of a Google sign-in. */
sealed interface GoogleResult {
  data class SignedIn(val identity: Identity) : GoogleResult
  /** No account uses this Google account yet: ask for a username, then [AccountFlows.googleSignUp]. [ticket] is a secret and works for 15 minutes. */
  class NewPerson(val ticket: String, val suggestedUsername: String) : GoogleResult
}

enum class ChatRole { OWNER, MEMBER, READ_ONLY }

/** Hub, account and device APIs of one server, as one object. */
typealias Hub = OkHttpHub

/**
 * Setup and management flows that need the account (not just the device token).
 * With an app token (hubs with `app-sessions`) every account call sends it as bearer;
 * a 401 means the app session ended, so [onAccountSignedOut] asks the user to sign in again.
 * Older hubs: opens the 8-hour cookie session lazily with the stored password and once more on 401.
 */
class AccountFlows(
  private val hub: Hub,
  private val identity: () -> Identity?,
  private val keys: ChatKeys,
  private val caps: () -> HubCapabilities = { HubCapabilities.CURRENT },
  private val onAccountSignedOut: () -> Unit = {},
  private val invites: InviteStore = MemoryInvites(),
  private val now: () -> Long = System::currentTimeMillis,
  private val leftovers: LeftoverStore = MemoryLeftovers(),
  /** A chat this phone just made or joined: nothing is written in it yet, so its messages cannot say how new it is. */
  private val onNewChat: (chatId: String) -> Unit = {},
  private val signUpTokens: SignUpTokens = MemorySignUpTokens(),
) {
  private val sessionLock = Mutex()

  private suspend fun <T> withSession(block: suspend (AccountApi) -> T): T {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    if (id.appToken != null) {
      return try {
        block(hub)
      } catch (e: HubException.Unauthorized) {
        // An answer to a request from before "sign in again" says nothing about the new session.
        if (identity()?.appToken == id.appToken) onAccountSignedOut()
        throw e
      }
    }
    val password = id.password ?: throw NeedsAccountException()
    sessionLock.withLock { if (!hub.hasAccountSession) hub.login(id.username, password) }
    return try {
      block(hub)
    } catch (e: HubException.Unauthorized) {
      sessionLock.withLock { hub.login(id.username, password) }
      block(hub)
    }
  }

  /** Creates an encrypted chat with our protocol and returns its id. */
  suspend fun createChat(name: String, direct: Boolean): String {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val channelName = if (direct) Chat.directName(id.username) else name.trim()
    return making.withLock { orNothing { withSession { newChat(it, id, channelName).id } } }
  }

  /**
   * [computer]: a device to put into the chat before this phone. Its chat gets a number behind the name when the
   * name is taken (the hub counts deleted chats too, which this phone does not know). Call with [making].
   */
  private suspend fun newChat(api: AccountApi, id: Identity, name: String, computer: String? = null): ChannelDto {
    val c = caps()
    suspend fun create(title: String) = api.createChannel(ChannelFormat.TYPE_JSON, title, c.maxRetention, c.maxPayloadBytes)
    var ch: ChannelDto? = null
    var n = 1
    while (ch == null) {
      val title = if (n == 1) name else "${name.take(56)} $n"
      ch = try { create(title) } catch (e: HubException.BadRequest) { if (computer == null || ++n > 20) throw e else null }
    }
    val unfinished = Leftover(ch.id, Leftover.Kind.CHAT)
    leftovers.put(unfinished)
    // Save the key before turning encryption on, so a crash cannot leave a chat nobody can read.
    val key = Enc1Key.generate()
    keys.save(ch.id, key)
    api.setChannelEncrypted(ch.id, true)
    if (c.keyId) runCatching { api.setChannelKeyId(ch.id, key.keyId) }
    computer?.let { api.assignDevice(it, ch.id) }
    // Last, and no longer a leftover from here: once this phone has the chat, a kill must never cost it.
    leftovers.remove(ch.id)
    try {
      api.assignDevice(id.deviceId, ch.id)
      onNewChat(ch.id)
    } catch (e: Exception) {
      withContext(NonCancellable) { leftovers.put(unfinished) }
      throw e
    }
    return ch
  }

  // ---- what is left when something is not finished ----

  /** Held while something is made, so that [tidy] does not take it for a leftover. */
  private val making = Mutex()

  /** Runs [block]; when it fails, takes back what it had made on the hub (now, or with the next [tidy]). */
  private suspend fun <T> orNothing(block: suspend () -> T): T {
    val before = leftovers.all().mapTo(HashSet()) { it.id }
    return try {
      block()
    } catch (e: Exception) {
      withContext(NonCancellable) { runCatching { cleanUp(failed = leftovers.all().mapTo(HashSet()) { it.id } - before) } }
      throw e
    }
  }

  /**
   * Switches off what was made on the hub and never used: devices whose code ran out before anyone scanned
   * it, and chats that could not be finished. Usually asks the hub nothing. Call now and then; throws
   * [HubException] when the hub cannot be asked (the rest waits for the next time).
   */
  suspend fun tidy() {
    if (identity()?.canManage != true || !making.tryLock()) return
    try { cleanUp() } finally { making.unlock() }
  }

  /** [replaced]: also phone codes that still work. [failed]: chats that go even if this phone was put into them a moment ago. */
  private suspend fun cleanUp(replaced: Boolean = false, failed: Set<String> = emptySet()) {
    for (x in leftovers.all()) {
      try {
        when (x.kind) {
          Leftover.Kind.PHONE -> {
            // A time far ahead: the phone's clock was changed.
            if (!replaced && now() < x.until && x.until - now() < 2 * codeLife()) continue
            withSession { if (it.credentials(x.id).isEmpty()) it.disableDevice(x.id) }
          }
          Leftover.Kind.COMPUTER -> withSession { it.disableDevice(x.id) }
          Leftover.Kind.CHAT -> if (x.id in failed || hub.session().channels.none { it.id == x.id }) {
            withSession { it.disableChannel(x.id) }
            keys.remove(x.id)
          }
        }
      } catch (e: HubException) {
        // Gone or refused for good. Anything else may work the next time.
        if (e !is HubException.NotFound && e !is HubException.Conflict && e !is HubException.BadRequest) throw e
      }
      leftovers.remove(x.id)
    }
  }

  private fun codeLife() = caps().pairingCodeMinutes * 60_000L

  // ---- computers ----

  /**
   * Everything a person types into a script to connect it to its chat. Contains secrets: show it, never log or share it as text.
   * [pairingCode] works once, until [expiresAt] (this phone's time); then [newScriptCode] makes another.
   */
  data class ScriptSetup(
    val chatId: String, val title: String, val server: String, val pairingCode: String, val key: String, val phoneDeviceId: String,
    val expiresAt: Long = 0,
  )

  /**
   * A new encrypted chat for a script on a computer: also makes the script's own device (read and send only,
   * never chat management), assigns it to the chat and gives a one-time pairing code (10 minutes).
   * When it fails halfway, what it had made is switched off again.
   */
  suspend fun createScriptChat(name: String): ScriptSetup {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val title = name.trim().ifEmpty { "My computer" }
    return making.withLock {
      orNothing {
        withSession { api ->
          // The chat comes last: until then there is nothing anyone could see.
          val device = api.createDevice(scriptName(title))
          leftovers.put(Leftover(device.id, Leftover.Kind.COMPUTER))
          val (code, until) = scriptCode(api, device.id)
          val chat = newChat(api, id, title, computer = device.id)
          val chatId = chat.id
          val key = requireNotNull(keys.key(chatId)) { "The chat key is missing" }
          leftovers.remove(device.id)
          ScriptSetup(chatId, chat.name, id.server, code, key.encoded, id.deviceId, until)
        }
      }
    }
  }

  private fun scriptName(title: String) = "$title script".take(60)

  private suspend fun scriptCode(api: AccountApi, deviceId: String): Pair<String, Long> {
    // Counted from before the request, by this phone's clock: never promises more time than there is.
    val asked = now()
    // Scopes in the pairing code exist only on hubs with `channel-manage`; older hubs give the default read+send scopes.
    return api.pairingCode(deviceId, if (caps().channelManage) SCRIPT_SCOPES else null).code to asked + codeLife()
  }

  /** The computer of [chat], when it belongs to this account: then [newScriptCode] can connect it (again). Asks the hub. */
  suspend fun computerOf(chat: Chat): DeviceDto? = withSession { computerOf(it, chat) }

  private suspend fun computerOf(api: AccountApi, chat: Chat): DeviceDto? {
    val here = api.assignments(chat.id).map { it.deviceId }.toSet() - identity()?.deviceId
    val scripts = api.devices().filter { it.id in here && (it.name.endsWith(" script") || it.name == scriptName(chat.title)) }
    return scripts.firstOrNull { it.status == "active" } ?: scripts.firstOrNull()
  }

  /**
   * A new one-time code for the computer of an existing chat: the first one ran out, or the script has to be
   * set up again. Chat, key and device stay the same. A computer that was switched off is switched on again
   * (its old token stays dead). The hub allows three unused codes at a time, else [HubException.BadRequest].
   */
  suspend fun newScriptCode(chat: Chat): ScriptSetup {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val key = keys.key(chat.id) ?: throw IllegalStateException("This phone can't open this chat yet")
    return withSession { api ->
      val device = computerOf(api, chat) ?: throw NoComputerException()
      if (device.status != "active") api.enableDevice(device.id)
      val (code, until) = scriptCode(api, device.id)
      ScriptSetup(chat.id, chat.title, id.server, code, key.encoded, id.deviceId, until)
    }
  }

  /**
   * Pairs with the computer whose terminal code was scanned: gives it a device on this account (unless it has one)
   * and this phone's key. Save the result: only the code had what is in it. When it fails, the new device is
   * switched off again. [HubException.NotFound]: the code ran out or was used, the computer has to show a new one.
   */
  suspend fun connectComputer(link: QrLink.Computer, phoneKey: PhoneKey, phoneName: String): PairedComputer {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    checkServer(link, id)
    suspend fun answer(code: String?, device: String?) = hub.answerTerminalLink(link.linkId, Pairing.seal(link.secret, Pairing.Payload(code, device, phoneKey.sshLine(), phoneName.trim().take(60))))
    link.deviceId?.let { known ->
      answer(null, null)
      return Pairing.computer(link, known, id.server)
    }
    return making.withLock {
      orNothing {
        withSession { api ->
          val device = api.createDevice(link.name)
          leftovers.put(Leftover(device.id, Leftover.Kind.COMPUTER))
          answer(api.pairingCode(device.id, TERMINAL_SCOPES).code, device.id)
          leftovers.remove(device.id)
          Pairing.computer(link, device.id, id.server)
        }
      }
    }
  }

  /** QR text that lets one person (direct) or anyone with it (group) join the chat. */
  suspend fun inviteQr(chat: Chat): String = inviteCode(chat).qr

  /**
   * The chat's code. An invite made earlier is shown again while it is valid, unless [fresh]. A two-person
   * chat's invite works once, so one made while waiting is not reused after someone joined.
   */
  suspend fun inviteCode(chat: Chat, fresh: Boolean = false): ChatCode {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val solo = chat.direct && chat.title == id.username
    val invite = invites.get(chat.id)?.takeIf { !fresh && it.solo == solo && it.expiresAt - now() > REUSE_MARGIN_MS } ?: run {
      val days = caps().inviteDays
      val token = withSession { it.createInvite(chat.id, maxUses = if (chat.direct) 1 else null, ttlDays = days, history = "all") }
      SavedInvite(token, now() + days * 24 * 60 * 60_000L, solo).also { invites.put(chat.id, it) }
    }
    return ChatCode(chat.id, QrLink.join(id.server, invite.token, keys.key(chat.id)?.encoded, chat.direct), invite.expiresAt)
  }

  /** Joins a chat from a scanned invite. Returns the chat id. */
  suspend fun join(link: QrLink.Join): String = accept(link).chatId

  data class Accepted(val chatId: String, val alreadyMember: Boolean)

  /**
   * Accepts a scanned invite; as a member already, the hub does not use it up. The key in the code is
   * saved at once (it cannot be fetched again), but next to a key this phone has it is only kept for
   * reading: [com.linkwell.core.chat.ChatEngine.addKey] decides which one is current.
   */
  suspend fun accept(link: QrLink.Join): Accepted {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    checkServer(link, id)
    return withSession { api ->
      val r = api.acceptInvite(link.inviteToken)
      val chatId = r.channelId
      if (r.status == "pending" || chatId == null) throw ApprovalNeededException()
      link.key?.let(Enc1Key::parse)?.let { keys.saveOlder(chatId, it) }
      api.assignDevice(id.deviceId, chatId)
      if (r.status != "already_member") onNewChat(chatId)
      Accepted(chatId, r.status == "already_member")
    }
  }

  /**
   * Chat keys from another phone of this account, out of the code its "Add another phone" shows.
   * That code stands for a new device; it is redeemed and switched off at once, so it takes no slot.
   * With an account session here that also proves the code is this account's; without one, the
   * username in the code has to do.
   */
  suspend fun keysFromPhone(link: QrLink.Pair, deviceApi: (String) -> DeviceApi): Map<String, Enc1Key> {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    checkServer(link, id)
    if (!link.username.equals(id.username, ignoreCase = true)) throw DifferentAccountException()
    // Without an account session only the new device itself can switch itself off (scope `device:write`).
    if (!id.canManage && !(caps().deviceSignOut && caps().channelManage)) throw NeedsAccountException()
    val made = hub.pair(link.code)
    val device = deviceApi(made.token)
    if (id.canManage) {
      try {
        val deviceId = device.session().device.id
        withSession { it.disableDevice(deviceId) }
      } catch (e: HubException) {
        runCatching { device.signOutDevice() }
        throw if (e is HubException.NotFound) DifferentAccountException() else e
      }
    } else device.signOutDevice()
    return link.keys.mapNotNull { (chatId, k) -> Enc1Key.parse(k)?.let { chatId to it } }.toMap()
  }

  private fun checkServer(link: QrLink, id: Identity) {
    val server = link.server ?: return
    fun norm(s: String) = s.trim().trimEnd('/').lowercase()
    if (norm(server) != norm(id.server)) throw OtherServerException(server)
  }

  /** My role in [chatId], from the hub; null when it does not list me. */
  suspend fun role(chatId: String): ChatRole? {
    val id = identity() ?: return null
    val role = if (id.canManage) withSession { it.channels() }.firstOrNull { it.id == chatId }?.role
    else hub.members(chatId).firstOrNull { it.username == id.username }?.role
    return when (role) { null -> null; "owner" -> ChatRole.OWNER; "readonly" -> ChatRole.READ_ONLY; else -> ChatRole.MEMBER }
  }

  /** All devices of this account: phones and computers, switched-off ones included. */
  suspend fun devices(): List<DeviceDto> = withSession { it.devices() }

  /** Switches another phone or computer off: it gets no more messages. That also ends an account sign-in linked to it; others need [revokeAppSession]. */
  suspend fun disableDevice(deviceId: String) = withSession { it.disableDevice(deviceId) }

  /** Makes a new device on this account and returns the QR another phone scans to become it. */
  suspend fun addDeviceQr(newDeviceName: String): String = phoneCode(newDeviceName).qr

  /**
   * Like [addDeviceQr], with the time the code works until. A code made earlier that nobody scanned stops
   * working: its device is switched off. One that was scanned keeps its phone.
   */
  suspend fun phoneCode(newDeviceName: String): PhoneCode {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    return making.withLock {
      try { cleanUp(replaced = true) } catch (e: HubException.Unauthorized) { throw e } catch (e: HubException) { /* the next time */ }
      orNothing {
        withSession { api ->
          val device = api.createDevice(newDeviceName)
          leftovers.put(Leftover(device.id, Leftover.Kind.PHONE)) // until 0: goes at once if this fails
          for (ch in api.channels()) runCatching { api.assignDevice(device.id, ch.id) }
          val asked = now()
          // With `channel-manage` the new phone may also manage chats (leave, remove, delete) without a password.
          val code = api.pairingCode(device.id, if (caps().channelManage) PAIRED_SCOPES else null).code
          // The hub's time runs out a little later than ours: a minute more, so that nobody is cut off while scanning.
          leftovers.put(Leftover(device.id, Leftover.Kind.PHONE, asked + codeLife() + 60_000))
          // Chat keys travel in the QR (never through the hub), so the new phone can read encrypted chats.
          PhoneCode(QrLink.pair(id.server, code, keys.all().mapValues { it.value.encoded }, id.username), asked + codeLife(), device.id)
        }
      }
    }
  }

  /**
   * Chat management: with the account session when this phone has one, else (hub feature `channel-manage`)
   * with the device token, which works only if its pairing code was made with the `channel:manage` scope.
   */
  private suspend fun <T> managing(viaAccount: suspend (AccountApi) -> T, viaDevice: suspend () -> T): T {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    if (id.canManage) return withSession(viaAccount)
    if (!caps().channelManage) throw NeedsAccountException()
    return try {
      viaDevice()
    } catch (e: HubException.Forbidden) {
      throw NeedsAccountException("This phone was added without permission to manage chats. Add it again from your main phone, or sign in here with your password.")
    }
  }

  suspend fun leave(chatId: String) = managing({ it.leaveChannel(chatId) }, { hub.deviceLeave(chatId) })

  /** Owner: removes someone from a group. They stop getting messages (they keep their own copy). */
  suspend fun removeMember(chatId: String, accountId: String) = managing({ it.removeMember(chatId, accountId) }, { hub.deviceRemoveMember(chatId, accountId) })

  /** Owner: [readOnly] true lets the member read but not send. */
  suspend fun setReadOnly(chatId: String, accountId: String, readOnly: Boolean) {
    val role = if (readOnly) "readonly" else "member"
    managing({ it.setMemberRole(chatId, accountId, role) }, { hub.deviceSetRole(chatId, accountId, role) })
  }

  /** Owner: deletes the chat for everyone by switching the channel off. The owner cannot "leave" on the hub. */
  suspend fun deleteForEveryone(chatId: String) = managing({ it.disableChannel(chatId) }, { hub.deviceDisable(chatId) })

  /** Tells the hub which key the chat uses now (feature `key-id`), so members can see "key changed". Best effort. */
  suspend fun publishKeyId(chatId: String, keyId: String) {
    if (!caps().keyId) return
    runCatching { managing({ it.setChannelKeyId(chatId, keyId) }, { hub.deviceSetKeyId(chatId, keyId) }) }
  }

  /**
   * Makes a new key for [chatId] and switches this phone to it. On hubs with `key-id` the hub hears of it
   * first: a key it does not know would look outdated to everyone who scans it. Only the owner may do that.
   * Throws when the old key stays in force.
   *
   * Safe to stop at any step: the new key is stored as pending before the hub is told. If the answer gets
   * lost, or the app is killed, the next refresh of the chat list settles which key is current by what the
   * hub names ([ChatKeys.settle]). Calling this again first uses a pending key instead of making another.
   */
  suspend fun makeNewKey(chatId: String) {
    if (!caps().keyId) { keys.save(chatId, Enc1Key.generate()); return }
    val pending = keys.pendingKeyId(chatId)?.let { id -> keys.history(chatId).firstOrNull { it.keyId == id } }
    val key = pending ?: Enc1Key.generate().also { keys.saveOlder(chatId, it); keys.setPendingKeyId(chatId, it.keyId) }
    try {
      managing({ it.setChannelKeyId(chatId, key.keyId) }, { hub.deviceSetKeyId(chatId, key.keyId) })
    } catch (e: HubException.NotFound) {
      keys.setPendingKeyId(chatId, null)
      throw NeedsAccountException("Only the owner of this chat can make a new key.")
    } catch (e: NeedsAccountException) {
      keys.setPendingKeyId(chatId, null)
      throw e
    } catch (e: HubException) {
      // Perhaps only the answer got lost: ask what the hub names now. If it cannot say, the key stays pending.
      val named = runCatching { hub.session().channels.firstOrNull { it.id == chatId }?.keyId }.getOrNull()
      if (named != key.keyId) throw e
    }
    withContext(NonCancellable) { check(keys.settle(chatId, key.keyId)) { "The new key could not be saved. Please try again." } }
  }

  /** True when this phone can try chat management: it has an account session, or the hub accepts device tokens for it. */
  fun canTryManage(): Boolean = identity()?.canManage == true || caps().channelManage

  /** The account's signed-in phones (app sessions); `current` is this one. Needs `app-sessions`. */
  suspend fun appSessions(): List<AppSessionDto> = withSession { it.appSessions() }

  /** Signs another phone's app session out (it can no longer manage chats). */
  suspend fun revokeAppSession(sessionId: String) = withSession { it.revokeAppSession(sessionId) }

  /**
   * Signs another phone out: first its messages, because that is what matters on a lost phone, then its access to the account.
   * [sessionIds]: only sign-ins that are not linked to [deviceId]; a linked one ends with the device.
   * Throws [HalfSignedOut] when the device is off but a sign-in could not be ended.
   */
  suspend fun signOutPhone(deviceId: String?, sessionIds: List<String>) {
    deviceId?.let { disableDevice(it) }
    for (id in sessionIds) {
      try {
        revokeAppSession(id)
      } catch (e: HubException.NotFound) {
        // Already ended.
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        throw if (deviceId != null) HalfSignedOut(e) else e
      }
    }
  }

  /**
   * Tells the hub that this phone's app session runs on its device, once per session (feature `session-device`): then switching
   * the device off from another phone really signs this one out. Returns the identity to save, or null when there is nothing to
   * do or it did not work; call again later. Quiet on purpose: nobody asked for it, so a 401 does not ask for the password.
   */
  suspend fun linkDevice(): Identity? {
    val id = identity() ?: return null
    if (!caps().sessionDevice || id.appToken == null || id.linked) return null
    return try {
      hub.linkSessionDevice(id.deviceId)
      id.copy(linked = true)
    } catch (e: HubException) {
      null
    }
  }

  // ---- inviting new people (feature `user-invites`) ----

  /** So that a list from before a new invite does not drop its token. */
  private val inviting = Mutex()

  /** The invites that still work, newest first, and how many more there can be. */
  suspend fun signUpInvites(): SignUpInvites = inviting.withLock {
    val r = withSession { it.signUpInvites() }
    val open = r.invites.filter { it.works() }.sortedByDescending { it.createdAt }
    (signUpTokens.ids() - open.mapTo(HashSet()) { it.id }).forEach { signUpTokens.put(it, null) }
    SignUpInvites(open.map { signUpInvite(it, signUpTokens.get(it.id)) }, r.limit, r.remaining)
  }

  /** A new sign-up link for one person. [HubException.Forbidden]: inviting is off or paused; [HubException.Conflict]: none left. */
  suspend fun newSignUpInvite(): SignUpInvite = inviting.withLock {
    val made = withSession { it.createSignUpInvite() }
    // Kept so that it can be shown again. Failing that, it still works now.
    withContext(NonCancellable) { runCatching { signUpTokens.put(made.link.id, made.token) } }
    signUpInvite(made.link, made.token)
  }

  /** The link stops working. If nobody used it, it can be made again. */
  suspend fun takeBackSignUpInvite(inviteId: String) = inviting.withLock {
    try { withSession { it.revokeSignUpInvite(inviteId) } } catch (e: HubException.NotFound) { /* gone already */ }
    signUpTokens.put(inviteId, null)
  }

  private fun SignUpInviteDto.works() =
    revokedAt == null && useCount < maxUses && (runCatching { Instant.parse(expiresAt).toEpochMilli() }.getOrNull()?.let { it > now() } ?: true)

  private fun signUpInvite(dto: SignUpInviteDto, token: String?): SignUpInvite {
    val server = identity()?.server.orEmpty().trimEnd('/')
    return SignUpInvite(dto.id, dto.createdAt, dto.expiresAt, server, token?.let { "$server/signup#$it" })
  }

  /**
   * Hub side of signing out, in the hub's order: disable this device (frees its slot
   * in the 50-device limit), then end the account session. A linked session ended with
   * the device, so its logout answers 401: normal. Best effort: the caller
   * wipes local data even when the hub cannot be reached.
   */
  suspend fun signOut() {
    runCatching { tidy() }
    if (caps().deviceSignOut) runCatching { hub.signOutDevice() }
    runCatching { hub.logout() }
  }

  /**
   * Older identities kept the password for 8-hour cookie sessions. Once the hub has
   * `app-sessions`, trade it for an app token and forget the password.
   * Returns the new identity, or null when there is nothing to do.
   */
  suspend fun upgradeToAppToken(): Identity? {
    val id = identity() ?: return null
    if (!caps().appSessions || id.appToken != null) return null
    val password = id.password ?: return null
    val r = hub.appLogin(id.username, password, label(id.deviceName))
    return id.copy(appToken = r.token, password = null, linked = false)
  }

  companion object {
    /** A code about to expire is not worth showing. */
    private const val REUSE_MARGIN_MS = 60 * 60_000L
    private val SCRIPT_SCOPES = listOf("device:read", "device:write", "channel:read", "channel:publish")
    private val TERMINAL_SCOPES = listOf("terminal:host")
    private val PAIRED_SCOPES = listOf("device:read", "device:write", "channel:read", "channel:publish", "channel:manage")

    /** The hub accepts 1-60 chars as an app session label. */
    fun label(deviceName: String): String? = deviceName.trim().take(60).ifBlank { null }

    /**
     * Signs in with a password and registers this phone as a device. Uses an app
     * session when the hub has one (only the token is kept), else the cookie session
     * (the password is kept to reopen it).
     */
    suspend fun signIn(hub: Hub, server: String, username: String, password: String, deviceName: String, caps: HubCapabilities): Identity {
      if (caps.appSessions) {
        val r = hub.appLogin(username, password, label(deviceName))
        return endSessionOnFailure(hub) { registerDevice(hub, server, username, deviceName, caps, password = null, appToken = r.token) }
      }
      hub.login(username, password)
      return registerDevice(hub, server, username, deviceName, caps, password = password, appToken = null)
    }

    /**
     * Signs [old] in again with its account's password. The device id stays: turning the device back on
     * works only for its owner (404 otherwise), which is the proof that this is the same account. That
     * way nothing stored under the device id (what is "mine", edits, reactions, read positions) changes.
     * [newToken] false keeps the device token (adding account access to a phone added by QR).
     * Returns the new identity; the caller saves it. On failure the new session is ended and nothing else happened.
     */
    suspend fun signInAgain(
      hub: Hub, old: Identity, username: String?, password: String, caps: HubCapabilities, newToken: Boolean, deviceApi: (String) -> DeviceApi,
    ): Identity {
      val name = username?.trim()?.ifEmpty { null } ?: old.username
      val appToken: String?
      val account: String
      if (caps.appSessions) hub.appLogin(name, password, label(old.deviceName)).let { appToken = it.token; account = it.account.username }
      else hub.login(name, password).let { appToken = null; account = it.account.username }
      return renewed(hub, old, account, appToken, if (appToken == null) password else null, viaGoogle = false, caps, newToken, deviceApi)
    }

    /** [signInAgain] with Google. Never makes an account: a Google account the hub does not know is a [DifferentAccountException]. */
    suspend fun signInAgainWithGoogle(
      hub: Hub, old: Identity, idToken: String, caps: HubCapabilities, newToken: Boolean, deviceApi: (String) -> DeviceApi,
    ): Identity {
      val r = try { hub.googleLogin(idToken, label(old.deviceName)) } catch (e: HubException.Forbidden) { throw DifferentAccountException() }
      val token = r.token ?: throw DifferentAccountException()
      return renewed(hub, old, r.account?.username ?: old.username, token, password = null, viaGoogle = true, caps, newToken, deviceApi)
    }

    /** The second half of signing in again: [hub] has a new account session, now prove that [old]'s device is this account's. */
    private suspend fun renewed(
      hub: Hub, old: Identity, account: String, appToken: String?, password: String?, viaGoogle: Boolean, caps: HubCapabilities, newToken: Boolean,
      deviceApi: (String) -> DeviceApi,
    ): Identity {
      return try {
        try { hub.enableDevice(old.deviceId) } catch (e: HubException.NotFound) { throw DifferentAccountException() }
        val token = if (newToken) hub.issueDeviceToken(old.deviceId, caps.deviceTokenDays, "LinkWell app") else old.token
        if (newToken) check(deviceApi(token).session().device.id == old.deviceId) { "The server answered for another device" }
        old.copy(token = token, username = account, password = password, appToken = appToken, linked = false, viaGoogle = viaGoogle)
      } catch (e: Exception) {
        withContext(NonCancellable) { runCatching { hub.logout() } }
        throw e
      }
    }

    /** Creates an account from an admin's signup invite, then registers this phone. */
    suspend fun signUp(hub: Hub, server: String, invite: String, username: String, password: String, deviceName: String, caps: HubCapabilities): Identity {
      hub.signup(invite, username, password)
      if (caps.appSessions) {
        // Signup opens a cookie session; end it and continue with an app session.
        runCatching { hub.logout() }
        val r = hub.appLogin(username, password, label(deviceName))
        return endSessionOnFailure(hub) { registerDevice(hub, server, username, deviceName, caps, password = null, appToken = r.token) }
      }
      return registerDevice(hub, server, username, deviceName, caps, password = password, appToken = null)
    }

    /** Signs in with the ID token of the phone's own Google dialog and registers this phone, or says that this is a new person. */
    suspend fun googleSignIn(hub: Hub, server: String, idToken: String, deviceName: String, caps: HubCapabilities): GoogleResult {
      val r = hub.googleLogin(idToken, label(deviceName))
      val token = r.token ?: return GoogleResult.NewPerson(
        r.ticket ?: throw HubException.Server(200, "Unexpected answer", fromHub = false), r.suggestedUsername,
      )
      return GoogleResult.SignedIn(googlePhone(hub, server, r.account?.username.orEmpty(), token, deviceName, caps))
    }

    /** Makes the account of a [GoogleResult.NewPerson] and registers this phone. Safe to repeat after a failure. */
    suspend fun googleSignUp(hub: Hub, server: String, ticket: String, username: String, deviceName: String, caps: HubCapabilities): Identity {
      val r = hub.googleSignup(ticket, username, label(deviceName))
      return googlePhone(hub, server, r.account.username, r.token, deviceName, caps)
    }

    private suspend fun googlePhone(hub: Hub, server: String, username: String, appToken: String, deviceName: String, caps: HubCapabilities) =
      endSessionOnFailure(hub) { registerDevice(hub, server, username, deviceName, caps, password = null, appToken = appToken).copy(viaGoogle = true) }

    /** Becomes a device of someone's account by redeeming a pairing QR. */
    suspend fun pair(publicApi: PublicApi, deviceApi: (String) -> DeviceApi, link: QrLink.Pair, server: String, keys: ChatKeys): Identity {
      val r = publicApi.pair(link.code)
      val session = deviceApi(r.token).session()
      link.keys.forEach { (chatId, k) -> Enc1Key.parse(k)?.let { keys.save(chatId, it) } }
      return Identity(server, session.device.id, r.deviceName, r.token, link.username ?: r.deviceName, password = null)
    }

    /** A failed sign-in must not leave an app session nobody holds the token of. */
    private suspend fun endSessionOnFailure(hub: Hub, block: suspend () -> Identity): Identity =
      try { block() } catch (e: Exception) { runCatching { hub.logout() }; throw e }

    private suspend fun registerDevice(
      hub: Hub, server: String, username: String, deviceName: String, caps: HubCapabilities,
      password: String?, appToken: String?,
    ): Identity {
      val device = hub.createDevice(deviceName)
      val token = hub.issueDeviceToken(device.id, caps.deviceTokenDays, "LinkWell app")
      // Give the new device every chat this account is already in.
      for (ch in hub.channels()) runCatching { hub.assignDevice(device.id, ch.id) }
      return Identity(server, device.id, device.name, token, username, password, appToken)
    }
  }
}
