package com.linkwell.app.ui.chats

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.data.db.ended
import com.linkwell.app.data.db.searchText
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.common.KnownFace
import com.linkwell.app.data.inOrder
import com.linkwell.app.ui.common.KnownFaces
import com.linkwell.app.ui.common.typingText
import com.linkwell.app.ui.settings.PhoneKind
import com.linkwell.app.ui.settings.myPhones
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Peers
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** While there are no chats at all: is that certain? */
enum class Emptiness {
  /** The first check has not finished: placeholders. */
  Unknown,
  /** It cannot finish now. */
  Unreachable,
  Certain,
}

/** [all]: every chat, archived ones too (search finds them); null = not read from the database yet. */
data class HomeState(val all: List<ChatLine>? = null, val aiChats: Int = 0, val aiActive: Int = 0, val aiUnread: Int = 0, val emptiness: Emptiness = Emptiness.Unknown) {
  val chats: List<ChatLine> = all.orEmpty().filter { !it.archived }
  val archived: List<ChatLine> = all.orEmpty().filter { it.archived }
}

/** What changes often about the others in a chat; each row reads only its own, so the rest of the list stays as it is. [typing]: "Typing…", or null. */
data class Face(val online: Boolean, val deviceId: String?, val photoVersion: String?, val typing: String? = null)

/**
 * The chat list for home, Archived and the share picker. Everything is worked out off the main thread; it stops a few seconds after the
 * screen is left and keeps the last value, so coming back shows the list, at the same place, in the first frame.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeModel(context: Context) : ViewModel() {
  private val app = context.applicationContext
  private val container = context.app.container
  private val sync = context.app.sync
  private val dao = container.db.chats()
  private val sharing = SharingStarted.WhileSubscribed(5_000)

  private val rows: StateFlow<List<ChatRow>?> = combine(dao.chatRows(), container.newChats.since, ::inOrder).stateIn(viewModelScope, sharing, null)
  private val known = rows.filterNotNull()

  // Reading a key for the first time asks the Keystore, for every chat: the list does not wait for that.
  private var lastLocked = emptySet<String>()
  private val locked: Flow<Set<String>> =
    combine(known.map { all -> all.filter { it.encrypted && !it.gone }.map { it.id } }.distinctUntilChanged(), container.keys.version) { ids, _ -> ids }
      .mapLatest { ids -> ids.filter { container.keys.key(it) == null }.toSet().also { lastLocked = it } }
      .onStart { emit(lastLocked) }.distinctUntilChanged()

  // A computer's chat is a group in which a computer has introduced itself. Asked once per chat, and again while it could still happen.
  private val computers = HashSet<String>()
  private val askedAt = HashMap<String, Long?>()
  private val computerChats: Flow<Set<String>> = known.mapLatest { all ->
    for (r in all) {
      if (r.direct || r.id in computers) continue
      if (r.id in askedAt && (r.lastContent != Content.CONTROL.name || askedAt[r.id] == r.lastCursor)) continue
      if (dao.latestHello(r.id).first() != null) computers += r.id
      askedAt[r.id] = r.lastCursor
    }
    computers.toSet()
  }.onStart { emit(computers.toSet()) }.distinctUntilChanged()

  private val muted: Flow<Set<String>> = combine(app.app.push.available, app.app.push.mutes) { can, mutes -> if (can) mutes.keys else emptySet() }.distinctUntilChanged()

  private val emptiness: Flow<Emptiness> = combine(known.map { it.isEmpty() }.distinctUntilChanged(), sync.lastChecked.map { it != null }.distinctUntilChanged(), sync.connection) { none, checked, link ->
    when {
      !none || checked -> Emptiness.Certain
      link == Connection.NO_INTERNET || link == Connection.CANT_CONNECT -> Emptiness.Unreachable
      else -> Emptiness.Unknown
    }
  }.distinctUntilChanged()

  val state: StateFlow<HomeState> = combine(combine(known, muted, ::Pair), locked, computerChats, container.db.agents().roomRows(), emptiness) { (all, muted), locked, computers, rooms, empty ->
    val me = container.session.value?.identity?.username.orEmpty()
    val now = Instant.now()
    HomeState(
      all.map { chatLine(it, me, it.id in locked, it.id in computers, it.id in muted) },
      rooms.size, rooms.count { !it.ended && runCatching { Instant.parse(it.expiresAt) > now }.getOrDefault(true) },
      rooms.sumOf { it.unread }, empty,
    )
  }.flowOn(Dispatchers.Default).stateIn(viewModelScope, sharing, HomeState())

  private val people: Flow<Map<String, Face>> = combine(
    known.map { all -> all.filter { it.direct && !it.gone }.map { it.id } }.distinctUntilChanged(),
    container.session.flatMapLatest { it?.engine?.peers ?: flowOf(Peers()) },
  ) { ids, peers ->
    val known = KnownFaces.get(app)
    // Nothing heard from the hub since the start: the last known photos.
    if (peers.version == null) return@combine ids.associateWith { id -> known.of(id).let { Face(false, it?.deviceId, it?.version) } }
    ids.associateWith { id ->
      val people = peers.inChat(id)
      val photo = people.firstOrNull { it.avatarVersion != null }
      Face(people.any { it.online }, photo?.deviceId, photo?.avatarVersion)
    }.also { all -> known.save(all.mapValues { (_, f) -> if (f.deviceId != null && f.photoVersion != null) KnownFace(f.deviceId, f.photoVersion) else null }) }
  }

  val faces: StateFlow<Map<String, Face>> = container.session.flatMapLatest { s ->
    if (s == null) return@flatMapLatest people
    combine(people, s.engine.typing.chats) { faces, typing ->
      if (typing.isEmpty()) return@combine faces
      val peers = s.engine.peers.value
      faces + typing.mapNotNull { (id, devices) ->
        // Only two-person chats have a face of their own.
        typingText(devices, peers.inChat(id), group = id !in faces, s.identity.username)?.let { id to (faces[id] ?: Face(false, null, null)).copy(typing = it) }
      }
    }
  }.flowOn(Dispatchers.Default).stateIn(viewModelScope, sharing, emptyMap())

  /**
   * The newest usable chats for launcher shortcuts and direct share; changes only when these four or their names do.
   * None while the app is locked or hides itself: Android would show the names to anyone who holds the icon.
   */
  val shortcuts: Flow<List<ChatRow>> = combine(known, container.prefs.appLock, container.prefs.secureScreen) { all, lock, hide ->
    if (lock || hide) return@combine emptyList()
    val me = container.session.value?.identity?.username
    all.filter { !it.gone && !it.archived && !it.readOnly && !(it.direct && it.hubTitle == me) }.take(4)
  }.distinctUntilChanged { a, b -> a.map { it.id to it.title } == b.map { it.id to it.title } }.flowOn(Dispatchers.Default)

  private var onlyPhone: Boolean? = null
  /** No other phone has this account. False when that is not known: a phone added by code has a sister, and offline nobody can say. */
  suspend fun isMyOnlyPhone(): Boolean = onlyPhone ?: withContext(Dispatchers.IO) {
    val session = container.session.value ?: return@withContext false
    if (!session.identity.canManage) return@withContext false
    val devices = runCatching { session.flows.devices() }.getOrNull() ?: return@withContext false
    myPhones(devices, emptyList(), session.identity.deviceId).none { !it.current && it.kind == PhoneKind.Phone }.also { onlyPhone = it }
  }

  /** Messages on this phone that contain [query] in their text, caption or file name, newest first. */
  suspend fun search(query: String): List<HitLine> = withContext(Dispatchers.Default) {
    val chats = state.value.all.orEmpty().associateBy { it.id }
    dao.searchText(query).map { hitLine(it, chats[it.chatId], query) }
  }
}
