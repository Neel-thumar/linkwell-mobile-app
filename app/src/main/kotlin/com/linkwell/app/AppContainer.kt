package com.linkwell.app

import android.content.Context
import android.os.Build
import com.linkwell.app.data.IdentityRepository
import com.linkwell.app.data.SecureChatKeys
import com.linkwell.app.data.SecureStore
import com.linkwell.app.data.db.AppDatabase
import com.linkwell.app.data.db.RoomChatStore
import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.chat.ChatStore
import com.linkwell.core.chat.Me
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Everything that exists while signed in, built for one server and identity.
 * [identity] changes only when an old password identity is upgraded to an app token;
 * [caps] when the hub's `/capabilities` is read. Hub, engine and flows read both live.
 */
class Session(
  identity: Identity,
  caps: HubCapabilities,
  store: ChatStore,
  keys: ChatKeys,
  media: com.linkwell.core.chat.MediaStore,
  autoFetch: (com.linkwell.core.chat.Attachment) -> Boolean,
  onAccountSignedOut: () -> Unit,
  peerLinks: com.linkwell.core.calls.PeerLinkFactory,
) {
  @Volatile var identity: Identity = identity
    internal set
  @Volatile var caps: HubCapabilities = caps
    internal set
  val hub = OkHttpHub(identity.server, deviceToken = { this.identity.token }, appToken = { this.identity.appToken })
  val engine = ChatEngine(hub, store, keys, { Me(this.identity.deviceId, this.identity.username) }, { this.caps }, media, hub, autoFetch)
  val flows = AccountFlows(hub, { this.identity }, keys, { this.caps }, onAccountSignedOut)
  /** Voice calls (hub feature `calls`); idle unless the user calls or a call rings. */
  val calls = com.linkwell.core.calls.CallEngine(
    hub, peerLinks, { this.caps.stunServers }, { this.caps.callSetupSeconds * 1000L },
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
  )
}

/**
 * Manual dependency wiring (no DI framework on purpose: easy to read and change).
 * Owns the signed-in [session]; screens read it, sign-in and sign-out replace it.
 */
class AppContainer(context: Context) {
  private val secure = SecureStore(context)
  private val identities = IdentityRepository(secure)
  val keys = SecureChatKeys(secure)
  val db = AppDatabase.open(context)
  val store = RoomChatStore(db.chats())
  val prefs = com.linkwell.app.data.AppPrefs(context)
  val media = com.linkwell.app.data.AppMediaStore(context)
  /** Profile photos (mine and my peers'), fetched through the current session. */
  val avatars = com.linkwell.app.data.AvatarCache(context) { _session.value?.hub }
  /** Agent rooms (no account needed; they work signed in or out). */
  val agents = com.linkwell.core.agent.AgentRooms(
    com.linkwell.core.agent.OkHttpAgentApi(), com.linkwell.app.data.db.RoomAgentStore(db.agents()), com.linkwell.app.data.SecureAgentTokens(secure),
  )
  /** An agent-room phone link opened from outside (App Link, custom scheme). Holds a secret: memory only. */
  val pendingAgentLink = MutableStateFlow<com.linkwell.core.agent.AgentLink?>(null)
  /** Invite made when the user started a room, shown once by the room screen (memory only: it holds a link secret). */
  @Volatile var freshAgentInvite: Pair<String, com.linkwell.core.agent.AgentInviteResponse>? = null
  /** Hub for starting agent rooms: the signed-in server, else the default. */
  fun agentHub(): String = _session.value?.identity?.server ?: BuildConfig.DEFAULT_HUB_URL.trimEnd('/')
  private val appContext = context.applicationContext
  /** WebRTC for calls; the call screen reads its current link to draw video. */
  val peerLinks = com.linkwell.app.calls.WebRtcLinkFactory(context)

  /** Text shared into LinkWell from another app, waiting for the user to pick a chat. */
  val pendingShare = MutableStateFlow<String?>(null)
  /** Chat to open from outside (launcher shortcut, direct share). */
  val pendingOpenChat = MutableStateFlow<String?>(null)

  private val _session = MutableStateFlow(identities.load()?.let { buildSession(it, HubCapabilities.CURRENT) })
  val session: StateFlow<Session?> = _session.asStateFlow()

  /** Chat on screen right now (polled faster and marked read). */
  val openChatId = MutableStateFlow<String?>(null)

  /** Set when the hub rejected our device token or app session; the UI explains and signs out. */
  val signedOutByHub = MutableStateFlow(false)

  val defaultDeviceName: String = "LinkWell · ${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

  private fun buildSession(id: Identity, caps: HubCapabilities) =
    Session(id, caps, store, keys, media, ::autoFetch, onAccountSignedOut = { signedOutByHub.value = true }, peerLinks = peerLinks)

  /** Received photos and voice notes download at once (when allowed); other files wait for a tap. */
  private fun autoFetch(a: com.linkwell.core.chat.Attachment): Boolean =
    prefs.autoDownload.value && (a.isImage || a.isAudio) && a.size <= 16L * 1024 * 1024

  suspend fun signIn(server: String, username: String, password: String) = start(server) { hub, caps ->
    AccountFlows.signIn(hub, server, username.trim(), password, defaultDeviceName, caps)
  }

  suspend fun signUp(server: String, invite: String, username: String, password: String) = start(server) { hub, caps ->
    AccountFlows.signUp(hub, server, invite.trim(), username.trim(), password, defaultDeviceName, caps)
  }

  suspend fun pair(link: QrLink.Pair, fallbackServer: String) {
    val server = normalize(link.server ?: fallbackServer)
    val publicHub = OkHttpHub(server, deviceToken = { null })
    val caps = fetchCapabilities(publicHub) ?: HubCapabilities.CURRENT
    val id = AccountFlows.pair(publicHub, { token -> OkHttpHub(server, deviceToken = { token }) }, link, server, keys)
    finish(id, caps)
  }

  private suspend fun start(server: String, block: suspend (OkHttpHub, HubCapabilities) -> Identity) {
    val s = normalize(server)
    val hub = OkHttpHub(s, deviceToken = { null })
    // Unknown (offline, odd error): old flow. A later refreshHub upgrades it to an app token.
    val caps = fetchCapabilities(hub) ?: HubCapabilities.CURRENT
    finish(block(hub, caps), caps)
  }

  private suspend fun finish(id: Identity, caps: HubCapabilities) = withContext(Dispatchers.IO) {
    identities.save(id)
    signedOutByHub.value = false
    _session.value = buildSession(id, caps)
  }

  /**
   * Reads the hub's features and limits into [Session.caps] (sync calls this on every
   * app start/resume). On a hub with app sessions, also trades an old stored password
   * for an app token. Keeps the old values when the hub cannot be reached.
   */
  suspend fun refreshHub(s: Session) {
    fetchCapabilities(s.hub)?.let { s.caps = it } ?: return
    try {
      s.flows.upgradeToAppToken()?.let { upgraded ->
        identities.save(upgraded)
        s.identity = upgraded
      }
    } catch (e: HubException.Unauthorized) {
      // The stored password no longer works (changed elsewhere): sign in again.
      signedOutByHub.value = true
    } catch (e: HubException) {
      // Try again on the next start.
    }
  }

  /** The hub's capabilities; an old hub without the endpoint gives the defaults; null if unknown. */
  private suspend fun fetchCapabilities(hub: OkHttpHub): HubCapabilities? = try {
    HubCapabilities.from(hub.capabilities())
  } catch (e: HubException.NotFound) {
    HubCapabilities.CURRENT.copy(fromHub = true)
  } catch (e: HubException) {
    null
  }

  /**
   * Forgets everything on this phone: identity, keys and local history. On the hub,
   * first disables this device and ends the app session (best effort, see AccountFlows.signOut).
   */
  suspend fun signOut() = withContext(Dispatchers.IO) {
    _session.value?.let { s ->
      if (!s.caps.fromHub) fetchCapabilities(s.hub)?.let { s.caps = it }
      s.flows.signOut()
    }
    _session.value = null
    openChatId.value = null
    pendingShare.value = null
    pendingOpenChat.value = null
    prefs.setMyAvatarVersion(null)
    avatars.clear()
    media.deleteAll()
    secure.clear()
    db.clearAllTables()
    com.linkwell.app.ui.share.ChatShortcuts.clear(appContext)
  }

  /** Deletes one chat's history on this phone only (the hub copy is untouched; it is not fetched again). */
  suspend fun clearHistory(chatId: String) = withContext(Dispatchers.IO) {
    val dao = db.chats()
    dao.deleteMessages(chatId)
    dao.deleteReactions(chatId)
    dao.deleteStarred(chatId)
    dao.deletePendingOpsOf(chatId)
    dao.deleteAttachments(chatId)
    media.deleteChat(chatId)
    // No older paging, or scrolling up would bring the history back.
    store.chat(chatId)?.let { store.upsertChat(it.copy(olderCursor = null)) }
  }

  /** Removes a chat this phone can no longer use (left or removed) entirely from the phone. */
  suspend fun deleteChatLocally(chatId: String) = withContext(Dispatchers.IO) {
    clearHistory(chatId)
    db.chats().deleteChat(chatId)
    db.chats().deletePrefs(chatId)
  }

  companion object {
    fun normalize(url: String): String = url.trim().trimEnd('/').let { if ("://" in it) it else "https://$it" }
  }
}
