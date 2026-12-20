package com.linkwell.core.account

import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.AccountApi
import com.linkwell.core.hub.AppSessionDto
import com.linkwell.core.hub.DeviceApi
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.hub.PublicApi
import com.linkwell.core.links.QrLink
import com.linkwell.core.protocol.ChannelFormat
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The user needs a password sign-in for this (phone was added by QR). */
class NeedsAccountException(message: String = "Sign in with your username and password to do this.") : Exception(message)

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
) {
  private val sessionLock = Mutex()

  private suspend fun <T> withSession(block: suspend (AccountApi) -> T): T {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    if (id.appToken != null) {
      return try {
        block(hub)
      } catch (e: HubException.Unauthorized) {
        onAccountSignedOut()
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
    return withSession { api ->
      val c = caps()
      val ch = api.createChannel(ChannelFormat.TYPE_JSON, channelName, c.maxRetention, c.maxPayloadBytes)
      // Save the key before turning encryption on, so a crash cannot leave a chat nobody can read.
      val key = Enc1Key.generate()
      keys.save(ch.id, key)
      api.setChannelEncrypted(ch.id, true)
      if (c.keyId) runCatching { api.setChannelKeyId(ch.id, key.keyId) }
      api.assignDevice(id.deviceId, ch.id)
      ch.id
    }
  }

  /** Everything a person types into a script to connect it to a new chat. Contains secrets: show it, never log or share it as text. */
  data class ScriptSetup(
    val chatId: String, val title: String, val server: String, val pairingCode: String, val key: String, val phoneDeviceId: String,
  )

  /**
   * A new encrypted chat for a script on a computer: also makes the script's own device (read and send only,
   * never chat management), assigns it to the chat and gives a one-time pairing code (10 minutes).
   */
  suspend fun createScriptChat(name: String): ScriptSetup {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val title = name.trim().ifEmpty { "My computer" }
    val chatId = createChat(title, direct = false)
    val code = withSession { api ->
      val device = api.createDevice("$title script".take(60))
      api.assignDevice(device.id, chatId)
      // Scopes in the pairing code exist only on hubs with `channel-manage`; older hubs give the default read+send scopes.
      api.pairingCode(device.id, if (caps().channelManage) SCRIPT_SCOPES else null).code
    }
    val key = requireNotNull(keys.key(chatId)) { "The chat key is missing" }
    return ScriptSetup(chatId, title, id.server, code, key.encoded, id.deviceId)
  }

  /** QR text that lets one person (direct) or anyone with it (group) join the chat. */
  suspend fun inviteQr(chat: Chat): String {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val token = withSession { it.createInvite(chat.id, maxUses = if (chat.direct) 1 else null, ttlDays = caps().inviteDays, history = "all") }
    return QrLink.join(id.server, token, keys.key(chat.id)?.encoded, chat.direct)
  }

  /** Joins a chat from a scanned invite. Returns the chat id. */
  suspend fun join(link: QrLink.Join): String {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    return withSession { api ->
      val r = api.acceptInvite(link.inviteToken)
      val chatId = r.channelId ?: throw HubException.BadRequest("This invite is waiting for the owner's approval.")
      link.key?.let(Enc1Key::parse)?.let { keys.save(chatId, it) }
      api.assignDevice(id.deviceId, chatId)
      chatId
    }
  }

  /** Makes a new device on this account and returns the QR another phone scans to become it. */
  suspend fun addDeviceQr(newDeviceName: String): String {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    return withSession { api ->
      val device = api.createDevice(newDeviceName)
      for (ch in api.channels()) runCatching { api.assignDevice(device.id, ch.id) }
      // With `channel-manage` the new phone may also manage chats (leave, remove, delete) without a password.
      val code = api.pairingCode(device.id, if (caps().channelManage) PAIRED_SCOPES else null).code
      // Chat keys travel in the QR (never through the hub), so the new phone can read encrypted chats.
      QrLink.pair(id.server, code, keys.all().mapValues { it.value.encoded }, id.username)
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

  /** True when this phone can try chat management: it has an account session, or the hub accepts device tokens for it. */
  fun canTryManage(): Boolean = identity()?.canManage == true || caps().channelManage

  /** The account's signed-in phones (app sessions); `current` is this one. Needs `app-sessions`. */
  suspend fun appSessions(): List<AppSessionDto> = withSession { it.appSessions() }

  /** Signs another phone's app session out (it can no longer manage chats). */
  suspend fun revokeAppSession(sessionId: String) = withSession { it.revokeAppSession(sessionId) }

  /**
   * Hub side of signing out, in the hub's order: disable this device (frees its slot
   * in the 50-device limit), then end the account session. Best effort: the caller
   * wipes local data even when the hub cannot be reached.
   */
  suspend fun signOut() {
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
    return id.copy(appToken = r.token, password = null)
  }

  companion object {
    private val SCRIPT_SCOPES = listOf("device:read", "device:write", "channel:read", "channel:publish")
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
