package com.linkwell.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.WallpaperKey
import com.linkwell.app.app
import com.linkwell.app.data.ThemeMode
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*

private val TextSizes = listOf(0.9f to "Small", 1f to "Normal", 1.15f to "Large", 1.3f to "Extra large")
private fun sizeName(v: Float) = TextSizes.firstOrNull { it.first == v }?.second ?: "Normal"
private fun themeName(v: ThemeMode) = when (v) { ThemeMode.SYSTEM -> "Same as the phone"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark" }

/** Theme, size of the text in chats (with a sample), wallpaper, Enter key. */
@Composable
fun LookScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val prefs = LocalContext.current.app.container.prefs
  val theme by prefs.theme.collectAsStateWithLifecycle()
  val scale by prefs.textScale.collectAsStateWithLifecycle()
  val enterSends by prefs.enterSends.collectAsStateWithLifecycle()
  var picking by rememberSaveable { mutableStateOf<String?>(null) }
  LookContent(
    theme, scale, enterSends, onTheme = { picking = "theme" }, onSize = { picking = "size" }, onWallpaper = { open(WallpaperKey(null)) },
    onEnterSends = prefs::setEnterSends, back = back,
  )
  when (picking) {
    "theme" -> ChoiceDialog("Light or dark", ThemeMode.entries, theme, ::themeName, { picking = null }, onPick = prefs::setTheme)
    "size" -> ChoiceDialog("Text size in chats", TextSizes.map { it.first }, scale, ::sizeName, { picking = null }, onPick = prefs::setTextScale)
  }
}

@Composable
internal fun LookContent(
  theme: ThemeMode, scale: Float, enterSends: Boolean, onTheme: () -> Unit, onSize: () -> Unit, onWallpaper: () -> Unit,
  onEnterSends: (Boolean) -> Unit, back: () -> Unit,
) = LwScreen(title = "Look and text size", back = back) {
  Sample(scale)
  SettingSection {
    SettingItem("Text size in chats", LwIcons.TextSize, value = sizeName(scale), onClick = onSize)
    SettingItem("Light or dark", LwIcons.Contrast, value = themeName(theme), onClick = onTheme)
    SettingItem("Chat wallpaper", LwIcons.Palette, detail = "For all chats without their own", opens = true, onClick = onWallpaper)
    SettingSwitch("Enter key sends", LwIcons.EnterKey, enterSends, onEnterSends, detail = "Off: the Enter key starts a new line")
  }
}

/** How a message will look: the same text size the chat uses. */
@Composable
private fun Sample(scale: Float) {
  val d = LocalDensity.current
  CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * scale)) {
    Column(
      Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s).clip(Corners.card).background(LinkWellTheme.colors.chatBackground).padding(Space.m)
        .clearAndSetSemantics { contentDescription = "Sample of messages in this text size" },
      verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
      Bubble(mine = false) { BubbleText(AnnotatedString("Is this easy to read?"), mine = false) { BubbleMeta("14:05", mine = false) } }
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Bubble(mine = true) { BubbleText(AnnotatedString("Yes, just right"), mine = true) { BubbleMeta("14:06", mine = true, status = MessageStatus.Read) } }
      }
    }
  }
}
