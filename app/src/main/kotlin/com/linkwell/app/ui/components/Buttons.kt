package com.linkwell.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.Elevation
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import kotlin.math.ceil
import kotlin.math.floor

enum class ButtonKind {
  /** Marigold: the one next step of a screen. At most one per screen, never for deleting. */
  Primary,
  /** Quiet filled: the other choices. */
  Secondary,
  /** No fill: a small way out or an extra ("Cancel", "Try now"). */
  Text,
  /** Deletes or ends something: soft red, for confirmations and the sign-out page. */
  Danger,
}

/**
 * Every button with a label. While [busy] it shows a spinner, keeps its label (or [busyText]) and cannot be
 * tapped, so a tap is never ignored without a reason. The label wraps at large text sizes.
 */
@Composable
fun LwButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  kind: ButtonKind = ButtonKind.Primary,
  icon: Painter? = null,
  enabled: Boolean = true,
  busy: Boolean = false,
  busyText: String? = null,
  /** Only for a picture with its own colours. */
  iconTint: Color? = null,
) {
  val c = LinkWellTheme.colors
  val on = enabled || busy
  val fill = when {
    kind == ButtonKind.Text -> Color.Transparent
    !on -> Color.Transparent // with an outline, so it never looks like the secondary button
    kind == ButtonKind.Primary -> c.mine
    kind == ButtonKind.Danger -> c.dangerSoft
    else -> c.control
  }
  val ink = when {
    !on -> c.inkSoft
    kind == ButtonKind.Primary -> c.onMine
    kind == ButtonKind.Danger -> c.onDangerSoft
    kind == ButtonKind.Text -> c.accent
    else -> c.ink
  }
  Surface(
    onClick = onClick, enabled = enabled && !busy, shape = Corners.control, color = fill, contentColor = ink,
    border = if (!on && kind != ButtonKind.Text) BorderStroke(1.dp, c.line) else null,
    modifier = modifier.semantics { if (busy) stateDescription = "Working" },
  ) {
    Row(
      Modifier.heightIn(min = if (kind == ButtonKind.Text) Space.target else Sizes.button)
        .padding(horizontal = if (kind == ButtonKind.Text) Space.m else Space.l, vertical = Space.s),
      horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
      if (busy) Spinner(Sizes.iconSmall, ink) else icon?.let { Icon(it, null, Modifier.size(Sizes.iconSmall), tint = iconTint ?: ink) }
      SnugText(if (busy && busyText != null) busyText else text, MaterialTheme.typography.labelLarge, Modifier.weight(1f, fill = false))
    }
  }
}

/** Centred text, only as wide as its longest line: a wrapped text claims all the width it may have, and an icon beside it ends up at the edge. */
@Composable
private fun SnugText(text: String, style: TextStyle, modifier: Modifier) {
  // Written while the text is measured and read right after, in the same pass.
  val lines = remember { arrayOfNulls<TextLayoutResult>(1) }
  Layout({ Text(text, style = style, textAlign = TextAlign.Center, onTextLayout = { lines[0] = it }) }, modifier) { parts, limits ->
    val body = parts[0].measure(limits.copy(minWidth = 0, minHeight = 0))
    val wrapped = lines[0]?.takeIf { it.lineCount > 1 }
    val left = wrapped?.let { l -> floor((0 until l.lineCount).minOf(l::getLineLeft)).toInt() } ?: 0
    val right = wrapped?.let { l -> ceil((0 until l.lineCount).maxOf(l::getLineRight)).toInt() } ?: body.width
    layout((right - left).coerceIn(limits.minWidth, limits.maxWidth), body.height) { body.place(-left, 0) }
  }
}

/** A small way to something few people need ("Type a chat key"): quieter than a text button, still easy to hit. */
@Composable
fun LwLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
  modifier.clip(Corners.control).clickable(role = Role.Button, onClick = onClick).heightIn(min = Space.target).padding(horizontal = Space.s), contentAlignment = Alignment.Center,
) { Text(text, style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline), color = LinkWellTheme.colors.inkSoft, textAlign = TextAlign.Center) }

/** Buttons under each other, full width, most important first. Use this instead of placing two side by side. */
@Composable
fun ButtonStack(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s), content = content)

/** The app's spinner; the size of the icon it stands in for. */
@Composable
fun Spinner(size: Dp = Sizes.icon, color: Color = LinkWellTheme.colors.accent, modifier: Modifier = Modifier) =
  CircularProgressIndicator(modifier.size(size), color = color, strokeWidth = 2.5.dp, trackColor = Color.Transparent)

/** An icon alone (top bars, inside fields). [label] is what a screen reader says: a verb, "Search", "Remove photo". */
@Composable
fun LwIconButton(
  icon: Painter,
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  tint: Color = LinkWellTheme.colors.ink,
) {
  IconButton(onClick = onClick, modifier = modifier.size(Space.target), enabled = enabled) {
    Icon(icon, label, Modifier.size(Sizes.icon), tint = if (enabled) tint else tint.copy(alpha = 0.38f))
  }
}

/** The floating "New chat" button. [wide] false: only its icon, while the person scrolls down; place it in [LwScreen]'s `floating` slot. */
@Composable
fun FloatingAction(text: String, icon: Painter, onClick: () -> Unit, modifier: Modifier = Modifier, wide: Boolean = true) {
  val c = LinkWellTheme.colors
  val still = Motion.reduced
  Surface(onClick = onClick, shape = Corners.card, color = c.mine, contentColor = c.onMine, shadowElevation = Elevation.floating, modifier = modifier) {
    Row(
      Modifier.heightIn(min = 56.dp).padding(horizontal = Space.l, vertical = Space.s),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(icon, if (wide) null else text, Modifier.size(Sizes.icon))
      AnimatedVisibility(wide, enter = if (still) EnterTransition.None else expandHorizontally() + fadeIn(), exit = if (still) ExitTransition.None else shrinkHorizontally() + fadeOut()) {
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = Space.s))
      }
    }
  }
}

/** On/off chip for list filters ("Unread", "Groups"). Off is an outline; on is filled and has a tick, so colour is not the only sign. */
@Composable
fun FilterToggle(text: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  Box(modifier.heightIn(min = Space.target).widthIn(min = Space.target), contentAlignment = Alignment.Center) {
    Row(
      Modifier.clip(Corners.control).then(if (on) Modifier.background(c.accentSoft) else Modifier.border(1.dp, c.lineStrong, Corners.control)).toggleable(on, role = Role.Checkbox, onValueChange = onChange)
        .heightIn(min = 38.dp).padding(horizontal = Space.m, vertical = Space.xs),
      horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically,
    ) {
      if (on) Icon(LwIcons.Check, null, Modifier.size(Sizes.iconTiny), tint = c.onAccentSoft)
      Text(text, style = MaterialTheme.typography.titleSmall, color = if (on) c.onAccentSoft else c.ink)
    }
  }
}
