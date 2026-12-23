package com.linkwell.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.Elevation
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.isLargeText
import kotlin.math.ceil

// Parts of a conversation, shared by chats, AI chats and computer cards. They hold no chat logic.

// ---- Bubbles ----

/** Space above a bubble: runs of one sender sit together. */
fun bubbleGap(first: Boolean) = if (first) 10.dp else 2.dp

/**
 * One bubble: marigold and to the right when [mine], plain and to the left otherwise. [first]/[last] = place in a run
 * of one sender. Place it in a full-width Row aligned to its side. Padding inside is for text; media can go edge to
 * edge with [flush]. The labels tell a screen reader what a tap and a long press do.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(
  mine: Boolean, modifier: Modifier = Modifier, first: Boolean = true, last: Boolean = true, flush: Boolean = false,
  onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, clickLabel: String? = null, longClickLabel: String? = null, content: @Composable ColumnScope.() -> Unit,
) {
  val c = LinkWellTheme.colors
  val shape = Corners.bubble(mine, first, last)
  val haptics = LocalHapticFeedback.current
  val taps = if (onClick != null || onLongClick != null) Modifier.combinedClickable(
    onClick = onClick ?: {}, onClickLabel = clickLabel, onLongClickLabel = longClickLabel,
    onLongClick = onLongClick?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
  ) else Modifier
  Column(
    modifier.widthIn(max = Sizes.bubbleMax).clip(shape).background(if (mine) c.mine else c.theirs).then(taps)
      .then(if (flush) Modifier.padding(4.dp) else Modifier.padding(start = 13.dp, end = 13.dp, top = Space.s, bottom = 7.dp)),
    content = content,
  )
}

/** Sender's name on the first bubble of a run in a group, in that person's colour. [key]: device id. */
@Composable
fun SenderName(name: String, key: String) =
  Text(name, style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.person(key).name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 1.dp))

/**
 * Message text with the time tucked into the end of the last line when it fits, else under it. [above]: sender name, quote or
 * picture in the same bubble; it gets the text's width at least, and the time sits at the end of whichever is wider.
 */
@Composable
fun BubbleText(text: AnnotatedString, mine: Boolean, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge, quiet: Boolean = false, above: (@Composable () -> Unit)? = null, meta: @Composable () -> Unit) {
  val c = LinkWellTheme.colors
  val ink = if (mine) (if (quiet) c.onMineSoft else c.onMine) else (if (quiet) c.onTheirsSoft else c.onTheirs)
  // Written while the text is measured and read right after, in the same pass.
  val lines = remember { arrayOfNulls<TextLayoutResult>(1) }
  Layout({ Text(text, style = style, color = ink, onTextLayout = { lines[0] = it }); Box { meta() }; above?.let { Column { it() } } }, modifier) { parts, limits ->
    val loose = limits.copy(minWidth = 0, minHeight = 0)
    val body = parts[0].measure(loose)
    val info = parts[1].measure(loose)
    val gap = 10.dp.roundToPx()
    val end = lines[0]?.let { l -> if (l.lineCount == 0) 0 else ceil(l.getLineRight(l.lineCount - 1)).toInt() } ?: body.width
    val beside = end + gap + info.width <= limits.maxWidth
    val w = maxOf(body.width, if (beside) end + gap + info.width else info.width, limits.minWidth)
    val h = if (beside) body.height else body.height + info.height
    val top = parts.getOrNull(2)?.measure(loose.copy(minWidth = minOf(w, limits.maxWidth)))
    val wide = maxOf(w, top?.width ?: 0)
    val y = top?.height ?: 0
    layout(wide, y + h) { top?.placeRelative(0, 0); body.placeRelative(0, y); info.placeRelative(wide - info.width, y + h - info.height) }
  }
}

/** Time, "edited", star and ticks at a bubble's end. [status] only on my own messages. */
@Composable
fun BubbleMeta(time: String, mine: Boolean, modifier: Modifier = Modifier, status: MessageStatus? = null, edited: Boolean = false, starred: Boolean = false) {
  val c = LinkWellTheme.colors
  val ink = if (mine) c.onMineSoft else c.onTheirsSoft
  Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
    if (starred) Icon(LwIcons.StarFill, "Starred", Modifier.size(13.dp), tint = ink)
    Text(if (edited) "Edited $time" else time, style = MaterialTheme.typography.labelSmall, color = ink)
    // Read is a darker double tick: a different shape, not only a different colour.
    status?.let { Icon(it.icon(), it.words, Modifier.size(Sizes.iconTiny), tint = if (it == MessageStatus.Read) c.onMine else ink) }
  }
}

/** Under a bubble: "Not sent. Tap to try again", "Not sent yet. …". Sits on the chat background. */
@Composable
fun BubbleNote(text: String, danger: Boolean = false, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) = Text(
  text, style = MaterialTheme.typography.labelMedium, color = if (danger) LinkWellTheme.colors.danger else LinkWellTheme.colors.inkSoft,
  // Words that say "Tap" take the tap, with some room around them.
  modifier = modifier.then(if (onClick != null) Modifier.clip(Corners.inset).clickable(onClick = onClick).padding(vertical = 7.dp) else Modifier).padding(horizontal = Space.xs, vertical = 3.dp).background(LinkWellTheme.colors.chatBackground, Corners.inset).padding(horizontal = 6.dp, vertical = 1.dp),
)

/** The message being answered, inside a bubble. [key]: its sender's device id, null when the original is gone. */
@Composable
fun BubbleQuote(name: String?, text: String, key: String?, mine: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
  val c = LinkWellTheme.colors
  val bar = if (mine) c.onMine else key?.let { c.person(it).name } ?: c.lineStrong
  Row(
    modifier.padding(bottom = 6.dp).clip(Corners.inset).background(if (mine) c.mineInset else c.theirsInset)
      .then(if (onClick != null) Modifier.clickable(onClickLabel = "Go to message", onClick = onClick) else Modifier).height(IntrinsicSize.Min),
  ) {
    Box(Modifier.width(4.dp).fillMaxHeight().background(bar))
    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
      name?.let { Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = bar, maxLines = 1, overflow = TextOverflow.Ellipsis) }
      Text(text, style = MaterialTheme.typography.bodySmall, color = if (mine) c.onMineSoft else c.onTheirsSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
  }
}

data class ReactionCount(val emoji: String, val count: Int, val mine: Boolean)

/** Reactions hanging on a bubble's lower edge. Mine has an outline. Tapping opens or toggles, the screen decides. */
@Composable
fun ReactionStrip(reactions: List<ReactionCount>, modifier: Modifier = Modifier, onClick: (ReactionCount) -> Unit) {
  val c = LinkWellTheme.colors
  Row(modifier.padding(horizontal = 6.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
    reactions.forEach { r ->
      Row(
        Modifier.clip(Corners.round).background(if (r.mine) c.accentSoft else c.theirs).clickable { onClick(r) }.padding(horizontal = 9.dp, vertical = 4.dp)
          .semantics(mergeDescendants = true) { contentDescription = "${r.emoji} ${r.count}" + if (r.mine) ", including you" else "" },
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(r.emoji, style = MaterialTheme.typography.bodySmall)
        if (r.count > 1 || r.mine) Text("${r.count}", style = MaterialTheme.typography.labelMedium, fontWeight = if (r.mine) FontWeight.Bold else null, color = if (r.mine) c.onAccentSoft else c.onTheirs)
      }
    }
  }
}

/** The row of quick reactions on top of a message's actions. */
@Composable
fun ReactionPicker(emojis: List<String>, selected: String?, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  Row(modifier.fillMaxWidth().padding(horizontal = Space.m), horizontalArrangement = Arrangement.SpaceBetween) {
    emojis.forEach { e ->
      Box(
        Modifier.size(Space.target).clip(Corners.round).background(if (e == selected) c.accentSoft else c.sunken)
          .clickable(role = Role.Button, onClickLabel = if (e == selected) "Remove reaction" else "React") { onPick(e) }.padding(2.dp),
        contentAlignment = Alignment.Center,
      ) { Text(e, style = MaterialTheme.typography.headlineSmall) }
    }
  }
}

// ---- Lines between bubbles ----

/** "Today", "Monday". On its own small plate, so it is readable on any wallpaper. */
@Composable
fun DayDivider(label: String) = Box(Modifier.fillMaxWidth().padding(vertical = Space.m), contentAlignment = Alignment.Center) {
  Text(
    label, style = MaterialTheme.typography.labelMedium, color = LinkWellTheme.colors.inkSoft,
    modifier = Modifier.background(LinkWellTheme.colors.chatBackground, Corners.inset).padding(horizontal = 10.dp, vertical = 4.dp).semantics { heading() },
  )
}

/** Where reading stopped last time. The chat opens here. */
@Composable
fun UnreadDivider(count: Int) = Box(Modifier.fillMaxWidth().padding(vertical = Space.m), contentAlignment = Alignment.Center) {
  Text(
    if (count == 1) "1 new message" else "$count new messages", style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.onAccentSoft,
    modifier = Modifier.background(LinkWellTheme.colors.accentSoft, Corners.inset).padding(horizontal = Space.m, vertical = 5.dp).semantics { heading() },
  )
}

/** Something that happened: a call line, a new group name, someone joined, "Private: only people in this chat can read it." */
@Composable
fun ChatNote(text: String, modifier: Modifier = Modifier, icon: Painter? = null, onClick: (() -> Unit)? = null, clickLabel: String? = null) = Box(modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = Space.xl), contentAlignment = Alignment.Center) {
  val c = LinkWellTheme.colors
  Row(
    Modifier.clip(Corners.inset).background(c.chatBackground).then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, onClick = onClick).heightIn(min = Space.target) else Modifier)
      .padding(horizontal = Space.m, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
  ) {
    icon?.let { Icon(it, null, Modifier.size(Sizes.iconTiny), tint = c.inkSoft) }
    Text(text, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
  }
}

/** Round button above the composer when scrolled up; [unread] new messages are below. */
@Composable
fun JumpToLatest(visible: Boolean, unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  AnimatedVisibility(visible, modifier, enter = fadeIn(Motion.spec(Motion.QUICK)), exit = fadeOut(Motion.spec(Motion.QUICK))) {
    Box {
      Surface(onClick = onClick, shape = Corners.round, color = c.raised, contentColor = c.ink, shadowElevation = Elevation.floating, modifier = Modifier.padding(top = 6.dp).size(Space.target)) {
        Box(contentAlignment = Alignment.Center) { Icon(LwIcons.ArrowDown, "Go to the newest message") }
      }
      if (unread > 0) CountBadge(unread, Modifier.align(Alignment.TopCenter))
    }
  }
}

// ---- Composer: separate pieces floating over the wallpaper (owner's preference). ----

/** Holds the composer's pieces at the bottom; [above] is for the reply strip and command bar. */
@Composable
fun ComposerArea(modifier: Modifier = Modifier, above: @Composable ColumnScope.() -> Unit = {}, content: @Composable RowScope.() -> Unit) {
  Column(modifier.fillMaxWidth().navigationBarsPadding().padding(start = Space.s, end = Space.s, top = Space.xs, bottom = Space.s)) {
    above()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
  }
}

/** Round composer button. [primary] (send, record) is marigold. The icon cross-fades when it changes (mic to send). */
@Composable
fun ComposerButton(icon: Painter, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true) {
  val c = LinkWellTheme.colors
  Surface(
    onClick = onClick, enabled = enabled, shape = Corners.round, color = if (primary) c.mine else c.raised, contentColor = if (primary) c.onMine else c.inkSoft,
    shadowElevation = Elevation.floating, modifier = modifier.size(Space.target),
  ) {
    val fade = Motion.spec<Float>(Motion.QUICK)
    AnimatedContent(label to icon, contentKey = { it.first }, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, contentAlignment = Alignment.Center, label = "composer button") { (name, picture) ->
      Box(contentAlignment = Alignment.Center) { Icon(picture, name, Modifier.size(Sizes.icon)) }
    }
  }
}

/**
 * Where a message is typed: grows to six lines, then scrolls. [end]: an icon inside its right edge (camera while empty).
 * Text set from outside (a draft, an edit) puts the cursor at the end.
 */
@Composable
fun RowScope.ComposerField(
  value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Message", maxLength: Int = 4000,
  enterSends: Boolean = false, onSend: () -> Unit = {}, focus: FocusRequester? = null, end: @Composable (() -> Unit)? = null,
) {
  val c = LinkWellTheme.colors
  var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
  if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
  BasicTextField(
    field, { next -> if (next.text.length <= maxLength) { field = next; onValueChange(next.text) } else onValueChange(next.text.take(maxLength)) },
    modifier.weight(1f).then(if (focus != null) Modifier.focusRequester(focus) else Modifier).testTag("composer"),
    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), cursorBrush = SolidColor(c.accent), maxLines = 6,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (enterSends) ImeAction.Send else ImeAction.Default),
    keyboardActions = KeyboardActions(onSend = { if (value.isNotBlank()) onSend() }),
    decorationBox = { inner ->
      Row(Modifier.shadow(Elevation.floating, Corners.card).clip(Corners.card).background(c.raised).heightIn(min = Space.target).padding(start = Space.l), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f).padding(vertical = Space.m), contentAlignment = Alignment.CenterStart) {
          if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
          inner()
        }
        if (end != null) end() else Box(Modifier.width(Space.l))
      }
    },
  )
}

/** What is being answered or edited, above the composer. [key]: the sender's device id for the colour; null = accent. */
@Composable
fun ComposerContext(title: String, text: String, icon: Painter, key: String?, onCancel: () -> Unit, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  val bar = key?.let { c.person(it).name } ?: c.accent
  Row(
    modifier.fillMaxWidth().padding(bottom = 6.dp).shadow(Elevation.floating, Corners.control).clip(Corners.control).background(c.raised).height(IntrinsicSize.Min),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.width(4.dp).fillMaxHeight().background(bar))
    Icon(icon, null, Modifier.padding(start = Space.m).size(Sizes.iconSmall), tint = bar)
    Column(Modifier.weight(1f).padding(horizontal = Space.m, vertical = Space.s)) {
      Text(title, style = MaterialTheme.typography.titleSmall, color = bar, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(text, style = MaterialTheme.typography.bodySmall, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    LwIconButton(LwIcons.Close, "Cancel", onCancel, tint = c.inkSoft)
  }
}

/** Takes the composer's place when I cannot write: locked ("Unlock"), read-only, left. [action] null = only the sentence. */
@Composable
fun ComposerPanel(text: String, modifier: Modifier = Modifier, icon: Painter = LwIcons.Info, action: String? = null, busy: Boolean = false, onAction: () -> Unit = {}) {
  val c = LinkWellTheme.colors
  Column(
    modifier.fillMaxWidth().background(c.paper).navigationBarsPadding().padding(horizontal = Space.gutter, vertical = Space.l),
    verticalArrangement = Arrangement.spacedBy(Space.m),
  ) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically) {
      Icon(icon, null, Modifier.size(Sizes.icon), tint = c.inkSoft)
      Text(text, style = MaterialTheme.typography.bodyLarge, color = c.ink)
    }
    action?.let { LwButton(it, onAction, Modifier.fillMaxWidth(), busy = busy) }
  }
}

/** The composer while a voice message is recorded, or waits after the recording had to stop ([running] false): bin, listen ([onHear]), time, send. [holding]: the finger is still on the mic. [time]: "0:07". */
@Composable
fun RecordingBar(time: String, running: Boolean, holding: Boolean = false, onDelete: () -> Unit, onSend: () -> Unit, modifier: Modifier = Modifier, onHear: (() -> Unit)? = null, playing: Boolean = false) {
  val c = LinkWellTheme.colors
  val words = if (holding) "Let go to stop" else if (running) "Recording" else "Not sent yet"
  @Composable fun Time() = Text(time, style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.clearAndSetSemantics {})
  ComposerArea(modifier) {
    ComposerButton(LwIcons.Delete, "Delete recording", onDelete)
    Row(
      Modifier.weight(1f).heightIn(min = Space.target).shadow(Elevation.floating, Corners.card).clip(Corners.card).background(c.raised).padding(start = if (!running && onHear != null) 0.dp else Space.l, end = Space.l),
      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (!running && onHear != null) 0.dp else 10.dp),
    ) {
      if (!running && onHear != null) IconButton(onHear, Modifier.size(Space.target)) { Icon(if (playing) LwIcons.Pause else LwIcons.Play, if (playing) "Pause" else "Listen to the recording", Modifier.size(Sizes.icon), tint = c.accent) }
      if (running) Box(Modifier.size(10.dp).background(c.danger, Corners.round))
      // Under each other at large text, so neither is cut.
      Column(Modifier.weight(1f)) {
        Text(words, style = MaterialTheme.typography.bodyLarge, color = c.ink)
        if (isLargeText) Time()
      }
      if (!isLargeText) Time()
    }
    ComposerButton(LwIcons.Send, "Send voice message", onSend, primary = true)
  }
}
