package com.linkwell.app

import android.content.Context
import android.os.Build
import androidx.room.withTransaction
import com.linkwell.app.data.IdentityRepository
import com.linkwell.app.data.Owner
import com.linkwell.app.data.PhoneHasChatsException
import com.linkwell.app.data.UnreadableSignIn
import com.linkwell.app.data.known
import com.linkwell.app.data.SecureChatKeys
import com.linkwell.app.data.SecureStore
import com.linkwell.app.data.db.AppDatabase
import com.linkwell.app.data.LocalCounts
import com.linkwell.app.data.db.RoomChatStore
import com.linkwell.app.data.db.UnreadStart
import com.linkwell.app.ui.auth.GoogleWay
import com.linkwell.app.ui.auth.forgetGoogle
import com.linkwell.core.chat.onlyComputers
import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.ChatCode
import com.linkwell.core.account.ChatRole
import com.linkwell.core.account.GoogleResult
import com.linkwell.core.account.Identity
import com.linkwell.core.account.InviteStore
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.LeftoverStore
import com.linkwell.core.account.SignUpTokens
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.chat.ChatStore
import com.linkwell.core.chat.Me
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.InvitePreview
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Everything that exists while signed in, built for one server and identity.
 * [identity] changes when an old password identity is upgraded to an app token, linked to its device, or signed in again;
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
  /** The device in a chat is a computer; a null device asks about the chat. */
  val isComputer: suspend (chatId: String, device: com.linkwell.core.hub.CallPeerDto?) -> Boolean,
  invites: InviteStore,
  leftovers: LeftoverStore,
  signUpTokens: SignUpTokens,
  onNewChat: (String) -> Unit,
  online: () -> Boolean,
) {
  @Volatile var identity: Identity = identity
    internal set
  @Volatile var caps: HubCapabilities = caps
    internal set
  val hub = OkHttpHub(identity.server, deviceToken = { this.identity.token }, appToken = { this.identity.appToken })
  val engine = ChatEngine(hub, store, keys, { Me(this.identity.deviceId, this.identity.username) }, { this.caps }, media, hub, autoFetch, online = online)
  val flows = AccountFlows(hub, { this.identity }, keys, { this.caps }, onAccountSignedOut, invites, leftovers = leftovers, onNewChat = onNewChat, signUpTokens = signUpTokens)
  /** Voice calls (hub feature `calls`); idle unless the user calls or a call rings. */
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  val calls = com.linkwell.core.calls.CallEngine(
    hub, peerLinks, { this.caps.stunServers }, { this.caps.callSetupMs },
    scope, onFinished = { chatId, line -> scope.launch { runCatching { engine.addCallLine(chatId, line) } } },
    isComputer = isComputer,
  )

  /** Ends this session's own background work (sign-out). */
  internal fun close() { engine.close(); scope.cancel() }
}

/** Google knows them, [server] does not yet: only a username is missing. [ticket] is a secret and works for 15 minutes; memory only. */
class NewGooglePerson(val server: String, val ticket: String, val suggestedUsername: String)

/** [stillLocked]: stored messages the scanned key cannot open (they are from before a key change). */
data class JoinedChat(val chatId: String, val alreadyMember: Boolean, val stillLocked: Int)

/** [newKeys]: chats that got a key; [stillLocked]: messages in those chats that stay locked. */
data class PhoneUnlock(val newKeys: Int, val stillLocked: Int)

/** The one way out of a chat that fits my role. */
enum class ChatExit { LEAVE, DELETE_FOR_EVERYONE, REMOVE_FROM_PHONE }

/**
 * Manual dependency wiring (no DI framework on purpose: easy to read and change).
 * Owns the signed-in [session]; screens read it, sign-in and sign-out replace it.
 */
class AppContainer(context: Context) {
  private val secure = SecureStore(context)
  private val identities = IdentityRepository(secure)
  val keys = SecureChatKeys(secure)
  val db = AppDatabase.open(context)
  val store = RoomChatStore(db.chats(), db)
  val prefs = com.linkwell.app.data.AppPrefs(context)
  val media = com.linkwell.app.data.AppMediaStore(context)
  private val wallpapers = com.linkwell.app.data.WallpaperFiles(java.io.File(context.filesDir, "wallpapers"))
  /** Decoded pictures of messages. */
  val images = com.linkwell.app.data.ImageCache()
  /** Does the phone have a network? Runs with ForegroundSync. */
  val network = com.linkwell.app.data.NetworkMonitor(context)
  private val invites = com.linkwell.app.data.SecureInvites(secure)
  private val signUpTokens = com.linkwell.app.data.SecureSignUpTokens(secure)
  /** Whose data is on this phone, readable without the key store. */
  private val owner = com.linkwell.app.data.PhoneOwner(context.getSharedPreferences("owner", Context.MODE_PRIVATE))
  private val leftovers = com.linkwell.app.data.SavedLeftovers(context.getSharedPreferences("leftovers", Context.MODE_PRIVATE))
  /** Lets a chat without messages stand where it belongs in the list. */
  val newChats = com.linkwell.app.data.NewChats(context)
  private val hubs = com.linkwell.app.data.HubMemory(context.getSharedPreferences("hubs", Context.MODE_PRIVATE))
  private val archive = com.linkwell.app.data.ChatArchive(db.chats())
  /** Computers whose terminal this phone may open. */
  val computers = com.linkwell.app.data.Computers(secure)
  /** A scanned terminal code waiting for "Connect?", then for the phone's lock. Secrets: memory only. */
  val pendingComputer = MutableStateFlow<QrLink.Computer?>(null)
  @Volatile var confirmedComputer: QrLink.Computer? = null
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  /** Profile photos (mine and my peers'), fetched through the current session. */
  val avatars = com.linkwell.app.data.AvatarCache(context) { _session.value?.hub }
  /** Unsent text of the AI chats. */
  val agentDrafts = com.linkwell.app.data.AgentDrafts(context.getSharedPreferences("agentdrafts", Context.MODE_PRIVATE))
  /** Agent rooms (no account needed; they work signed in or out). */
  val agents = com.linkwell.core.agent.AgentRooms(
    com.linkwell.core.agent.OkHttpAgentApi(), com.linkwell.app.data.db.RoomAgentStore(db.agents(), onRoomDeleted = agentDrafts::remove), com.linkwell.app.data.SecureAgentTokens(secure),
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

  /** Set when the hub rejected our device token or app session. The UI asks for the password and calls [signInAgain]. */
  val signedOutByHub = MutableStateFlow(false)

  /** Text shared into LinkWell from another app, waiting for the user to pick a chat. */
  val pendingShare = MutableStateFlow<String?>(null)
  /** The "LinkWell Voice" icon was tapped: navigation opens voice mode. */
  val pendingVoice = MutableStateFlow(false)
  /** Reads answers aloud; made on first use. */
  val voiceOut by lazy { com.linkwell.app.voice.VoiceOut(appContext, prefs) }
  /** Languages voice mode can listen to without Android's speech recognition. */
  val earFiles by lazy { com.linkwell.app.voice.EarFiles(java.io.File(appContext.filesDir, "hearing")) }
  val ownEar by lazy { com.linkwell.app.voice.OwnEar(earFiles) }
  /** Chat to open from outside (launcher shortcut, direct share). */
  val pendingOpenChat = MutableStateFlow<String?>(null)

  /**
   * A chat code waiting for its answer, also from before signing in. Set it to null once it is used or declined:
   * until then [heldCode] keeps it, encrypted, over the end of the app. Holds secrets: never in saved state or a log.
   */
  val pendingChatCode = MutableStateFlow<QrLink.Join?>(null)

  /**
   * A sign-up link that was opened or scanned. Signed out, the sign-up page takes it; signed in, navigation says that it is for
   * somebody else. Holds a secret: memory only.
   */
  val pendingSignUp = MutableStateFlow<String?>(null)
  /** Signed in with Google without having an account: navigation opens the username page (GoogleNameKey). */
  val newGooglePerson = MutableStateFlow<NewGooglePerson?>(null)
  private val heldCode = com.linkwell.app.data.HeldChatCode(secure)

  // Reading the identity (Keystore) and building the HTTP client (TLS) take tens of milliseconds: started
  // here on another thread while Android builds the first screen. Everything above must be ready by now.
  private val restored: CompletableFuture<Pair<Session?, Owner?>> = CompletableFuture.supplyAsync {
    // A sign-out that was cut off is finished first.
    if (owner.erasing) runCatching { runBlocking { eraseStores() } }
    val id = if (owner.erasing) null else identities.load()
    if (!owner.erasing) runCatching { agentDrafts.load(); heldCode.load()?.let { pendingChatCode.compareAndSet(null, it) } }
    scope.launch { heldCode.keep(pendingChatCode) }
    if (id != null) owner.note(id)
    // Still erasing (it failed): nobody's data any more; the next start or sign-in goes on with it.
    val left = if (id != null || owner.erasing) null else runBlocking { owner.unreadable(identities.exists, db.chats().anyChat(), db.chats().myDeviceId()) }
    if (left != null && identities.exists) lookAgain()
    id?.let { buildSession(it, lastKnown(it.server)) } to left
  }
  private val _session: MutableStateFlow<Session?> by lazy { MutableStateFlow(restored.join().first) }
  private val unread: MutableStateFlow<Owner?> by lazy { MutableStateFlow(restored.join().second) }
  /**
   * Not null while signed out ([session] null) although chats are here: the sign-in cannot be read right now.
   * Show that page instead of the sign-in page. It ends by itself when the sign-in can be read again, with
   * [signInAgain] (same account, everything stays), or with [signOut] (erases this phone).
   */
  val unreadableSignIn: StateFlow<UnreadableSignIn?> by lazy {
    unread.map(::unreadable).stateIn(scope, SharingStarted.Eagerly, unreadable(unread.value))
  }
  private fun unreadable(o: Owner?) = o?.let { UnreadableSignIn(it.username, it.server, it.known) }
  /** The first read may wait for the end of loading. */
  val session: StateFlow<Session?> by lazy { _session.asStateFlow() }

  private val _signIns = MutableStateFlow(0)
  /** Goes up when the current session got new credentials ([signInAgain]); sync then starts again. */
  val signIns: StateFlow<Int> = _signIns.asStateFlow()

  private val _capsRead = MutableStateFlow(0)
  /** Goes up when the hub told what it can do: [Session.caps] may have changed. */
  val capsRead: StateFlow<Int> = _capsRead.asStateFlow()

  /** Chat on screen right now (polled faster and marked read). */
  val openChatId = MutableStateFlow<String?>(null)

  val defaultDeviceName: String = "LinkWell · ${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

  /** What [server] could do when it was last asked; sync asks again on every start. */
  private fun lastKnown(server: String): HubCapabilities = hubs.capabilities(server) ?: HubCapabilities.CURRENT

  private fun buildSession(id: Identity, caps: HubCapabilities) =
    Session(id, caps, store, keys, media, ::autoFetch, onAccountSignedOut = { signedOutByHub.value = true }, peerLinks = peerLinks, isComputer = ::isComputer,
      invites = invites, leftovers = leftovers, signUpTokens = signUpTokens, onNewChat = newChats::add, online = { network.online.value })

  /** It introduced itself with a `hello`, or this app connected it ("<name> script", [AccountFlows.createScriptChat]). */
  private suspend fun isComputer(chatId: String, device: com.linkwell.core.hub.CallPeerDto?): Boolean = withContext(Dispatchers.IO) {
    if (device != null) device.name.endsWith(" script") || db.chats().saidHello(chatId, device.deviceId)
    else db.chats().latestHello(chatId).first() != null || onlyComputers(current().engine.peers.value.inChat(chatId))
  }

  /** Received photos and voice notes download at once (when allowed); other files wait for a tap. */
  private fun autoFetch(a: com.linkwell.core.chat.Attachment): Boolean =
    prefs.autoDownload.value && (a.isImage || a.isAudio) && a.size <= 16L * 1024 * 1024

  /** While this phone holds chats of an [unreadableSignIn], this is [signInAgain]: never a new device on top of them. */
  suspend fun signIn(server: String, username: String, password: String) {
    if (unread.value != null) return signInAgain(password, username, server)
    start(server) { hub, caps -> AccountFlows.signIn(hub, server, username.trim(), password, defaultDeviceName, caps) }
  }

  suspend fun signUp(server: String, invite: String, username: String, password: String) = start(server) { hub, caps ->
    AccountFlows.signUp(hub, server, invite.trim(), username.trim(), password, defaultDeviceName, caps)
  }

  // ---- Google ----

  /**
   * Google sign-in as [server] (null: LinkWell's own) last offered it. Only ever for LinkWell's own server: another one could name
   * this server's client id and use the token it gets to sign in here as that person.
   */
  fun googleAt(server: String?): GoogleWay? {
    val own = normalize(BuildConfig.DEFAULT_HUB_URL)
    if (server != null && !normalize(server).equals(own, ignoreCase = true)) return null
    return lastKnown(own).let { c -> c.googleClientId?.let { GoogleWay(it, c.googleSignUp) } }
  }

  /** The same after asking the server; what it said last when it cannot be reached. */
  suspend fun askGoogleAt(server: String?): GoogleWay? {
    val own = normalize(BuildConfig.DEFAULT_HUB_URL)
    if (server == null || normalize(server).equals(own, ignoreCase = true)) fetchCapabilities(OkHttpHub(own, deviceToken = { null }), own)
    return googleAt(server)
  }

  /** [idToken] from Google's dialog. Signs in, or leaves a [newGooglePerson]. With an [unreadableSignIn] it is [signInAgainWithGoogle]. */
  suspend fun signInWithGoogle(idToken: String) {
    if (unread.value != null) return signInAgainWithGoogle(idToken)
    val s = normalize(BuildConfig.DEFAULT_HUB_URL)
    val hub = OkHttpHub(s, deviceToken = { null })
    val caps = fetchCapabilities(hub, s) ?: lastKnown(s)
    when (val r = AccountFlows.googleSignIn(hub, s, idToken, defaultDeviceName, caps)) {
      is GoogleResult.SignedIn -> finish(r.identity, caps)
      is GoogleResult.NewPerson -> newGooglePerson.value = NewGooglePerson(s, r.ticket, r.suggestedUsername)
    }
  }

  suspend fun signUpWithGoogle(person: NewGooglePerson, username: String) {
    start(person.server) { hub, caps -> AccountFlows.googleSignUp(hub, person.server, person.ticket, username.trim(), defaultDeviceName, caps) }
    newGooglePerson.value = null
  }

  suspend fun pair(link: QrLink.Pair, fallbackServer: String) {
    if (unread.value != null) throw PhoneHasChatsException() // before the code is used up
    val server = normalize(link.server ?: fallbackServer)
    val publicHub = OkHttpHub(server, deviceToken = { null })
    val caps = fetchCapabilities(publicHub, server) ?: lastKnown(server)
    val id = AccountFlows.pair(publicHub, { token -> OkHttpHub(server, deviceToken = { token }) }, link, server, keys)
    finish(id, caps)
  }

  private suspend fun start(server: String, block: suspend (OkHttpHub, HubCapabilities) -> Identity) {
    if (unread.value != null) throw PhoneHasChatsException()
    val s = normalize(server)
    val hub = OkHttpHub(s, deviceToken = { null })
    // Unknown (offline, odd error): old flow. A later refreshHub upgrades it to an app token.
    val caps = fetchCapabilities(hub, s) ?: lastKnown(s)
    finish(block(hub, caps), caps)
  }

  private suspend fun finish(id: Identity, caps: HubCapabilities) = withContext(Dispatchers.IO) {
    // Not while an earlier session is still being wiped.
    renewing.withLock {
      if (owner.erasing) eraseStores()
      open(id, caps)
    }
  }

  /** Call with [renewing]. */
  private fun open(id: Identity, caps: HubCapabilities) {
    identities.save(id)
    owner.note(id)
    signedOutByHub.value = false
    val s = buildSession(id, caps)
    _session.value = s
    unread.value = null
    linkSoon(s)
  }

  /**
   * Reads the hub's features and limits into [Session.caps] (sync calls this on every
   * app start/resume). On a hub with app sessions, also trades an old stored password
   * for an app token. Keeps the old values when the hub cannot be reached.
   */
  suspend fun refreshHub(s: Session) {
    val caps = fetchCapabilities(s.hub, s.identity.server) ?: return
    learned(s, caps)
  }

  /** Like [refreshHub], but throws when the hub cannot be reached, so sync can say so and try again. */
  suspend fun refreshHubOrThrow(s: Session) = learned(s, capabilities(s.hub, s.identity.server))

  private suspend fun learned(s: Session, caps: HubCapabilities) {
    s.caps = caps
    _capsRead.update { it + 1 }
    scope.launch { runCatching { s.flows.tidy() } }
    val before = s.identity
    try {
      s.flows.upgradeToAppToken()?.let { upgraded ->
        renewing.withLock {
          // The user may have signed in again (that identity is newer) or out (nothing may be saved any more).
          if (s.identity == before && _session.value === s) { identities.save(upgraded); s.identity = upgraded }
        }
      }
    } catch (e: HubException.Unauthorized) {
      // The stored password no longer works (changed elsewhere): sign in again.
      if (s.identity == before) signedOutByHub.value = true
    } catch (e: HubException) {
      // Try again on the next start.
    }
    linkSoon(s)
  }

  private val linking = Mutex()

  /**
   * Links the app session to this phone's device (feature `session-device`), in the background: it never holds up signing in.
   * Called after every new app session and, for a link that failed or an app from before it, at every start.
   */
  private fun linkSoon(s: Session) {
    scope.launch {
      runCatching {
        linking.withLock {
          val before = s.identity
          val linked = s.flows.linkDevice() ?: return@withLock
          renewing.withLock {
            // Signed in again or out meanwhile: this was about the old session.
            if (s.identity == before && _session.value === s) { identities.save(linked); s.identity = linked }
          }
        }
      }
    }
  }

  // ---- signing in again, adding the account ----

  /** Held by everything that saves or wipes the identity. */
  private val renewing = Mutex()

  /**
   * New credentials for this phone after the hub signed it out. Same account only; the device id stays,
   * so nothing stored here changes. Throws [HubException.Unauthorized] (wrong password) or
   * DifferentAccountException; then everything is as before. See _context/redesign-core-api.md.
   *
   * Also the way out of an [unreadableSignIn], where [username] is needed if this phone does not know it, and
   * [server] likewise (else the usual one is asked).
   */
  suspend fun signInAgain(password: String, username: String? = null, server: String? = null) = again(username, server, newToken = true, byPassword(password, username))

  /** [signInAgain] with Google; a Google account without a LinkWell account is a [DifferentAccountException] here, nothing is made. */
  suspend fun signInAgainWithGoogle(idToken: String) = again(null, null, newToken = true, byGoogle(idToken))

  private suspend fun again(username: String?, server: String?, newToken: Boolean, prove: Prove) =
    if (session.value == null && unread.value != null) reclaim(username, server, prove) else renew(newToken, prove)

  private fun byPassword(password: String, username: String?) = Prove { hub, old, caps, newToken ->
    AccountFlows.signInAgain(hub, old, username, password, caps, newToken) { token -> OkHttpHub(old.server, deviceToken = { token }) }
  }

  private fun byGoogle(idToken: String) = Prove { hub, old, caps, newToken ->
    if (googleAt(old.server) == null) throw DifferentAccountException() // see googleAt: the token goes nowhere else
    AccountFlows.signInAgainWithGoogle(hub, old, idToken, caps, newToken) { token -> OkHttpHub(old.server, deviceToken = { token }) }
  }

  /** Signs the account of an old identity in again and gives its new one. */
  private fun interface Prove { suspend fun again(hub: OkHttpHub, old: Identity, caps: HubCapabilities, newToken: Boolean): Identity }

  /** Signs the owner of the chats on this phone in again, without their old sign-in: the hub proves that the device is theirs. */
  private suspend fun reclaim(username: String?, server: String?, prove: Prove) = withContext(Dispatchers.IO) {
    renewing.withLock {
      val o = unread.value ?: return@withLock // it could be read after all
      if (!o.known) throw PhoneHasChatsException()
      val at = normalize(server ?: o.server ?: BuildConfig.DEFAULT_HUB_URL)
      // Another server cannot have made these chats.
      if (o.server != null && !normalize(o.server).equals(at, ignoreCase = true)) throw DifferentAccountException()
      // Google needs no name.
      val name = username?.trim()?.ifEmpty { null } ?: o.username.orEmpty()
      val old = Identity(at, o.deviceId, o.deviceName.ifEmpty { defaultDeviceName }, token = "", username = name, password = null)
      val hub = OkHttpHub(at, deviceToken = { null })
      val caps = capabilities(hub, at)
      val fresh = prove.again(hub, old, caps, true)
      withContext(NonCancellable) {
        try { open(fresh, caps) } catch (e: Exception) { runCatching { hub.logout() }; throw e }
      }
    }
  }

  /** Tries to read the stored sign-in once more. True when the phone is signed in now. */
  suspend fun readSignInAgain(): Boolean = withContext(Dispatchers.IO) {
    renewing.withLock {
      if (_session.value == null && unread.value != null) identities.load()?.let { id ->
        owner.note(id)
        _session.value = buildSession(id, lastKnown(id.server))
        unread.value = null
      }
      _session.value != null
    }
  }

  private fun lookAgain(): Job = scope.launch {
    for (seconds in listOf(2L, 5L, 10L, 20L, 30L, 60L)) {
      delay(seconds * 1000)
      if (unread.value == null || runCatching { readSignInAgain() }.getOrDefault(false)) return@launch
    }
  }

  /** Gives a phone that was added by QR access to its account, so it can start chats. Keeps everything. */
  suspend fun addPassword(password: String, username: String? = null) {
    if (session.value?.identity?.canManage != true) renew(newToken = false, byPassword(password, username))
  }

  /** [addPassword] with Google. */
  suspend fun addGoogle(idToken: String) {
    if (session.value?.identity?.canManage != true) renew(newToken = false, byGoogle(idToken))
  }

  private suspend fun renew(newToken: Boolean, prove: Prove) = withContext(Dispatchers.IO) {
    renewing.withLock {
      val s = current()
      val before = s.identity
      val hub = OkHttpHub(before.server, deviceToken = { null })
      val caps = capabilities(hub, before.server)
      val fresh = prove.again(hub, before, caps, newToken)
      withContext(NonCancellable) {
        try {
          identities.save(fresh)
        } catch (e: Exception) {
          runCatching { hub.logout() }
          throw e
        }
        s.caps = caps
        s.identity = fresh
        if (newToken) signedOutByHub.value = false
        _signIns.update { it + 1 }
        linkSoon(s)
        // The old account session, if it still lives, has no owner any more.
        before.appToken?.takeIf { it != fresh.appToken }?.let { old -> scope.launch { runCatching { OkHttpHub(before.server, { null }, { old }).logout() } } }
      }
      Unit
    }
  }

  private fun current(): Session = session.value ?: throw HubException.Unauthorized("Not signed in")

  // ---- chat codes and keys ----

  /** Joins from a scanned chat code, or recognises a chat I am in; either way its key opens the stored messages. */
  suspend fun joinChat(link: QrLink.Join): JoinedChat = withContext(Dispatchers.IO) {
    val s = current()
    val joined = s.flows.accept(link)
    try {
      s.engine.refreshChats()
    } catch (e: HubException) {
      // The key is saved and scanning again is harmless; without a row there is nothing to open yet.
      if (store.chat(joined.chatId) == null) throw e
    }
    val key = link.key?.let(Enc1Key::parse)
    val locked = if (key != null) s.engine.addKey(joined.chatId, key) else s.engine.unlock(joined.chatId)
    scope.launch { runCatching { s.engine.sync(joined.chatId) } }
    JoinedChat(joined.chatId, joined.alreadyMember, locked)
  }

  /** Whether this phone has a key for [chatId], live. */
  fun hasKey(chatId: String): Flow<Boolean> = keys.version.map { keys.key(chatId) != null }.distinctUntilChanged()

  /**
   * Whether this phone may make a new key for [chatId]. On hubs with `key-id` only the owner can tell the hub
   * about it, and a key the hub does not know looks outdated to whoever scans it. False while my role is
   * unknown (offline). Typing a key by hand (`ChatEngine.changeKey`) stays open to every member.
   */
  suspend fun canMakeKey(chatId: String): Boolean {
    val s = session.value ?: return false
    if (!s.caps.keyId) return true
    return s.flows.canTryManage() && chatRole(chatId) == ChatRole.OWNER
  }

  /**
   * Makes a new key for [chatId], tells the hub, and switches this phone to it. Returns how many stored
   * messages stay locked. Throws when the old key stays in force (NeedsAccountException: not the owner).
   * The whole sequence is here: call nothing before or after it. A kill or a lost connection at any step
   * is settled at the next sync by what the hub names. Show the chat's code afterwards.
   */
  suspend fun makeNewKey(chatId: String): Int = withContext(Dispatchers.IO) {
    val s = current()
    s.flows.makeNewKey(chatId)
    s.engine.unlock(chatId)
  }

  /** Takes the chat keys this phone lacks out of the "Add another phone" code of my other phone. */
  suspend fun unlockFromPhone(link: QrLink.Pair): PhoneUnlock = withContext(Dispatchers.IO) {
    val s = current()
    val server = s.identity.server
    val found = s.flows.keysFromPhone(link) { token -> OkHttpHub(server, deviceToken = { token }) }
    var added = 0
    var locked = 0
    for ((chatId, key) in found) {
      if (keys.history(chatId).any { it.keyId == key.keyId }) continue
      added++
      locked += s.engine.addKey(chatId, key, preferNew = false)
    }
    PhoneUnlock(added, locked)
  }

  private val makingCode = Mutex()

  /** The code for a new two-person chat; shows the unused waiting chat again when there is one. */
  suspend fun directCode(): ChatCode = withContext(Dispatchers.IO) {
    makingCode.withLock {
      val s = current()
      val chat = s.engine.unusedWaitingChat() ?: s.flows.createChat("", direct = true).let { id ->
        s.engine.refreshChats()
        checkNotNull(store.chat(id)) { "The new chat is not there yet. Please try again." }
      }
      s.flows.inviteCode(chat)
    }
  }

  /** The code of a chat I am in. [fresh]: a new one, for example after the shown one was used up or expired. */
  suspend fun chatCode(chatId: String, fresh: Boolean = false): ChatCode = withContext(Dispatchers.IO) {
    current().flows.inviteCode(requireNotNull(store.chat(chatId)) { "Unknown chat" }, fresh)
  }

  /** What is behind a chat code; works signed out. */
  suspend fun previewChatCode(link: QrLink.Join): InvitePreview {
    val server = normalize(link.server ?: session.value?.identity?.server ?: BuildConfig.DEFAULT_HUB_URL)
    return OkHttpHub(server, deviceToken = { null }).previewInvite(link.inviteToken)
  }

  // ---- opening a chat ----

  /**
   * Opens [chatId]: notes where reading stopped, and only then lets the chat be marked read.
   * Null when nothing is unread.
   */
  suspend fun enterChat(chatId: String): UnreadStart? {
    val read = store.chat(chatId)?.readCursor ?: 0
    val first = db.chats().firstUnreadId(chatId, read)?.let { UnreadStart(it, db.chats().unreadCount(chatId, read)) }
    openChatId.value = chatId
    session.value?.let { s -> scope.launch { runCatching { s.engine.markRead(chatId) } } }
    return first
  }

  /** The chat left the screen. Ignored when another chat was opened meanwhile. */
  fun leaveChat(chatId: String) { openChatId.compareAndSet(chatId, null) }

  // ---- role ----

  private val roles = ConcurrentHashMap<String, ChatRole>()

  /** My role in [chatId]: from the hub, else what it said last; null when never learned. */
  suspend fun chatRole(chatId: String): ChatRole? {
    val s = session.value ?: return null
    val asked = try {
      s.flows.role(chatId) ?: return null
    } catch (e: HubException) {
      null
    }
    if (asked != null) { roles[chatId] = asked; return asked }
    roles[chatId]?.let { return it }
    // Offline: a two-person chat carries its maker's name.
    val chat = store.chat(chatId)?.takeIf { it.direct } ?: return null
    return if (Chat.directCreator(chat.name) == s.identity.username) ChatRole.OWNER else ChatRole.MEMBER
  }

  /** The one thing to offer for getting rid of [chatId]; null while my role is unknown. */
  suspend fun chatExit(chatId: String): ChatExit? {
    if (store.chat(chatId)?.gone != false) return ChatExit.REMOVE_FROM_PHONE
    return when (chatRole(chatId)) {
      null -> null
      ChatRole.OWNER -> ChatExit.DELETE_FOR_EVERYONE
      ChatRole.MEMBER, ChatRole.READ_ONLY -> ChatExit.LEAVE
    }
  }

  // ---- before signing out ----

  suspend fun localCounts(): LocalCounts = archive.counts()

  /** Writes every chat as text into one zip. [onChat] reports progress. Does not close [out]. */
  suspend fun saveAllChats(out: OutputStream, onChat: (done: Int, total: Int) -> Unit = { _, _ -> }) = archive.writeAll(out, onChat)

  /** The hub's capabilities; an old hub without the endpoint gives the defaults. Throws when the hub cannot be reached. */
  private suspend fun capabilities(hub: OkHttpHub, server: String): HubCapabilities = try {
    HubCapabilities.from(hub.capabilities().also { hubs.remember(server, it) })
  } catch (e: HubException.NotFound) {
    hubs.remember(server, null)
    HubCapabilities.CURRENT.copy(fromHub = true)
  }

  private suspend fun fetchCapabilities(hub: OkHttpHub, server: String): HubCapabilities? =
    try { capabilities(hub, server) } catch (e: HubException) { null }

  /**
   * Forgets everything on this phone: identity, keys and local history. On the hub,
   * first disables this device and ends the app session (best effort, see AccountFlows.signOut).
   */
  suspend fun signOut() = withContext(Dispatchers.IO) {
    renewing.withLock {
      session.value?.let { s ->
        if (!s.caps.fromHub) fetchCapabilities(s.hub, s.identity.server)?.let { s.caps = it }
        s.flows.signOut()
      }
      withContext(NonCancellable) { wipe() }
    }
  }

  private suspend fun wipe() {
    // From here on the old session cannot write: whatever was on its way must not land in the emptied database.
    session.value?.close()
    _session.value = null
    signedOutByHub.value = false
    pendingChatCode.value = null
    pendingSignUp.value = null
    newGooglePerson.value = null
    forgetGoogle(appContext)
    roles.clear()
    images.clear()
    openChatId.value = null
    pendingShare.value = null
    pendingOpenChat.value = null
    eraseStores()
    unread.value = null
  }

  /** Everything stored that belongs to the signed-in person. May run again after it was cut off. */
  private suspend fun eraseStores() {
    owner.startErasing()
    prefs.setMyAvatarVersion(null)
    agentDrafts.clear()
    avatars.clear()
    leftovers.clear()
    newChats.clear()
    secure.clear()
    keys.forget()
    computers.forget()
    pendingComputer.value = null
    db.clearAllTables()
    media.deleteAll()
    // The user's photos, the default wallpaper included: it falls back to the LinkWell one.
    if (com.linkwell.app.data.WallpaperFiles.isPicture(prefs.defaultWallpaper.value)) prefs.setDefaultWallpaper(null)
    wallpapers.deleteAll()
    com.linkwell.app.ui.share.ChatShortcuts.clear(appContext)
    owner.clear() // last: until then the next start goes on erasing
  }

  /** Deletes one chat's history on this phone only (the hub copy is untouched; it is not fetched again). */
  suspend fun clearHistory(chatId: String) = withContext(Dispatchers.IO) {
    current().engine.clearHistory(chatId)
    media.deleteChat(chatId)
  }

  /** Removes a chat this phone can no longer use (left or removed) entirely from the phone. */
  suspend fun deleteChatLocally(chatId: String) = withContext(Dispatchers.IO) {
    clearHistory(chatId)
    val wallpaper = db.chats().prefs(chatId)?.wallpaper
    db.withTransaction {
      db.chats().deleteMessages(chatId)
      db.chats().deleteChat(chatId)
      db.chats().deletePrefs(chatId)
    }
    wallpapers.deleteOf(chatId, wallpaper, inUse = db.chats().wallpapers() + prefs.defaultWallpaper.value)
    invites.put(chatId, null)
    roles.remove(chatId)
  }

  companion object {
    fun normalize(url: String): String = url.trim().trimEnd('/').let { if ("://" in it) it else "https://$it" }
  }
}
