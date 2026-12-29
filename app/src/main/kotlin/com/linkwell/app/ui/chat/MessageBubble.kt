package com.linkwell.app.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.Bubble
import com.linkwell.app.ui.components.BubbleMeta
import com.linkwell.app.ui.components.BubbleNote
import com.linkwell.app.ui.components.BubbleQuote
import com.linkwell.app.ui.components.BubbleText
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.app.ui.components.PeerAvatar
import com.linkwell.app.ui.components.ReactionCount
import com.linkwell.app.ui.components.ReactionStrip
import com.linkwell.app.ui.components.SenderName
import com.linkwell.app.ui.components.bubbleGap
import com.linkwell.app.ui.components.richText
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.MonoStyle
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.control.Block
import com.linkwell.core.control.CardAction
import com.linkwell.core.control.Control
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** What a tap in the list does. One object for the whole list, so rows are not redrawn for new lambdas. */
@Stable
class MessageEvents(
  /** Tap on the bubble: actions, or try again, or unlock. */
  val tap: (ChatMessage) -> Unit = {},
  val actions: (ChatMessage) -> Unit = {},
  /** Tap on a photo, voice message or file: open, play, download, try again. */
  val file: (ChatMessage, Attachment) -> Unit = { _, _ -> },
  val uploads: StateFlow<Map<String, Float>> = MutableStateFlow(emptyMap()),
  val cancelUpload: (ChatMessage) -> Unit = {},
  val reply: (ChatMessage) -> Unit = {},
  val quote: (Quote) -> Unit = {},
  val react: (ChatMessage, String) -> Unit = { _, _ -> },
  val command: (String, JsonObject?) -> Unit = { _, _ -> },
  val confirm: (Control.Confirm, String) -> Unit = { _, _ -> },
  val form: (Control.Form, JsonObject) -> Unit = { _, _ -> },
  val action: (Control.Card, CardAction) -> Unit = { _, _ -> },
  val cardForm: (Control.Card, Block.Form, JsonObject) -> Unit = { _, _, _ -> },
)

internal fun statusOf(m: ChatMessage, read: Boolean): MessageStatus? = when {
  !m.mine || m.deleted -> null
  m.state == SendState.FAILED -> MessageStatus.Failed
  m.queued -> MessageStatus.WaitingToSend
  m.state == SendState.SENDING -> MessageStatus.Sending
  read -> MessageStatus.Read
  else -> MessageStatus.Sent
}

internal const val NOT_SENT_YET = "Not sent yet. Keep LinkWell open to send it."

/** The ticks in words, for my own message. */
internal fun stateWords(m: ChatMessage, read: Boolean): String? = when (val s = statusOf(m, read)) {
  MessageStatus.WaitingToSend -> NOT_SENT_YET
  else -> s?.words
}

/** The line under a bubble, and whether it is a failure. */
internal fun noteOf(m: ChatMessage, busy: String?, hint: String?): Pair<String, Boolean>? = when {
  busy != null -> busy to false
  m.mine && m.state == SendState.FAILED -> "Not sent. Tap to try again" to true
  m.mine && m.queued -> NOT_SENT_YET to false
  hint != null -> hint to false
  else -> null
}

/** One message with everything around it: whose it is, what it answers, reactions, state. Swipe right to answer. */
@Composable
fun MessageRow(
  item: ChatItem.Msg, group: Boolean, events: MessageEvents, modifier: Modifier = Modifier,
  attachment: Attachment? = null, quote: Quote? = null, reactions: Reactions? = null, read: Boolean = false, starred: Boolean = false,
  canReply: Boolean = false, photoVersion: String? = null, highlight: String? = null, flash: Boolean = false, busy: String? = null, hint: String? = null,
) {
  val m = item.m
  val c = LinkWellTheme.colors
  val lit by animateFloatAsState(if (flash) 1f else 0f, Motion.spec(400), label = "flash")
  SwipeToReply(
    canReply, { events.reply(m) },
    modifier.fillMaxWidth().padding(top = bubbleGap(item.first)).drawBehind {
      // From edge to edge of the screen, over the list's side padding.
      val side = Space.m.toPx()
      if (lit > 0f) drawRect(c.accent, Offset(-side, 0f), Size(size.width + 2 * side, size.height), alpha = 0.22f * lit)
    },
  ) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
      if (group && !m.mine) {
        if (item.last) PeerAvatar(m.senderDeviceId, photoVersion, m.senderName, Sizes.avatarTiny) else Spacer(Modifier.width(Sizes.avatarTiny))
        Spacer(Modifier.width(6.dp))
      }
      Column(Modifier.weight(1f, fill = false), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
        MessageBubble(item, group, events, attachment, quote, statusOf(m, read), starred, highlight, stopping = busy != null)
        if (reactions != null && !m.deleted) ReactionStrip(reactions.list) { r: ReactionCount -> events.react(m, r.emoji) }
        noteOf(m, busy, hint)?.takeUnless { item.waitsHere && it.first == NOT_SENT_YET }?.let { (text, danger) -> BubbleNote(text, danger, onClick = if (danger) ({ events.tap(m) }) else null) }
      }
    }
  }
}

@Composable
private fun MessageBubble(
  item: ChatItem.Msg, group: Boolean, events: MessageEvents, attachment: Attachment?, quote: Quote?, status: MessageStatus?, starred: Boolean, highlight: String?, stopping: Boolean,
) {
  val m = item.m
  val file = attachment?.takeIf { !m.deleted }
  val named = group && !m.mine && item.first
  val above: (@Composable () -> Unit)? = if (named || quote != null) ({
    if (named) SenderName(m.senderName, m.senderName)
    quote?.let { q -> BubbleQuote(q.name, q.text, q.colorKey, m.mine, onClick = if (q.localId != null) ({ events.quote(q) }) else null) }
  }) else null
  val meta: @Composable () -> Unit = { BubbleMeta(item.time, m.mine, status = status, edited = m.edited && !m.deleted, starred = starred) }
  val holds = !m.deleted
  Bubble(
    m.mine, Modifier.longPress(holds) { events.actions(m) }, item.first, item.last, flush = file != null,
    onClick = if (holds) ({ events.tap(m) }) else null,
  ) {
    if (file != null) FileBody(m, file, rememberSending(m, events.uploads, stopping, events.cancelUpload), above, highlight, meta) { events.file(m, file) }
    else WordsBody(m, highlight, above, meta)
  }
}

@Composable
private fun WordsBody(m: ChatMessage, highlight: String?, above: (@Composable () -> Unit)?, meta: @Composable () -> Unit) {
  val plain = !m.deleted && (m.content == Content.TEXT || (m.content == Content.MEDIA && !m.body.isNullOrBlank()))
  when {
    plain -> BubbleText(linked(m.body.orEmpty(), highlight, m.mine), m.mine, above = above, meta = meta)
    m.content == Content.OTHER && !m.deleted -> BubbleText(AnnotatedString(m.body.orEmpty()), m.mine, style = MonoStyle, above = above, meta = meta)
    else -> BubbleText(AnnotatedString(messageWords(m)), m.mine, quiet = true, above = above, meta = meta)
  }
}

@Composable
private fun ColumnScope.FileBody(m: ChatMessage, a: Attachment, sending: Sending?, above: (@Composable () -> Unit)?, highlight: String?, meta: @Composable () -> Unit, onTap: () -> Unit) {
  val beside = Modifier.padding(horizontal = 9.dp)
  above?.let { Column(beside.padding(top = 5.dp)) { it() } }
  // One width for the file and the words under it.
  val wide = Modifier.width(if (a.isImage) photoWidth(a) else 264.dp)
  when {
    a.isImage -> PhotoContent(a, if (m.mine) "Your photo" else "Photo from ${m.senderName}", sending, onTap)
    a.isAudio -> Box(wide.padding(start = 6.dp, end = 9.dp, top = 4.dp)) { VoiceContent(a, m.mine, sending, meta.takeIf { m.body.isNullOrBlank() }, onTap) }
    else -> Box(wide) { FileContent(a, m.mine, sending, onTap) }
  }
  val caption = m.body?.takeIf { it.isNotBlank() }
  if (caption != null) Box(wide.then(beside).padding(top = 6.dp, bottom = 3.dp)) { BubbleText(linked(caption, highlight, m.mine), m.mine, Modifier.fillMaxWidth(), meta = meta) }
  else if (!a.isAudio) Box(Modifier.align(Alignment.End).then(beside).padding(top = 3.dp, bottom = 1.dp)) { meta() }
}

/** The text with links and search marks, made once per text. */
@Composable
private fun linked(text: String, highlight: String?, mine: Boolean): AnnotatedString {
  val c = LinkWellTheme.colors
  return remember(text, highlight, mine, c) { richText(text, highlight, if (mine) c.onMine else c.accent, if (mine) c.mineInset else c.accentSoft) }
}

/**
 * A long press anywhere on a bubble, also on the photo or link inside it (those keep the tap for themselves, so a normal long-click
 * around them never fires). After it fires, the rest of the gesture is swallowed, so nothing is tapped on release.
 */
@Composable
private fun Modifier.longPress(enabled: Boolean, onLongPress: () -> Unit): Modifier {
  if (!enabled) return this
  val haptics = LocalHapticFeedback.current
  val act by rememberUpdatedState(onLongPress)
  return semantics { onLongClick("Reply, react and more") { act(); true } }.pointerInput(Unit) {
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
          val e = awaitPointerEvent(PointerEventPass.Final)
          if (e.changes.size > 1 || e.changes.any { it.changedToUpIgnoreConsumed() || !it.pressed || (it.position - down.position).getDistance() > viewConfiguration.touchSlop }) break
        }
      }
      if (ended != null) return@awaitEachGesture
      haptics.performHapticFeedback(HapticFeedbackType.LongPress)
      act()
      do {
        val e = awaitPointerEvent(PointerEventPass.Initial)
        e.changes.forEach { it.consume() }
      } while (e.changes.any { it.pressed })
    }
  }
}

/** Follows the finger to the right; let go past the threshold (a buzz tells) to answer, before it to change your mind. */
@Composable
private fun SwipeToReply(enabled: Boolean, onReply: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
  val offset = remember { Animatable(0f) }
  val scope = rememberCoroutineScope()
  val haptics = LocalHapticFeedback.current
  val reply by rememberUpdatedState(onReply)
  val back = Motion.settle<Float>()
  val c = LinkWellTheme.colors
  Box(
    modifier.pointerInput(enabled, back) {
      if (!enabled) return@pointerInput
      val threshold = 64.dp.toPx()
      var at = 0f
      var past = false
      fun rest() { at = 0f; past = false; scope.launch { offset.animateTo(0f, back) } }
      detectHorizontalDragGestures(
        onDragStart = { at = 0f; past = false },
        onDragEnd = { if (past) reply(); rest() },
        onDragCancel = { rest() },
      ) { change, delta ->
        at = (at + delta * 0.6f).coerceIn(0f, threshold * 1.3f)
        if (at > 0f) change.consume()
        val now = at >= threshold
        if (now && !past) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        past = now
        val to = at
        scope.launch { offset.snapTo(to) }
      }
    },
  ) {
    if (enabled) Box(
      Modifier.align(Alignment.CenterStart).padding(start = Space.xs)
        .graphicsLayer { val far = (offset.value / 64.dp.toPx()).coerceIn(0f, 1f); alpha = far; scaleX = far; scaleY = far }
        .size(32.dp).clip(Corners.round).background(c.raised),
      contentAlignment = Alignment.Center,
    ) { Icon(LwIcons.Reply, null, Modifier.size(Sizes.iconSmall), tint = c.accent) }
    Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) { content() }
  }
}
