package com.linkwell.app.ui.chat

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linkwell.app.ArrivalNote
import com.linkwell.app.ChatExit
import com.linkwell.app.LinkWellApp
import com.linkwell.app.SOME_STAY_LOCKED
import com.linkwell.app.Session
import com.linkwell.app.data.db.ChatPage
import com.linkwell.app.data.db.ChatWindow
import com.linkwell.app.data.db.ReactionEntity
import com.linkwell.app.data.db.StarredEntity
import com.linkwell.app.data.db.UnreadStart
import com.linkwell.app.data.db.searchInChat
import com.linkwell.app.data.db.toModel
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.components.ReactionCount
import com.linkwell.app.ui.qr.USED_CODE
import com.linkwell.core.account.ApprovalNeededException
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.EngineClosedException
import com.linkwell.core.chat.FileMeta
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import com.linkwell.core.hub.HubException
import com.linkwell.core.live.TypingSender
import com.linkwell.core.links.QrLink
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/** The conversation as the list draws it, newest first. Made off the main thread. */
@Immutable
class Rows(val items: List<ChatItem>, val page: ChatPage, val answered: Set<String>, val acts: Map<String, List<Control.Act>> = emptyMap()) {
  /** Place of each row by key; of every message in a line of locked ones too, so jumps and the reading place find it. */
  val index: Map<String, Int> = HashMap<String, Int>(items.size * 2).also { m ->
    items.forEachIndexed { i, it -> m[it.key] = i; if (it is ChatItem.Locked) it.ids.forEach { id -> m[id] = i } }
  }
  /** For each place, how many messages of others are newer. */
  private val theirsBefore = IntArray(items.size + 1).also { n ->
    items.forEachIndexed { i, it -> n[i + 1] = n[i] + when (it) {
      is ChatItem.Msg -> if (!it.m.mine && it.m.content != Content.SYSTEM) 1 else 0
      is ChatItem.Locked -> it.theirs
      else -> 0
    } }
  }
  fun theirsNewerThan(place: Int): Int = theirsBefore[place.coerceIn(0, items.size)]
}

internal fun rowsOf(page: ChatPage, unread: UnreadStart?, today: LocalDate): Rows {
  val shown = collapseJobCards(page.messages)
  val anchor = unreadAnchor(page.messages, shown, unread?.localId)
  return Rows(buildChatItems(shown, today = today, unreadFrom = anchor, unreadCount = unread?.count ?: 0).asReversed(), page, answeredCards(page.messages), actsOf(page.messages))
}

/** Reactions of one message; equal ones do not redraw the row. */
@Immutable
data class Reactions(val list: List<ReactionCount>)

/** By hub message id. [pending]: my taps the hub has not confirmed yet (emoji, or "" for taking it back). */
internal fun reactionsOf(all: List<ReactionEntity>, me: String, pending: Map<String, String>): Map<String, Reactions> {
  val now = LinkedHashMap<String, LinkedHashMap<String, String>>()
  for (r in all) now.getOrPut(r.messageId) { LinkedHashMap() }[r.deviceId] = r.emoji
  for ((id, emoji) in pending) now.getOrPut(id) { LinkedHashMap() }.let { if (emoji.isEmpty()) it.remove(me) else it[me] = emoji }
  return now.filterValues { it.isNotEmpty() }.mapValues { (_, by) ->
    Reactions(by.values.groupingBy { it }.eachCount().map { (e, n) -> ReactionCount(e, n, mine = by[me] == e) })
  }
}

/** Where the list should go. [top]: put it at the top (the unread line), else about in the middle, and [flash] it. */
@Immutable
data class Jump(val key: String, val top: Boolean = false, val flash: Boolean = true)

enum class Older { Idle, Loading, Failed, /** Several pages brought no new row (all locked): the next ones only on a tap. */ Paused }
enum class Recording { Off, Running, /** Stopped by letting go of the mic, leaving the chat or a call; can still be sent. */ Held }

/**
 * Everything behind one open chat that must outlive rotation and a visit to another screen: the window of messages, where reading
 * stopped, search, the voice recording. The screen draws it; sending goes on in [AppScope] when the screen is gone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ConversationModel(app: LinkWellApp, val session: Session, val chatId: String, private val focus: String?) : ViewModel() {
  private val container = app.container
  private val sync = app.sync
  private val dao = container.db.chats()
  val draft = Drafts.of(container, session, chatId)

  private fun <T> Flow<T>.whileShown(first: T): StateFlow<T> = flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), first)

  // ---- what is shown ----

  private fun newWindow() = ChatWindow(dao, chatId) { session.engine.loadOlder(chatId) }
  private val window = MutableStateFlow(newWindow())
  private val unread = MutableStateFlow<UnreadStart?>(null)

  private val today = flow {
    while (true) {
      val now = ZonedDateTime.now()
      emit(now.toLocalDate())
      delay(now.until(now.toLocalDate().plusDays(1).atStartOfDay(now.zone), ChronoUnit.MILLIS) + 500)
    }
  }

  /** Null until the first page is read. */
  val rows: StateFlow<Rows?> = combine(window.flatMapLatest { it.page }, unread, today) { page, start, day -> rowsOf(page, start, day) }.whileShown(null)
  val chat: StateFlow<Chat?> = dao.chatFlow(chatId).map { it?.toModel() }.distinctUntilChanged().whileShown(null)
  val prefs = dao.prefsFlow(chatId).distinctUntilChanged().whileShown(null)
  /** Null: not read yet. */
  val hasKey: StateFlow<Boolean?> = container.hasKey(chatId).map<Boolean, Boolean?> { it }.flowOn(Dispatchers.IO).whileShown(null)
  val starred: StateFlow<Set<String>> = dao.starredIds(chatId).map { it.toSet() }.distinctUntilChanged().whileShown(emptySet())
  /** A computer's list of actions; null in ordinary chats. */
  val hello: StateFlow<Control.Hello?> = dao.latestHello(chatId).distinctUntilChanged().map { ControlCodec.parseRaw(it) as? Control.Hello }.whileShown(null)
  private val pendingReactions = MutableStateFlow<Map<String, String>>(emptyMap())
  val reactions: StateFlow<Map<String, Reactions>> =
    combine(dao.reactionsFlow(chatId), pendingReactions) { all, mine -> reactionsOf(all, session.identity.deviceId, mine) }.distinctUntilChanged().whileShown(emptyMap())

  var members by mutableStateOf<List<String>?>(null)
    private set
  /** Only a member may leave; an owner deletes the chat in Chat info. */
  var canLeave by mutableStateOf(false)
    private set

  // ---- one-time messages for the snackbar ----

  val says = Channel<String>(Channel.BUFFERED)
  fun say(text: String) { says.trySend(text) }

  /** Work that goes on when the chat is left. Failures are said, unless [quiet] about them. */
  private fun work(quiet: (Throwable) -> Boolean = { false }, block: suspend CoroutineScope.() -> Unit) = AppScope.launch {
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet(e)) say(friendlyError(e)) }
  }

  // ---- arriving ----

  /** The first unread message and the wanted one are known: the list can take its place. */
  var arrived by mutableStateOf(false)
    private set
  /** The list took its first place. False again only in a new process or a newly opened chat. */
  var placed by mutableStateOf(false)
  /** What was written while I was away is still coming in; do not run after it. */
  var catchingUp by mutableStateOf(true)
    private set
  var jump by mutableStateOf<Jump?>(null)
  private var arriving: Job? = null
  private var wroteSince = false

  /** The chat comes on screen (also back from another screen): from now on it is read. */
  fun arrive() {
    ArrivalNote.take(chatId)?.let(::say)
    arriving?.cancel()
    arriving = viewModelScope.launch {
      wroteSince = false
      catchingUp = true
      val before = System.currentTimeMillis()
      val start = container.enterChat(chatId)
      // Everything after this counts as "written while I was away" until the first check is done.
      val base = withContext(Dispatchers.IO) { start?.let { dao.messageByLocalId(it.localId)?.cursor?.minus(1) } ?: dao.newest(chatId)?.cursor ?: 0 }
      val found = focus?.takeIf { !placed }?.let { window.value.reveal(it) }
      if (found == false) say("That message is no longer on this phone.")
      if (start != null) { window.value.reveal(start.localId); unread.value = start }
      if (!placed) { if (jump == null) jump = if (found == true) Jump(focus) else start?.let { Jump(UNREAD, top = true, flash = false) } }
      else if (start != null && atBottom && !searching) goTo(UNREAD, top = true, flash = false)
      arrived = true
      launch { withContext(Dispatchers.IO) { if (dao.prefs(chatId)?.markedUnread == true) dao.updatePrefs(chatId) { it.copy(markedUnread = false) } } }
      launch { learnAbout() }
      launch { draft.follow() }
      try {
        withContext(Dispatchers.IO) { session.engine.sync(chatId) }
      } catch (e: HubException) {
        sync.lastChecked.first { it != null && it > before }
      } catch (e: EngineClosedException) {
        return@launch // signed out meanwhile
      }
      val first = dao.firstUnreadId(chatId, base)
      if (first != null) {
        val late = UnreadStart(first, dao.unreadCount(chatId, base))
        if (late != unread.value) {
          window.value.reveal(first)
          unread.value = late
          if (start == null && atBottom && !wroteSince && !searching && jump == null) goTo(UNREAD, top = true, flash = false)
        }
      }
      catchingUp = false
      AppScope.launch { runCatching { session.engine.markRead(chatId) } }
    }
  }

  fun leave() {
    arriving?.cancel()
    typing.stopped()
    container.leaveChat(chatId)
    draft.flush()
  }

  private suspend fun learnAbout() {
    canLeave = runCatching { container.chatExit(chatId) }.getOrNull() == ChatExit.LEAVE
    val stored = dao.chat(chatId)?.toModel()
    if (stored?.direct != false) return
    if (computerHere == null && helloNow() == null) runCatching { withContext(Dispatchers.IO) { session.flows.computerOf(stored) } }.onSuccess { computerHere = it != null }
    runCatching { withContext(Dispatchers.IO) { session.hub.members(chatId) } }.onSuccess { l ->
      val me = session.identity.username
      members = l.map { it.username }.let { names -> names.filter { it != me } + if (me in names) listOf("You") else emptyList() }
    }
  }

  // ---- moving through the conversation ----

  /** The newest message is in view, or was when the last one came in. */
  var atBottom by mutableStateOf(true)
  /** Newest row seen so far; what is newer counts on the jump button. */
  var seen by mutableStateOf<String?>(null)
  var flash by mutableStateOf<String?>(null)
  var older by mutableStateOf(Older.Idle)
    private set

  fun goTo(key: String, top: Boolean = false, flash: Boolean = true) {
    viewModelScope.launch {
      if (key != UNREAD && !window.value.reveal(key)) { say("That message is no longer on this phone."); return@launch }
      val wanted = Jump(key, top, flash)
      jump = wanted
      // The list takes it as soon as the row is there. Never later, when the person is somewhere else.
      delay(3_000)
      if (jump === wanted) jump = null
    }
  }

  /** One more page of older messages. Returns when it is in [rows], or nothing came. */
  suspend fun loadOlder(): Boolean {
    if (older == Older.Loading) return false
    older = Older.Loading
    val had = rows.value?.page
    return try {
      window.value.loadOlder()
      // The page may hold nothing to see (edits, reactions): do not wait for it for long.
      withTimeoutOrNull(400) { rows.first { it?.page !== had } }
      older = Older.Idle
      true
    } catch (e: HubException) {
      older = Older.Failed
      false
    } finally {
      if (older == Older.Loading) older = Older.Idle
    }
  }
  fun retryOlder() { older = Older.Idle }
  fun pauseOlder() { older = Older.Paused }

  /** After a long way back the window is big, and every change reads all of it: start again small. Only at the bottom, so nothing moves. */
  fun shrink() { if ((rows.value?.page?.messages?.size ?: 0) > BIG) window.value = newWindow() }

  // ---- search in this chat ----

  var searching by mutableStateOf(false)
    private set
  var query by mutableStateOf("")
    private set
  /** Local ids, newest first; all stored messages, not only the loaded ones. */
  private var hits by mutableStateOf<List<String>>(emptyList())
  private var hit by mutableStateOf(0)
  private var finding: Job? = null
  val hitKey: String? get() = if (searching) hits.getOrNull(hit) else null
  val hitWords: String? get() = if (hits.isEmpty()) null else "${hit + 1} of ${hits.size}" + if (hits.size >= 500) "+" else ""

  fun openSearch() { searching = true }
  fun closeSearch() { searching = false; finding?.cancel(); query = ""; hits = emptyList(); hit = 0 }
  fun search(text: String) {
    query = text
    finding?.cancel()
    if (text.isBlank()) { hits = emptyList(); return }
    finding = viewModelScope.launch {
      delay(200)
      val found = dao.searchInChat(chatId, text)
      hits = found
      hit = 0
      found.firstOrNull()?.let { goTo(it, flash = false) }
    }
  }
  /** [by] 1 = older, -1 = newer. Goes round at the ends. */
  fun step(by: Int) {
    if (hits.isEmpty()) return
    hit = (hit + by + hits.size) % hits.size
    goTo(hits[hit], flash = false)
  }

  // ---- writing ----

  private val typing = TypingSender(viewModelScope) { session.engine.sendTyping(chatId, it) }

  /** The user changed the text in the composer (not an edit of an old message). */
  fun type(text: String) {
    draft.type(text)
    typing.typed(text)
  }

  /** Sends what is in the composer. */
  fun send() {
    val text = draft.text.trim()
    if (text.isEmpty()) return
    val reply = draft.reply
    typing.stopped()
    draft.type("")
    draft.reply = null
    sendText(text, reply?.serverId)
  }

  fun sendText(text: String, replyTo: String? = null) {
    wroteSince = true
    AppScope.launch {
      try {
        session.engine.send(chatId, text, replyTo)
      } catch (e: HubException) {
        // The bubble says "Not sent" itself; add only what it does not know.
        if (e !is HubException.Network) say(friendlyError(e))
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // It never became a message: give the text back.
        withContext(Dispatchers.Main) { draft.type(mergeDrafts(draft.text, text)) }
        say(friendlyError(e))
      }
    }
  }

  /** The text stays in the composer until the edit is really made. */
  fun saveEdit() {
    val e = draft.edit ?: return
    val text = e.text.trim()
    if (e.saving || text.isEmpty()) return
    if (text == e.original) { draft.edit = null; return }
    draft.edit = e.copy(saving = true)
    AppScope.launch {
      val result = runCatching {
        val m = checkNotNull(container.store.messageByLocalId(e.localId))
        session.engine.edit(m, text)
      }
      withContext(Dispatchers.Main) {
        val now = draft.edit?.takeIf { it.localId == e.localId }
        if (result.isSuccess) { if (now != null) draft.edit = null } else { if (now != null) draft.edit = now.copy(saving = false); say(friendlyError(result.exceptionOrNull()!!)) }
      }
    }
  }

  /** Not for commands to a computer: [sendControlAgain]. */
  fun retry(m: ChatMessage) { work({ it is HubException.Network }) { session.engine.retry(m.localId) } }

  // ---- messages ----

  /** Notes under bubbles while the hub is asked: "Deleting…". */
  val busy = mutableStateMapOf<String, String>()

  fun react(m: ChatMessage, emoji: String) {
    val id = m.serverId ?: return
    val mine = reactions.value[id]?.list?.firstOrNull { it.mine }?.emoji
    val wanted = if (mine == emoji) "" else emoji
    pendingReactions.update { it + (id to wanted) }
    AppScope.launch {
      try {
        session.engine.react(m, wanted)
        delay(200) // until the stored reaction is drawn, or it would blink
      } catch (e: Exception) {
        say(friendlyError(e))
      } finally {
        pendingReactions.update { if (it[id] == wanted) it - id else it }
      }
    }
  }

  fun star(m: ChatMessage, on: Boolean) = work { if (on) dao.star(StarredEntity(m.localId, chatId, System.currentTimeMillis())) else dao.unstar(m.localId) }

  fun deleteForEveryone(m: ChatMessage) {
    forget(m)
    busy[m.localId] = "Deleting…"
    AppScope.launch {
      val result = runCatching { session.engine.deleteForEveryone(m) }
      withContext(Dispatchers.Main) { busy.remove(m.localId) }
      result.onFailure { say(friendlyError(it)) }
    }
  }

  /** [undoMs]: how long Undo is shown. The message is erased just after, so a tap at the last moment still counts. */
  suspend fun deleteForMe(m: ChatMessage, undoMs: Long) { forget(m); session.engine.deleteWithUndo(m.localId, undoMs + 500) }
  suspend fun undoDelete(m: ChatMessage) { if (!session.engine.undoDelete(m.localId)) say("It was already deleted.") }

  /** A deleted message is no longer answered or edited. */
  private fun forget(m: ChatMessage) {
    if (draft.reply?.localId == m.localId) draft.reply = null
    if (draft.edit?.localId == m.localId) draft.edit = null
  }

  // ---- files ----

  fun fetch(a: Attachment) = work { if (session.engine.downloadAttachment(a.messageLocalId)?.state == AttState.FAILED) say("Couldn't download it. Check your internet and tap to try again.") }

  /** How far each file on its way is, by local id. One that waits for its turn or the connection is missing. */
  val uploads: StateFlow<Map<String, Float>> get() = session.engine.uploads

  /** Takes back a photo or file that is still being sent. May wait as long as one request. */
  fun cancelUpload(m: ChatMessage) {
    if (m.localId in busy) return
    busy[m.localId] = "Stopping…"
    AppScope.launch {
      val result = runCatching { session.engine.cancelUpload(m.localId) }
      withContext(Dispatchers.Main) { busy.remove(m.localId) }
      result.onSuccess { if (!it) say("Already sent") }.onFailure { say(friendlyError(it)) }
    }
  }

  private val recorder = VoiceRecorder(app)
  private var recorded: Recorded? = null
  var recording by mutableStateOf(Recording.Off)
    private set
  private var heldMs by mutableLongStateOf(0)
  val recordedMs: Long get() = if (recording == Recording.Held) heldMs else recorder.elapsedMs

  /** The finger is still on the mic: letting go stops the recording. */
  var holding by mutableStateOf(false)
    private set
  private var pressedAt = 0L

  fun startRecording() {
    if (recording != Recording.Off) return
    VoicePlayer.stop()
    try {
      recorder.start()
      recording = Recording.Running
    } catch (e: Exception) {
      say("The microphone isn't available right now. Another app may be using it.")
    }
  }

  /** A finger went down on the mic. Recording starts at once, so nothing is lost of what a person says who holds it as in other apps. */
  fun pressMic() {
    startRecording()
    if (recording == Recording.Running) { holding = true; pressedAt = SystemClock.elapsedRealtime() }
  }

  /** The finger is up: after a short tap the recording goes on, after a longer press it stops and waits to be sent. */
  fun letGoOfMic() {
    if (!holding) return
    holding = false
    // Already sent, deleted or stopped by a call.
    if (recording != Recording.Running || !wasHeld(SystemClock.elapsedRealtime() - pressedAt)) return
    holdRecording()
    if (recording == Recording.Off) say(TOO_SHORT)
  }

  /** Android turns the microphone off for an app that is not on screen: keep what was said. */
  fun holdRecording() {
    if (recording != Recording.Running) return
    recorded = recorder.finish()
    heldMs = recorded?.ms ?: 0
    recording = if (recorded == null) Recording.Off else Recording.Held
  }

  /** Listen to it before it is sent. */
  fun hearRecording() { recorded?.let { VoicePlayer.toggle(HEARD, it.path) { say("This recording can't be played.") } } }
  private fun hush() { if (VoicePlayer.state.value.id == HEARD) VoicePlayer.stop() }

  fun dropRecording() { hush(); holding = false; recorder.cancel(); recorded?.drop(); recorded = null; recording = Recording.Off }

  fun sendRecording() {
    hush()
    val r = recorded ?: recorder.finish()
    recorded = null
    recording = Recording.Off
    if (r == null) { say(TOO_SHORT); return }
    val reply = draft.reply?.serverId
    draft.reply = null
    wroteSince = true
    work({ it is HubException.Network }) { session.engine.sendFile(chatId, r.take(), FileMeta("audio/mp4", "Voice message.m4a", durationMs = r.ms), null, reply) }
  }

  // ---- computer ----

  /** Commands are never kept for later: one that runs an hour afterwards could surprise. */
  fun sendControl(kind: String, d: JsonObject) { wroteSince = true; work { session.engine.sendControl(chatId, kind, d) } }

  /** A failed command, tap or form once more, as a new one. For a command the phone's lock was asked before, as the first time. */
  fun sendControlAgain(m: ChatMessage) { wroteSince = true; work { session.engine.sendControlAgain(m.localId) } }

  /** What waits for the phone's lock. Here and not in the screen, which Android may rebuild while its PIN page is open. */
  private var afterLock: (() -> Unit)? = null
  fun waitForLock(action: () -> Unit) { afterLock = action }
  fun lockAnswered(yes: Boolean) {
    val action = afterLock ?: return
    afterLock = null
    if (yes) action() else say("Not sent: the lock was not confirmed.")
  }

  /** My computer is in this chat, even if it has not said yet what it can do. */
  private var computerHere: Boolean? = null
  /** The computer's list of actions, read now if need be. */
  suspend fun helloNow(): Control.Hello? = hello.value ?: (ControlCodec.parseRaw(dao.latestHello(chatId).first()) as? Control.Hello)
  /** A command typed now would go out as plain text, past the lock. */
  suspend fun tooEarlyForCommands(): Boolean = computerHere == true && helloNow() == null

  // ---- unlocking ----

  var unlocking by mutableStateOf(false)
    private set

  private fun unlock(block: suspend () -> Int?) {
    if (unlocking) return
    unlocking = true
    AppScope.launch {
      try {
        val locked = block()
        if (locked != null && locked > 0) say(SOME_STAY_LOCKED)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        say(unlockError(e))
      } finally {
        withContext(Dispatchers.Main) { unlocking = false }
      }
    }
  }

  /** A code of this chat, shown by anyone in it. A code of another chat gets its own question instead of being joined here. */
  fun unlockWith(link: QrLink.Join) = unlock {
    val here = checkNotNull(container.store.chat(chatId))
    if (link.key == null) { say("That code can't open this chat. Ask for one shown in the LinkWell app."); return@unlock null }
    if (container.previewChatCode(link).channelName != here.name) { container.pendingChatCode.value = link; return@unlock null }
    val joined = container.joinChat(link)
    if (joined.chatId != chatId) { say("That code is for another chat."); null } else joined.stillLocked
  }

  /** The "Add another phone" code of my other phone. */
  fun unlockWith(link: QrLink.Pair) = unlock {
    container.unlockFromPhone(link)
    if (container.keys.key(chatId) == null) { say("Your other phone can't open this chat either."); null }
    else session.engine.unlock(chatId)
  }

  override fun onCleared() { hush(); recorder.cancel(); recorded?.drop() }

  companion object {
    /** The player's name for the recording that is not sent yet. */
    const val HEARD = "not-sent-yet"
    /** Key of the "new messages" line. */
    const val UNREAD = "unread"
    private const val BIG = 500
  }
}

private const val TOO_SHORT = "Too short. Hold the mic while you speak, or tap it and tap send when you're done."

/** Long enough on the mic to mean "record while I hold". */
internal fun wasHeld(ms: Long): Boolean = ms >= 400

internal fun unlockError(e: Throwable): String = when (e) {
  is DifferentAccountException -> "That phone uses another account."
  is OtherServerException -> "That code is for another LinkWell server."
  is ApprovalNeededException -> "The group's owner has to let you in first."
  is NeedsAccountException -> "This phone has to sign in to your account for that."
  is HubException.BadRequest, is HubException.NotFound, is HubException.Gone -> USED_CODE
  else -> friendlyError(e)
}
