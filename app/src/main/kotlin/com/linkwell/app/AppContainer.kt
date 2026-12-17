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
import com.linkwell.core.chat.Me
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Everything that exists while signed in, built for one server and identity. */
class Session(val identity: Identity, val hub: OkHttpHub, val engine: ChatEngine, val flows: AccountFlows)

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

  private val _session = MutableStateFlow(identities.load()?.let(::buildSession))
  val session: StateFlow<Session?> = _session.asStateFlow()

  /** Chat on screen right now (polled faster and marked read). */
  val openChatId = MutableStateFlow<String?>(null)

  /** Set when the hub rejected our device token; the UI explains and signs out. */
  val signedOutByHub = MutableStateFlow(false)

  val defaultDeviceName: String = "LinkWell · ${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

  private fun buildSession(id: Identity): Session {
    val hub = OkHttpHub(id.server, deviceToken = { id.token })
    val engine = ChatEngine(hub, store, keys, { Me(id.deviceId, id.username) })
    return Session(id, hub, engine, AccountFlows(hub, { id }, keys))
  }

  suspend fun signIn(server: String, username: String, password: String) = start(server) { hub ->
    AccountFlows.signIn(hub, server, username.trim(), password, defaultDeviceName)
  }

  suspend fun signUp(server: String, invite: String, username: String, password: String) = start(server) { hub ->
    AccountFlows.signUp(hub, server, invite.trim(), username.trim(), password, defaultDeviceName)
  }

  suspend fun pair(link: QrLink.Pair, fallbackServer: String) {
    val server = normalize(link.server ?: fallbackServer)
    val publicHub = OkHttpHub(server, deviceToken = { null })
    val id = AccountFlows.pair(publicHub, { token -> OkHttpHub(server, deviceToken = { token }) }, link, server, keys)
    finish(id)
  }

  private suspend fun start(server: String, block: suspend (OkHttpHub) -> Identity) {
    val s = normalize(server)
    val hub = OkHttpHub(s, deviceToken = { null })
    finish(block(hub))
  }

  private suspend fun finish(id: Identity) = withContext(Dispatchers.IO) {
    identities.save(id)
    signedOutByHub.value = false
    _session.value = buildSession(id)
  }

  /** Forgets everything on this phone: identity, keys and local history. */
  suspend fun signOut() = withContext(Dispatchers.IO) {
    _session.value?.flows?.signOut()
    _session.value = null
    openChatId.value = null
    secure.clear()
    db.clearAllTables()
  }

  companion object {
    fun normalize(url: String): String = url.trim().trimEnd('/').let { if ("://" in it) it else "https://$it" }
  }
}
