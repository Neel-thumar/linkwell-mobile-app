package com.linkwell.app.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ChatNote
import com.linkwell.app.ui.components.DayDivider
import com.linkwell.app.ui.components.JumpToLatest
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.components.UnreadDivider
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Peers
import com.linkwell.core.chat.SendState
import com.linkwell.core.chat.call
import com.linkwell.core.control.Control
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the rows need besides the messages themselves. */
@Immutable
data class ListLook(
  val group: Boolean = false, val canReply: Boolean = false, val readUpTo: Long = 0, val textScale: Float = 1f,
  val starred: Set<String> = emptySet(), val reactions: Map<String, Reactions> = emptyMap(), val highlight: String? = null, val flash: String? = null,
  val busy: Map<String, String> = emptyMap(), val older: Older = Older.Idle,
  /** Commands of mine that the computer calls dangerous. */
  val dangerous: Set<String> = emptySet(),
  /** The other person's name, to tell once when the first message will be seen. Null in groups and with computers. */
  val otherName: String? = null,
  /** Not after I left or was removed: then a line of locked messages does nothing. */
  val canUnlock: Boolean = true,
)

/** Shown instead of messages in an empty chat. */
@Immutable
data class EmptyChat(val text: String, val action: String? = null, val private: Boolean = false, val onAction: () -> Unit = {})

/** The messages, newest at the bottom. Only what is loaded; [onRetryOlder] after older ones could not be fetched. */
@Composable
internal fun MessageList(
  rows: Rows, look: ListLook, events: MessageEvents, state: LazyListState, modifier: Modifier = Modifier, peers: Peers = Peers(), empty: EmptyChat? = null, onRetryOlder: () -> Unit = {},
) {
  val density = LocalDensity.current
  // Text size of messages (You › Look and text size): scales only the conversation.
  CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * look.textScale)) {
    val move = !Motion.reduced
    LazyColumn(
      modifier.fillMaxSize().testTag("messages"), state, reverseLayout = true, verticalArrangement = Arrangement.Bottom,
      contentPadding = PaddingValues(start = Space.m, end = Space.m, top = Space.s, bottom = 10.dp),
    ) {
      items(rows.items, key = { it.key }, contentType = ::kindOf) { item ->
        val place = if (move) Modifier.animateItem() else Modifier
        when (item) {
          is ChatItem.Day -> Box(place) { DayDivider(item.label) }
          is ChatItem.Unread -> Box(place) { UnreadDivider(item.count) }
          is ChatItem.Locked -> LockedLine(item.words, flash = look.flash in item.ids, place, onClick = if (look.canUnlock) ({ events.tap(item.newest) }) else null)
          is ChatItem.Msg -> Message(item, rows, look, events, peers, place)
        }
      }
      if (rows.items.isEmpty() && empty != null) item("empty") { EmptyNote(empty) }
      if (rows.page.hasOlder) item("older", "older") {
        Box(Modifier.fillMaxWidth().heightIn(min = Space.huge), contentAlignment = Alignment.Center) {
          when (look.older) {
            Older.Idle -> Unit
            Older.Loading -> LateSpinner()
            Older.Failed -> ChatNote("Couldn't get older messages. Tap to try again.", icon = LwIcons.Refresh, onClick = onRetryOlder)
            Older.Paused -> ChatNote("Show older messages", onClick = onRetryOlder)
          }
        }
      }
    }
  }
}

private fun kindOf(item: ChatItem): Any = when (item) {
  is ChatItem.Day -> "day"
  is ChatItem.Unread -> "unread"
  is ChatItem.Locked -> "locked"
  is ChatItem.Msg -> item.m.content
}

/** Messages this phone cannot open yet. A tap leads to the ways to unlock; [flash] after a jump to one of them. */
@Composable
private fun LockedLine(words: String, flash: Boolean, modifier: Modifier, onClick: (() -> Unit)?) {
  val lit by animateFloatAsState(if (flash) 1f else 0f, Motion.spec(400), label = "flash")
  val accent = LinkWellTheme.colors.accent
  ChatNote(words, modifier.drawBehind {
    // From edge to edge of the screen, as for a bubble.
    val side = Space.m.toPx()
    if (lit > 0f) drawRect(accent, Offset(-side, 0f), Size(size.width + 2 * side, size.height), alpha = 0.22f * lit)
  }, LwIcons.LockOutline, onClick, clickLabel = "Unlock")
}

@Composable
private fun Message(item: ChatItem.Msg, rows: Rows, look: ListLook, events: MessageEvents, peers: Peers, modifier: Modifier) {
  val m = item.m
  when (m.content) {
    Content.SYSTEM -> ChatNote(m.body.orEmpty(), modifier, icon = remember(m.raw) { m.call }?.let { if (it.video) LwIcons.Videocam else LwIcons.Call })
    Content.CONTROL -> item.control?.let { control ->
      Box(modifier) { ControlRow(m, control, rows.answered, events.command, events.confirm, events.form, dangerous = (control as? Control.Confirm)?.re in look.dangerous,
        acts = (control as? Control.Card)?.let { rows.acts[it.id] }.orEmpty(), onAction = events.action, onCardForm = events.cardForm, onReply = { events.reply(m) }) { events.tap(m) } }
    }
    else -> {
      val read = m.mine && m.cursor.let { it != null && it <= look.readUpTo }
      MessageRow(
        item, look.group, events, modifier,
        attachment = rows.page.attachments[m.localId], quote = remember(m, rows.page.replied, rows.page.attachments) { quoteOf(m, rows.page.replied, rows.page.attachments) },
        reactions = m.serverId?.let { look.reactions[it] }, read = read, starred = m.localId in look.starred,
        canReply = look.canReply && m.serverId != null && !m.deleted, photoVersion = if (look.group && !m.mine) peers.byDevice(m.senderDeviceId)?.avatarVersion else null,
        highlight = look.highlight, flash = look.flash == m.localId, busy = look.busy[m.localId],
        hint = look.otherName?.takeIf { !read && isFirstEver(m, rows) }?.let { "$it will see this when they open LinkWell." },
      )
    }
  }
}

/** The only message of the chat so far, and it is on its way to them. */
internal fun isFirstEver(m: com.linkwell.core.chat.ChatMessage, rows: Rows): Boolean =
  m.mine && m.state == SendState.SENT && !rows.page.hasOlder && rows.page.messages.size == 1

@Composable
private fun EmptyNote(empty: EmptyChat) = Column(Modifier.fillMaxWidth().padding(vertical = Space.l), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s)) {
  ChatNote(empty.text, icon = if (empty.private) LwIcons.LockOutline else null)
  empty.action?.let { LwButton(it, empty.onAction, kind = ButtonKind.Secondary) }
}

/** Pages stored on this phone come at once: only a wait for the server shows a spinner. */
@Composable
private fun LateSpinner() {
  var late by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { delay(300); late = true }
  if (late) Spinner()
}

/**
 * The list together with where it stands: opens at the first unread message or the wanted one, stays put when messages come above
 * or below, follows new ones only at the bottom, and asks for older ones near the top.
 */
@Composable
internal fun Conversation(
  model: ConversationModel, rows: Rows, look: ListLook, events: MessageEvents, state: LazyListState, peers: Peers, empty: EmptyChat?, modifier: Modifier = Modifier,
) {
  val now by rememberUpdatedState(rows)
  val chat by model.chat.collectAsStateWithLifecycle()
  val reduced = Motion.reduced

  suspend fun place(jump: Jump, index: Int) {
    val view = snapshotHeight(state)
    // In a list that starts at the bottom, a negative offset lifts the row above the lower edge; the list stops at its end by itself.
    state.scrollToItem(index, if (jump.top) -(view * 4 / 5) else -(view * 2 / 5))
    if (jump.top) {
      // The line's own height is only known now: bring it to the upper edge.
      val line = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == jump.key }
      if (line != null) state.scrollToItem(index, -(view - line.size).coerceAtLeast(0))
    }
    model.atBottom = !state.canScrollBackward
    if (jump.flash) model.flash = jump.key
  }

  // First place, before anything is visible.
  LaunchedEffect(model.arrived, rows, model.jump) {
    if (model.placed || !model.arrived) return@LaunchedEffect
    val jump = model.jump
    if (jump != null) {
      val index = rows.index[jump.key]
      if (index == null) {
        // Its page is on the way; the next [rows] starts this again. If it never comes, open at the newest.
        delay(700)
      } else {
        place(jump, index)
        // The last one read stands above the line. Without a line everything is read, also below a search hit.
        model.seen = rows.index[ConversationModel.UNREAD]?.let { rows.items.getOrNull(it + 1)?.key ?: ConversationModel.UNREAD }
      }
    } else state.scrollToItem(0)
    if (model.seen == null) model.seen = rows.items.firstOrNull()?.key
    model.placed = true
    model.jump = null
  }
  // Later jumps: a search hit, a quote, messages that came in while I was away.
  LaunchedEffect(model.jump, rows) {
    val jump = model.jump
    if (jump == null || !model.placed) return@LaunchedEffect
    place(jump, rows.index[jump.key] ?: return@LaunchedEffect)
    model.jump = null
  }
  LaunchedEffect(model.flash) { if (model.flash != null) { delay(1_600); model.flash = null } }

  // At the bottom or not: only the person's own scrolling changes it, not a message that comes in below.
  LaunchedEffect(state, model.placed) {
    if (!model.placed) return@LaunchedEffect
    snapshotFlow { Triple(state.isScrollInProgress, !state.canScrollBackward, state.firstVisibleItemIndex) }.collect { (moving, bottom, first) ->
      if (moving || bottom) model.atBottom = bottom
      val seen = model.seen?.let { now.index[it] }
      if (seen == null || first < seen) now.items.getOrNull(first)?.let { model.seen = it.key }
    }
  }
  LaunchedEffect(model.atBottom) { if (model.atBottom && model.placed) model.shrink() }

  // Follow new messages at the bottom, and always my own.
  var followed by remember { mutableStateOf(rows.items.firstOrNull()?.key) }
  LaunchedEffect(rows.items.firstOrNull()?.key, model.catchingUp) {
    val newest = rows.items.firstOrNull()
    if (newest == null || newest.key == followed || !model.placed) { followed = newest?.key; return@LaunchedEffect }
    val mine = (newest as? ChatItem.Msg)?.m?.mine == true
    if (model.catchingUp && !mine) return@LaunchedEffect // until it is known what is unread
    val added = followed == null || rows.index[followed!!].let { it != null && it > 0 }
    followed = newest.key
    if (model.jump != null || model.searching) return@LaunchedEffect
    if (model.atBottom || (mine && added)) {
      toNewest(state, reduced)
      model.atBottom = true
    }
  }

  // Older messages, from this phone or the server, a little before they are needed.
  LaunchedEffect(state, model.placed, model.older == Older.Failed || model.older == Older.Paused) {
    if (!model.placed || model.older == Older.Failed || model.older == Older.Paused) return@LaunchedEffect
    fun near(): Boolean {
      val info = state.layoutInfo
      return now.page.hasOlder && info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 12
    }
    // Locked messages of a day are one row: without a limit a long locked chat would be fetched whole to fill the screen.
    var fruitless = 0
    snapshotFlow { near() to now.items.size }.distinctUntilChanged().filter { it.first }.collect {
      while (near()) {
        val before = now.items.size
        if (!model.loadOlder()) break
        withFrameNanos {} // the list has to know the new rows before it is asked again
        withFrameNanos {}
        fruitless = fruitlessLoads(fruitless, now.items.size - before)
        if (fruitless >= MAX_FRUITLESS && now.page.hasOlder) { model.pauseOlder(); break }
      }
    }
  }

  val below by remember(state) { derivedStateOf { val r = now; r.theirsNewerThan(minOf(state.firstVisibleItemIndex, model.seen?.let { r.index[it] } ?: 0)) } }
  val away by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 2 } }
  val scope = rememberCoroutineScope()
  Box(modifier.fillMaxSize()) {
    MessageList(rows, look.copy(canUnlock = chat?.gone != true), events, state, Modifier.graphicsLayer { alpha = if (model.placed) 1f else 0f }, peers, empty, model::retryOlder)
    JumpToLatest(away && model.placed, below, {
      // A place still waited for must not pull the list back up.
      model.jump = null
      scope.launch { toNewest(state, reduced); model.atBottom = true }
    }, Modifier.align(Alignment.BottomEnd).padding(Space.m))
  }
}

private suspend fun toNewest(state: LazyListState, reduced: Boolean) = goToNewest(
  place = { state.firstVisibleItemIndex }, atEnd = { !state.canScrollBackward }, reduced,
  jump = { state.scrollToItem(it) }, glide = { state.animateScrollToItem(0) }, frame = { withFrameNanos {} },
)

/** Pages in a row that brought (almost) nothing to see. A day header or two do not count as something. */
internal fun fruitlessLoads(before: Int, newRows: Int): Int = if (newRows > 3) 0 else before + 1
internal const val MAX_FRUITLESS = 5

/** So far the list glides; from further away it first jumps to here. */
internal const val GLIDE_ROWS = 12
private const val NEWEST_TRIES = 10

/**
 * To the very newest message, from any distance. Rows change on the way (messages come in, the window grows or starts again small),
 * and the list then keeps the row it shows, not place 0: so after each move it looks again, and the later moves are jumps.
 * A finger on the list cancels it, as with any scroll.
 */
internal suspend fun goToNewest(place: () -> Int, atEnd: () -> Boolean, reduced: Boolean, jump: suspend (Int) -> Unit, glide: suspend () -> Unit, frame: suspend () -> Unit) {
  if (!reduced) {
    if (place() > GLIDE_ROWS) jump(GLIDE_ROWS)
    glide()
    frame()
  }
  var tries = 0
  while (!atEnd() && tries++ < NEWEST_TRIES) { jump(0); frame() }
}

private suspend fun snapshotHeight(state: LazyListState): Int {
  fun height() = state.layoutInfo.let { it.viewportSize.height - it.beforeContentPadding - it.afterContentPadding }
  return withTimeoutOrNull(500) { snapshotFlow { height() }.first { it > 0 } } ?: 0
}
