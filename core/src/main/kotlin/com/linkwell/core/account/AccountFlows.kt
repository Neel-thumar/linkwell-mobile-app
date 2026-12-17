package com.linkwell.core.account

import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.AccountApi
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
class NeedsAccountException : Exception("Sign in with your username and password to do this.")

/** Hub, account and device APIs of one server, as one object. */
typealias Hub = OkHttpHub

/**
 * Setup and management flows that need the account (not just the device token).
 * Opens the account session lazily and once more on 401 (sessions last 8 h).
 */
class AccountFlows(
  private val hub: Hub,
  private val identity: () -> Identity?,
  private val keys: ChatKeys,
  private val caps: HubCapabilities = HubCapabilities.CURRENT,
) {
  private val sessionLock = Mutex()

  private suspend fun <T> withSession(block: suspend (AccountApi) -> T): T {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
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
    val channelName = if (direct) Chat.DIRECT_PREFIX + id.username else name.trim()
    return withSession { api ->
      val ch = api.createChannel(ChannelFormat.TYPE_JSON, channelName, caps.maxRetention, caps.maxPayloadBytes)
      // Save the key before turning encryption on, so a crash cannot leave a chat nobody can read.
      keys.save(ch.id, Enc1Key.generate())
      api.setChannelEncrypted(ch.id, true)
      api.assignDevice(id.deviceId, ch.id)
      ch.id
    }
  }

  /** QR text that lets one person (direct) or anyone with it (group) join the chat. */
  suspend fun inviteQr(chat: Chat): String {
    val id = identity() ?: throw HubException.Unauthorized("Not signed in")
    val token = withSession { it.createInvite(chat.id, maxUses = if (chat.direct) 1 else null, ttlDays = caps.inviteDays, history = "all") }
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
      val code = api.pairingCode(device.id).code
      // Chat keys travel in the QR (never through the hub), so the new phone can read encrypted chats.
      QrLink.pair(id.server, code, keys.all().mapValues { it.value.encoded }, id.username)
    }
  }

  suspend fun leave(chatId: String) = withSession { it.leaveChannel(chatId) }

  suspend fun signOut() = runCatching { hub.logout() }

  companion object {
    /** Signs in with a password and registers this phone as a device. */
    suspend fun signIn(hub: Hub, server: String, username: String, password: String, deviceName: String): Identity {
      hub.login(username, password)
      return registerDevice(hub, server, username, password, deviceName)
    }

    /** Creates an account from an admin's signup invite, then registers this phone. */
    suspend fun signUp(hub: Hub, server: String, invite: String, username: String, password: String, deviceName: String): Identity {
      hub.signup(invite, username, password)
      return registerDevice(hub, server, username, password, deviceName)
    }

    /** Becomes a device of someone's account by redeeming a pairing QR. */
    suspend fun pair(publicApi: PublicApi, deviceApi: (String) -> DeviceApi, link: QrLink.Pair, server: String, keys: ChatKeys): Identity {
      val r = publicApi.pair(link.code)
      val session = deviceApi(r.token).session()
      link.keys.forEach { (chatId, k) -> Enc1Key.parse(k)?.let { keys.save(chatId, it) } }
      return Identity(server, session.device.id, r.deviceName, r.token, link.username ?: r.deviceName, password = null)
    }

    private suspend fun registerDevice(hub: Hub, server: String, username: String, password: String, deviceName: String): Identity {
      val device = hub.createDevice(deviceName)
      val token = hub.issueDeviceToken(device.id, HubCapabilities.CURRENT.deviceTokenDays, "LinkWell app")
      // Give the new device every chat this account is already in.
      for (ch in hub.channels()) runCatching { hub.assignDevice(device.id, ch.id) }
      return Identity(server, device.id, device.name, token, username, password)
    }
  }
}
