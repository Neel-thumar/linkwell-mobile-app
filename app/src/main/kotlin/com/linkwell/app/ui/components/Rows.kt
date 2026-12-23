package com.linkwell.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.isLargeText

/**
 * The general list row: people, search results, files, phones. Something in front, a title, an optional second
 * line, something behind. Edge to edge, no card, no divider. Always give a long press another way too.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LwRow(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: AnnotatedString? = null,
  subtitleLines: Int = 2,
  titleColor: Color = LinkWellTheme.colors.ink,
  leading: @Composable (() -> Unit)? = null,
  /** Small text at the end of the title line (a time). Moves under the text at large sizes. */
  meta: String? = null,
  trailing: @Composable (() -> Unit)? = null,
  onLongClick: (() -> Unit)? = null,
  longClickLabel: String? = null,
  onClick: (() -> Unit)? = null,
) {
  val c = LinkWellTheme.colors
  val tap = when {
    onClick != null || onLongClick != null -> Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick, onLongClickLabel = longClickLabel, role = Role.Button)
    else -> Modifier
  }
  Row(
    modifier.fillMaxWidth().then(tap).heightIn(min = 60.dp).padding(horizontal = Space.gutter, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    leading?.invoke()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (meta != null && !isLargeText) Text(meta, style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
      }
      subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft, maxLines = subtitleLines, overflow = TextOverflow.Ellipsis) }
      if (meta != null && isLargeText) Text(meta, style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
    }
    trailing?.invoke()
  }
}

@Composable
fun LwRow(
  title: String,
  subtitle: String,
  modifier: Modifier = Modifier,
  subtitleLines: Int = 2,
  leading: @Composable (() -> Unit)? = null,
  meta: String? = null,
  trailing: @Composable (() -> Unit)? = null,
  onClick: (() -> Unit)? = null,
) = LwRow(title, modifier, AnnotatedString(subtitle), subtitleLines, leading = leading, meta = meta, trailing = trailing, onClick = onClick)

/** What a chat's last line says about my own message. */
enum class MessageStatus(val words: String) {
  Sending("Sending"), WaitingToSend("Not sent yet"), Sent("Sent"), Read("Read"), Failed("Not sent"),
}

@Composable
fun MessageStatus.icon(): Painter = when (this) {
  MessageStatus.Sending, MessageStatus.WaitingToSend -> LwIcons.Schedule
  MessageStatus.Sent -> LwIcons.Check
  MessageStatus.Read -> LwIcons.DoneAll
  MessageStatus.Failed -> LwIcons.Error
}

/**
 * A chat in the home list. Unread chats have a bold title, dark preview and a count; everything else is quiet.
 * [draft] wins over [preview]. [waiting]: nobody has scanned the code yet, [preview] then says so.
 * At large text sizes the time moves to its own line and the preview gets two lines.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatListRow(
  title: String,
  preview: String,
  time: String,
  modifier: Modifier = Modifier,
  draft: String? = null,
  status: MessageStatus? = null,
  unread: Int = 0,
  markedUnread: Boolean = false,
  pinned: Boolean = false,
  muted: Boolean = false,
  waiting: Boolean = false,
  avatar: @Composable () -> Unit,
  onLongClick: () -> Unit,
  onClick: () -> Unit,
) {
  val c = LinkWellTheme.colors
  val fresh = unread > 0 || markedUnread
  val large = isLargeText
  @Composable fun Time() = Text(
    time, style = MaterialTheme.typography.labelMedium, color = if (fresh) c.accent else c.inkSoft, fontWeight = if (fresh) FontWeight.Bold else null,
  )
  Row(
    modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Pin, archive and more", role = Role.Button)
      .heightIn(min = 72.dp).padding(horizontal = Space.gutter, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    avatar()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Text(
          title, style = MaterialTheme.typography.titleMedium, fontWeight = if (fresh) FontWeight.Bold else FontWeight.SemiBold,
          color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (!large && !waiting) Time()
      }
      Row(verticalAlignment = if (large) Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!draft.isNullOrBlank()) {
          Text("Draft:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.accent)
        } else if (status != null && !waiting) {
          Icon(status.icon(), status.words, Modifier.size(18.dp), tint = when (status) { MessageStatus.Failed -> c.danger; MessageStatus.Read -> c.accent; else -> c.inkSoft })
        }
        Text(
          draft?.takeIf { it.isNotBlank() } ?: preview, style = MaterialTheme.typography.bodyMedium, maxLines = if (large || waiting) 2 else 1, overflow = TextOverflow.Ellipsis,
          color = when { waiting -> c.accent; fresh -> c.ink; else -> c.inkSoft }, modifier = Modifier.weight(1f),
        )
        if (muted) Icon(LwIcons.AlertsOff, "Muted", Modifier.size(Sizes.iconTiny), tint = c.inkSoft)
        if (pinned) Icon(LwIcons.PinFill, "Pinned", Modifier.size(Sizes.iconTiny), tint = c.inkSoft)
        if (fresh) CountBadge(unread)
      }
      if (large && !waiting) Time()
    }
  }
}

/** A group of settings: a heading and its rows on plain paper. No cards. */
@Composable
fun SettingSection(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(modifier.fillMaxWidth().padding(top = if (title == null) Space.s else Space.l)) {
    title?.let { SectionTitle(it) }
    content()
  }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
  text, style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.accent,
  modifier = modifier.padding(horizontal = Space.gutter, vertical = Space.s).semantics { heading() },
)

/**
 * One setting or destination. [value]: the present choice ("Dark"), shown under the title. [detail]: a sentence of
 * explanation; use one of the two. Rows that open a page show an arrow ([opens]).
 */
@Composable
fun SettingItem(
  title: String,
  icon: Painter,
  modifier: Modifier = Modifier,
  detail: String? = null,
  value: String? = null,
  opens: Boolean = false,
  danger: Boolean = false,
  busy: Boolean = false,
  trailing: @Composable (() -> Unit)? = null,
  onClick: (() -> Unit)? = null,
) {
  val c = LinkWellTheme.colors
  SettingFrame(
    title, icon, detail ?: value, if (danger) c.danger else c.ink, if (danger) c.danger else c.inkSoft,
    modifier.then(if (onClick != null) Modifier.combinedClickable(enabled = !busy, role = Role.Button, onClick = onClick) else Modifier),
  ) {
    when {
      busy -> Spinner(Sizes.iconSmall)
      trailing != null -> trailing()
      opens -> Icon(LwIcons.ChevronRight, null, Modifier.offset(x = 6.dp).size(Sizes.icon), tint = c.inkSoft)
    }
  }
}

/** A setting that is on or off. The whole row is the switch. */
@Composable
fun SettingSwitch(title: String, icon: Painter, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null, enabled: Boolean = true) {
  val c = LinkWellTheme.colors
  SettingFrame(title, icon, detail, c.ink, c.inkSoft, modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)) {
    Switch(
      checked, null, enabled = enabled, modifier = Modifier.clearAndSetSemantics {},
      colors = SwitchDefaults.colors(uncheckedTrackColor = c.sunken, uncheckedBorderColor = c.lineStrong, uncheckedThumbColor = c.lineStrong),
    )
  }
}

@Composable
private fun SettingFrame(title: String, icon: Painter, second: String?, ink: Color, iconInk: Color, modifier: Modifier, end: @Composable () -> Unit) {
  Row(
    modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = Space.gutter, vertical = Space.m),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l),
  ) {
    Icon(icon, null, Modifier.size(Sizes.icon), tint = iconInk)
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, color = ink)
      second?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LinkWellTheme.colors.inkSoft) }
    }
    end()
  }
}

/** One of several choices, for choice dialogs and pages. */
@Composable
fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
  Row(
    modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = Space.target).padding(horizontal = Space.gutter, vertical = Space.s),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
  ) {
    Box(Modifier.size(Sizes.icon), contentAlignment = Alignment.Center) { RadioButton(selected, null) }
    Column(Modifier.weight(1f)) {
      Text(text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink)
      detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LinkWellTheme.colors.inkSoft) }
    }
  }
}
