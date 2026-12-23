package com.linkwell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.isLargeText

/**
 * The frame of every ordinary screen: background, system bar and keyboard insets, top bar, snackbar, pinned
 * bottom actions. Give [title] and [back] for a pushed screen, or your own [top] (home, chat).
 *
 * - [scroll] true: [content] scrolls as one column. False: put a LazyColumn with `Modifier.weight(1f)` in it and
 *   use [listPadding] as its contentPadding.
 * - Content is edge to edge; rows and texts bring their own [Space.gutter].
 * - [bottom]: the screen's main button(s), always visible above the keyboard, in reach of the thumb.
 */
@Composable
fun LwScreen(
  modifier: Modifier = Modifier,
  title: String? = null,
  back: (() -> Unit)? = null,
  subtitle: String? = null,
  /** A cross instead of an arrow, for screens that are left rather than gone back from (code, preview). */
  closes: Boolean = false,
  actions: @Composable RowScope.() -> Unit = {},
  top: (@Composable () -> Unit)? = null,
  snackbar: SnackbarHostState? = null,
  floating: (@Composable () -> Unit)? = null,
  bottom: (@Composable ColumnScope.() -> Unit)? = null,
  scroll: Boolean = true,
  content: @Composable ColumnScope.() -> Unit,
) {
  val c = LinkWellTheme.colors
  CompositionLocalProvider(LocalContentColor provides c.ink) {
    Box(
      modifier.fillMaxSize().background(c.paper).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).imePadding(),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(Modifier.fillMaxSize().widthIn(max = Space.maxWidth)) {
        if (top != null) top() else if (title != null || back != null) LwTopBar(title.orEmpty(), back, subtitle = subtitle, closes = closes, actions = actions)
        else Box(Modifier.statusBarsPadding())
        if (scroll) {
          Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            content()
            Box(Modifier.then(if (bottom == null) Modifier.navigationBarsPadding() else Modifier).padding(bottom = Space.xl))
          }
        } else {
          Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        }
        bottom?.let { b ->
          Column(
            Modifier.fillMaxWidth().background(c.paper).padding(horizontal = Space.gutter).padding(top = Space.m, bottom = Space.l).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s), content = b,
          )
        }
      }
      floating?.let { f -> Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(Space.gutter)) { f() } }
      snackbar?.let { LwSnackbarHost(it, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (floating != null || bottom != null) 76.dp else 0.dp)) }
    }
  }
}

/** contentPadding for a list that runs to the bottom edge. [extra]: [Sizes.fabClearance] under a floating button. */
@Composable
fun listPadding(top: Dp = 0.dp, extra: Dp = Space.xl): PaddingValues =
  PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + extra)

/** Back (or close), title and up to two actions. The title wraps to two lines before it is cut. */
@Composable
fun LwTopBar(
  title: String,
  back: (() -> Unit)?,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  closes: Boolean = false,
  actions: @Composable RowScope.() -> Unit = {},
) {
  val c = LinkWellTheme.colors
  Row(
    modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 60.dp).padding(start = if (back == null) Space.gutter else 6.dp, end = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    back?.let { LwIconButton(if (closes) LwIcons.Close else LwIcons.ArrowBack, if (closes) "Close" else "Back", it) }
    Column(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = Space.s)) {
      Text(title, style = MaterialTheme.typography.titleLarge, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
      subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.inkSoft) }
    }
    actions()
  }
}

/** Top of the home screen: "Chats", and "You" with my photo, which opens You. The search field goes under it. */
@Composable
fun HomeTopBar(title: String, onYou: () -> Unit, modifier: Modifier = Modifier, myPhoto: @Composable () -> Unit) {
  Row(
    modifier.statusBarsPadding().fillMaxWidth().padding(start = Space.gutter, end = Space.m, top = Space.s),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      title, style = MaterialTheme.typography.headlineLarge, color = LinkWellTheme.colors.ink,
      maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() },
    )
    // The word is what every instruction names: "tap You at the top of Chats".
    Row(
      Modifier.clip(Corners.round).clickable(role = Role.Button, onClickLabel = "Open You, your settings", onClick = onYou).padding(start = Space.m, top = Space.s, bottom = Space.s, end = Space.s),
      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
      Text("You", style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.ink, maxLines = 1)
      // Its letters or picture would only be read as noise.
      Box(Modifier.clearAndSetSemantics {}) { myPhoto() }
    }
  }
}

/**
 * Top of a conversation (chats and AI chats). Tapping the name opens [onTitle]. [actions]: at most call, video, ⋮.
 * At large text sizes the name gets two lines and the subtitle keeps one.
 */
@Composable
fun ChatTopBar(
  title: String,
  subtitle: String?,
  back: () -> Unit,
  onTitle: (() -> Unit)?,
  modifier: Modifier = Modifier,
  online: Boolean = false,
  avatar: @Composable () -> Unit,
  actions: @Composable RowScope.() -> Unit = {},
) {
  val c = LinkWellTheme.colors
  Column(modifier.background(c.paper)) {
    Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      LwIconButton(LwIcons.ArrowBack, "Back", back)
      Row(
        Modifier.weight(1f).clip(Corners.control).then(if (onTitle != null) Modifier.clickable(onClickLabel = "Chat info", onClick = onTitle) else Modifier)
          .heightIn(min = Space.target).padding(horizontal = Space.xs, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
      ) {
        if (!isLargeText) avatar()
        Column(Modifier.weight(1f)) {
          Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink, maxLines = if (isLargeText) 2 else 1, overflow = TextOverflow.Ellipsis)
          if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = if (online) c.online else c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }
      actions()
    }
    HorizontalDivider(color = c.line)
  }
}

/** The question or title on top of a step ("Let your friend scan this"), with one or two sentences under it. */
@Composable
fun PageIntro(title: String, body: String? = null, modifier: Modifier = Modifier) {
  Column(modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) {
    Text(title, style = MaterialTheme.typography.headlineMedium, color = LinkWellTheme.colors.ink, modifier = Modifier.semantics { heading() })
    body?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft) }
  }
}
