package com.linkwell.app.data.db

import androidx.compose.runtime.Immutable
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.SendState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a chat screen shows: the newest part of a chat, oldest first. */
@Immutable
data class ChatPage(
  val messages: List<ChatMessage> = emptyList(),
  /** By message local id; for [messages] and the messages they quote. */
  val attachments: Map<String, Attachment> = emptyMap(),
  /** Quoted messages by hub id, also ones older than [messages]. */
  val replied: Map<String, ChatMessage> = emptyMap(),
  /** [ChatWindow.loadOlder] can bring more, from this phone or the hub. */
  val hasOlder: Boolean = false,
)

/**
 * The part of a chat that is on screen, instead of its whole history: a chat with 20,000 messages
 * opens like one with 60. Starts at the newest [pageSize] and only grows, so scrolling up never loses
 * its place when messages arrive. Rows that did not change keep their object, so Compose skips them.
 * Keep one per open chat (`remember(chatId)` or a ViewModel). [loadFromHub] is ChatEngine.loadOlder.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatWindow(
  private val dao: ChatDao,
  private val chatId: String,
  private val pageSize: Int = 60,
  private val loadFromHub: suspend () -> Boolean,
) {
  /** Lowest cursor shown. Null until first asked. */
  private val floor = MutableStateFlow<Long?>(null)
  private val growing = Mutex()

  val page: Flow<ChatPage> = flow {
    start()
    var last = ChatPage()
    emitAll(
      floor.filterNotNull().flatMapLatest { from ->
        combine(dao.messagesFrom(chatId, from), dao.attachmentTicks(chatId), dao.chatFlow(chatId).map { it?.olderCursor != null }.distinctUntilChanged()) { rows, _, hub ->
          val messages = failedInPlace(rows.map { it.toModel() })
          val quoted = missingQuotes(messages).chunked(MAX_ARGS).flatMap { dao.messagesByServerId(it) }.map { it.toModel() }
          val ids = messages.filter { it.content == com.linkwell.core.chat.Content.MEDIA }.map { it.localId } + quoted.map { it.localId }
          val files = ids.chunked(MAX_ARGS).flatMap { dao.attachmentsOf(it) }.map { it.toModel() }
          buildPage(last, messages, quoted, files, hasOlder = hub || dao.hasBelow(chatId, from)).also { last = it }
        }
      },
    )
  }.distinctUntilChanged().flowOn(Dispatchers.Default)

  private suspend fun start() = growing.withLock {
    if (floor.value == null) floor.value = dao.cursorBack(chatId, Long.MAX_VALUE, pageSize - 1) ?: 0
  }

  /**
   * Shows one more page: from this phone when it has one, else from the hub. False when there is nothing
   * older. Calls while one is running wait for it. Safe on the main thread; throws HubException offline.
   */
  suspend fun loadOlder(): Boolean {
    start()
    return growing.withLock {
      val from = floor.value ?: 0
      if (dao.hasBelow(chatId, from)) {
        floor.value = dao.cursorBack(chatId, from, pageSize - 1) ?: 0
        true
      } else {
        // With the floor at 0 everything the hub sends shows by itself.
        floor.value = 0
        loadFromHub()
      }
    }
  }

  /** Makes sure [localId] is in [page] with some lines before it (search hit, quote, star, first unread). False when it is not stored. */
  suspend fun reveal(localId: String): Boolean {
    start()
    val m = dao.messageByLocalId(localId)?.takeIf { !it.hidden } ?: return false
    val at = m.cursor ?: return true
    growing.withLock { if (at < (floor.value ?: 0) + 1) floor.value = dao.cursorBack(chatId, at, CONTEXT_LINES) ?: 0 }
    return true
  }

  private companion object {
    /** SQLite allows 999 arguments on old Androids. */
    const val MAX_ARGS = 900
    const val CONTEXT_LINES = 20
  }
}

/**
 * Unsent messages come last in [rows]. Right while they wait; a failed one belongs where it was written, or everything
 * sent after it would jump above it and out of sight.
 */
internal fun failedInPlace(rows: List<ChatMessage>): List<ChatMessage> {
  val (failed, rest) = rows.partition { it.cursor == null && it.state == SendState.FAILED }
  if (failed.isEmpty()) return rows
  val out = ArrayList(rest)
  for (m in failed.asReversed()) out.add(out.indexOfLast { it.cursor != null && it.createdAt <= m.createdAt } + 1, m)
  return out
}

/** Hub ids quoted by [messages] that are not among them. */
internal fun missingQuotes(messages: List<ChatMessage>): List<String> {
  val quoted = messages.mapNotNullTo(HashSet()) { it.replyTo }
  if (quoted.isEmpty()) return emptyList()
  messages.forEach { quoted.remove(it.serverId) }
  return quoted.toList()
}

/** The next page, made of the objects of [last] wherever nothing changed. Returns [last] itself when it is the same. */
internal fun buildPage(last: ChatPage, messages: List<ChatMessage>, quoted: List<ChatMessage>, files: List<Attachment>, hasOlder: Boolean): ChatPage {
  val before = last.messages.associateBy { it.localId }
  val list = messages.map { m -> before[m.localId]?.takeIf { it == m } ?: m }
  val wanted = list.mapNotNullTo(HashSet()) { it.replyTo }
  val replied = HashMap<String, ChatMessage>()
  if (wanted.isNotEmpty()) for (m in quoted + list) m.serverId?.let { id -> if (id in wanted) replied[id] = last.replied[id]?.takeIf { it == m } ?: m }
  val attachments = files.associate { a -> a.messageLocalId to (last.attachments[a.messageLocalId]?.takeIf { it == a } ?: a) }
  val next = ChatPage(
    if (list == last.messages) last.messages else list,
    if (attachments == last.attachments) last.attachments else attachments,
    if (replied == last.replied) last.replied else replied,
    hasOlder,
  )
  return if (next == last) last else next
}
