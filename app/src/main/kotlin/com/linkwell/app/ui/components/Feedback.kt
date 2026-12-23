package com.linkwell.app.ui.components

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Nothing here yet: art, a title, one or two sentences and what to do next ([actions] in a [ButtonStack]). */
@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, art: @Composable () -> Unit = { TwoBubbles() }, actions: @Composable () -> Unit = {}) {
  Column(modifier.widthIn(max = 420.dp).fillMaxWidth().padding(Space.xxl), horizontalAlignment = Alignment.CenterHorizontally) {
    art()
    Text(title, style = MaterialTheme.typography.headlineSmall, color = LinkWellTheme.colors.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.xl).semantics { heading() })
    Text(body, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.s, bottom = Space.xl))
    actions()
  }
}

/** The app's one illustration: your words (marigold) and theirs. Decorative. */
@Composable
fun TwoBubbles(modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  Box(modifier.size(width = 172.dp, height = 116.dp).clearAndSetSemantics {}) {
    Column(Modifier.size(width = 116.dp, height = 62.dp).clip(Corners.bubble(mine = false, first = true, last = false)).background(if (c.isDark) c.theirs else c.chatBackground).padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
      Box(Modifier.size(72.dp, 8.dp).background(c.lineStrong.copy(alpha = 0.5f), Corners.round)); Box(Modifier.size(44.dp, 8.dp).background(c.lineStrong.copy(alpha = 0.5f), Corners.round))
    }
    Column(Modifier.align(Alignment.BottomEnd).size(width = 106.dp, height = 62.dp).clip(Corners.bubble(mine = true, first = true, last = false)).background(c.mine).padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
      Box(Modifier.size(62.dp, 8.dp).background(c.onMine.copy(alpha = 0.55f), Corners.round)); Box(Modifier.size(36.dp, 8.dp).background(c.onMine.copy(alpha = 0.55f), Corners.round))
    }
  }
}

enum class NoticeKind { Info, Danger }

/**
 * A message that stays on the page: "Open LinkWell to get messages", "Not private", "Update ready". One action at most,
 * closable with [onClose]. For something that just happened use the snackbar.
 */
@Composable
fun Notice(
  text: String, modifier: Modifier = Modifier, title: String? = null, icon: Painter = LwIcons.Info, kind: NoticeKind = NoticeKind.Info,
  action: String? = null, onAction: () -> Unit = {}, busy: Boolean = false, onClose: (() -> Unit)? = null,
) {
  val c = LinkWellTheme.colors
  val ink = if (kind == NoticeKind.Danger) c.onDangerSoft else c.ink
  Row(
    modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s).clip(Corners.card).background(if (kind == NoticeKind.Danger) c.dangerSoft else c.sunken).padding(start = Space.l),
  ) {
    Icon(icon, null, Modifier.padding(top = 14.dp).size(Sizes.iconSmall), tint = ink)
    Column(Modifier.weight(1f).padding(start = Space.m, top = Space.m, bottom = if (action == null) Space.m else 0.dp, end = if (onClose == null) Space.l else 0.dp)) {
      title?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = ink) }
      Text(text, style = MaterialTheme.typography.bodyMedium, color = if (kind == NoticeKind.Danger || title == null) ink else c.inkSoft)
      action?.let {
        // Its text lines up with the text above.
        Row(
          Modifier.clip(Corners.control).clickable(enabled = !busy, role = Role.Button, onClick = onAction).heightIn(min = Space.target),
          verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
          if (busy) Spinner(Sizes.iconSmall, ink)
          Text(it, style = MaterialTheme.typography.labelLarge, color = if (kind == NoticeKind.Danger) ink else c.accent)
        }
      }
    }
    onClose?.let { LwIconButton(LwIcons.Close, "Close", it, tint = ink) }
  }
}

/** What the home screen says about the connection. The timing is in the behaviour spec, 4.10. */
enum class ConnectionState(val text: String?) {
  Fine(null),
  Connecting("Connecting…"),
  WakingUp("LinkWell is waking up. This can take a minute."),
  CannotConnect("Can't connect. Trying again…"),
  NoInternet("No internet. You can still read and write. Keep LinkWell open to send."),
  /** Back after a longer time: said at once, so an old list is not taken for the newest state. */
  Checking("Checking for new messages…"),
  /** For a moment after [Checking]. */
  UpToDate("Up to date"),
}

/** One quiet line under the search field. Pushes the list down gently, never covers it. */
@Composable
fun ConnectionLine(state: ConnectionState, onTryNow: () -> Unit, modifier: Modifier = Modifier) {
  // Keeps the last words while the line closes.
  var last by remember { mutableStateOf(state) }
  if (state != ConnectionState.Fine) last = state
  AnimatedVisibility(state != ConnectionState.Fine, modifier, enter = Motion.expand(), exit = Motion.collapse()) {
    val c = LinkWellTheme.colors
    Row(
      Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = Space.gutter, end = if (last == ConnectionState.CannotConnect) Space.s else Space.gutter).semantics { liveRegion = LiveRegionMode.Polite },
      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (last) {
        ConnectionState.NoInternet -> Icon(LwIcons.WifiOff, null, Modifier.size(Sizes.iconSmall), tint = c.inkSoft)
        ConnectionState.CannotConnect -> Icon(LwIcons.CloudOff, null, Modifier.size(Sizes.iconSmall), tint = c.inkSoft)
        ConnectionState.UpToDate -> Icon(LwIcons.CheckCircle, null, Modifier.size(Sizes.iconSmall), tint = c.accent)
        else -> Spinner(18.dp, c.inkSoft)
      }
      Text(last.text.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = c.inkSoft, modifier = Modifier.weight(1f).padding(vertical = Space.s))
      if (last == ConnectionState.CannotConnect) LwButton("Try now", onTryNow, kind = ButtonKind.Text)
    }
  }
}

/** For work that may wait on a sleeping server: after five seconds of [busy] says why. Put it above or below the busy button. */
@Composable
fun SlowNote(busy: Boolean, modifier: Modifier = Modifier) {
  var slow by remember { mutableStateOf(false) }
  LaunchedEffect(busy) { slow = false; if (busy) { delay(5_000); slow = true } }
  AnimatedVisibility(slow, modifier, enter = Motion.expand(), exit = Motion.collapse()) {
    Text(
      "LinkWell is waking up. This can take a minute. Keep this open.", style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft,
      textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = Space.s).semantics { liveRegion = LiveRegionMode.Polite },
    )
  }
}

/** Fills a page while it loads something that has no skeleton: "Opening your chats". */
@Composable
fun WorkingPane(text: String, modifier: Modifier = Modifier) {
  Column(modifier.fillMaxWidth().padding(Space.xxl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.l)) {
    Spinner(36.dp)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink, textAlign = TextAlign.Center)
    SlowNote(busy = true)
  }
}

data class Step(val text: String, val detail: String? = null, val action: (@Composable () -> Unit)? = null)

/** Instructions in order, on the screen where they are needed. [done]: how many are finished (ticked). */
@Composable
fun NumberedSteps(steps: List<Step>, modifier: Modifier = Modifier, done: Int = 0) {
  val c = LinkWellTheme.colors
  Column(modifier.fillMaxWidth().padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.l)) {
    steps.forEachIndexed { i, s ->
      Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Box(
          Modifier.size(32.dp).background(if (i < done) c.accent else c.accentSoft, Corners.round).clearAndSetSemantics { contentDescription = if (i < done) "Step ${i + 1}, done" else "Step ${i + 1}" },
          contentAlignment = Alignment.Center,
        ) {
          if (i < done) Icon(LwIcons.Check, null, Modifier.size(18.dp), tint = c.onAccent)
          else Text("${i + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.onAccentSoft)
        }
        Column(Modifier.weight(1f).padding(top = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
          Text(s.text, style = MaterialTheme.typography.bodyLarge, color = c.ink)
          s.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft) }
          s.action?.invoke()
        }
      }
    }
  }
}

/** Placeholder rows while the first list loads. They breathe slowly; with reduced motion they stand still. */
@Composable
fun SkeletonRows(count: Int = 6, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  val strength = if (Motion.reduced) 0.8f else {
    val t = rememberInfiniteTransition(label = "skeleton")
    t.animateFloat(0.5f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "breath").value
  }
  val block = if (c.isDark) c.sunken else c.line
  Column(modifier.alpha(strength).clearAndSetSemantics { contentDescription = "Loading" }) {
    repeat(count) { i ->
      Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = Space.gutter), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(Sizes.avatarRow).background(block, Corners.round))
        Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Box(Modifier.width(listOf(132, 96, 150, 80, 116)[i % 5].dp).height(14.dp).background(block, Corners.round))
          Box(Modifier.width(listOf(210, 180, 150, 220, 170)[i % 5].dp).height(12.dp).background(block, Corners.round))
        }
      }
    }
  }
}

/** Snackbars in the app's look. [LwScreen] places it; use directly only in custom frames (chat). */
@Composable
fun LwSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  SnackbarHost(state, modifier) { data ->
    Snackbar(
      data, shape = Corners.control, containerColor = c.inverse, contentColor = c.onInverse, actionColor = c.inverseAccent, actionContentColor = c.inverseAccent,
      dismissActionContentColor = c.onInverse, modifier = Modifier.padding(horizontal = Space.xs),
    )
  }
}

/**
 * Shows [message] with Undo. True when the person tapped it. Do the real deletion only after this returns false.
 * [forMs]: exactly this long, counted from now even if another message is in the way, so that the bar never
 * offers an Undo that is over. Null: the usual time.
 */
suspend fun SnackbarHostState.offerUndo(message: String, forMs: Long? = null): Boolean {
  currentSnackbarData?.dismiss()
  if (forMs != null) return withTimeoutOrNull(forMs) { showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Indefinite) } == SnackbarResult.ActionPerformed
  return showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
}

/** The white card a code is drawn on (white in dark mode too: cameras need it). Keeps its square while [content] is a spinner. */
@Composable
fun CodeFrame(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Box(
    modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).border(1.dp, LinkWellTheme.colors.line, Corners.card).clip(Corners.card).background(Color.White).padding(Space.s),
    contentAlignment = Alignment.Center,
  ) { content() }
}
