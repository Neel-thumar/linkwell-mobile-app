package com.linkwell.app.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.ImageTools
import com.linkwell.app.ui.common.openOr
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Bubble
import com.linkwell.app.ui.components.BubbleMeta
import com.linkwell.app.ui.components.BubbleText
import com.linkwell.app.ui.components.DayDivider
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.app.ui.components.SectionTitle
import com.linkwell.app.ui.components.SettingItem
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Pick a chat background: a plain colour or a picture from the gallery, seen at once behind two sample bubbles. [chatId] null = the default for every chat that has none of its own. */
@Composable
fun WallpaperScreen(chatId: String?, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val dao = container.db.chats()
  val prefs by remember(chatId) { chatId?.let { dao.prefsFlow(it) } ?: flowOf(null) }.collectAsStateWithLifecycle(null)
  val default by container.prefs.defaultWallpaper.collectAsStateWithLifecycle()
  val own = if (chatId == null) default else prefs?.wallpaper
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()

  suspend fun set(spec: String?) {
    val before = if (chatId == null) container.prefs.defaultWallpaper.value else dao.prefs(chatId)?.wallpaper
    if (chatId == null) container.prefs.setDefaultWallpaper(spec) else dao.updatePrefs(chatId) { it.copy(wallpaper = spec) }
    // The private copy of a picture that is no longer used here. Each copy has one user: its name starts with the chat's id.
    Wallpapers.imagePath(before)?.takeIf { before != spec }?.let(::File)?.takeIf { it.parentFile == wallpaperDir(context.filesDir) }?.delete()
  }

  val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
    uri ?: return@rememberLauncherForActivityResult
    runner.run(tag = "photo") {
      // A private copy, so the background stays even if the photo is deleted from the gallery.
      val bmp = ImageTools.fit(ImageTools.decode(context, uri, 1800), 1800)
      val file = File(wallpaperDir(context.filesDir).apply { mkdirs() }, "${chatId ?: "default"}-${System.currentTimeMillis()}.jpg")
      file.writeBytes(ImageTools.jpeg(bmp, 85))
      set("image:${file.absolutePath}")
    }
  }

  WallpaperContent(
    current = own ?: default ?: Wallpapers.DEFAULT, oneChat = chatId != null, followsDefault = own == null, busy = runner.isBusy("photo"), snackbar = snackbar, back = back,
    onPhoto = { pick.openOr(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) { words -> scope.launch { snackbar.showSnackbar(words) } } }, onPick = { spec -> runner.run { set(spec) } },
  )
}

private fun wallpaperDir(files: File) = File(files, "wallpapers")

/** [onPick] null = no wallpaper of its own. */
@Composable
internal fun WallpaperContent(
  current: String, oneChat: Boolean, followsDefault: Boolean, busy: Boolean, snackbar: SnackbarHostState, back: () -> Unit, onPhoto: () -> Unit, onPick: (String?) -> Unit,
) = LwScreen(title = "Wallpaper", back = back, subtitle = if (oneChat) "For this chat only" else "For all chats without their own", snackbar = snackbar) {
  Sample(current)
  SettingItem("Choose a photo", LwIcons.Image, detail = if (Wallpapers.imagePath(current) != null) "Your photo is in use" else "Use one of your own pictures", busy = busy, onClick = onPhoto)
  if (oneChat) SettingItem(
    "Same as my other chats", LwIcons.Forum, trailing = if (followsDefault) ({ Icon(LwIcons.Check, "In use", tint = LinkWellTheme.colors.accent) }) else null,
    onClick = { if (!followsDefault) onPick(null) },
  )
  SectionTitle("Colours", Modifier.padding(top = Space.s))
  // Someone who chose one of the earlier backgrounds still sees it here, as long as it is in use.
  val shown = Wallpapers.choices + Wallpapers.retired.filter { it.spec == current }
  Column(Modifier.padding(horizontal = Space.gutter).selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.m)) {
    shown.chunked(3).forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        row.forEach { p -> Swatch(p, p.spec == current, Modifier.weight(1f)) { onPick(p.spec) } }
        repeat(3 - row.size) { Box(Modifier.weight(1f)) }
      }
    }
  }
}

@Composable
private fun Swatch(p: Wallpapers.Preset, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
  val c = LinkWellTheme.colors
  Column(modifier.clip(Corners.control).selectable(selected, role = Role.RadioButton, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
      Modifier.fillMaxWidth().height(68.dp).clip(Corners.control).background(Wallpapers.brush(p.spec, c))
        .border(if (selected) 3.dp else 1.dp, if (selected) c.accent else c.line, Corners.control),
      contentAlignment = Alignment.Center,
    ) {
      if (selected) Box(Modifier.size(Sizes.icon + 4.dp).background(c.accent, Corners.round), contentAlignment = Alignment.Center) { Icon(LwIcons.Check, null, Modifier.size(Sizes.iconSmall), tint = c.onAccent) }
    }
    Text(p.name, style = MaterialTheme.typography.bodySmall, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = Space.xs))
  }
}

/** Two bubbles on the wallpaper, as in a chat. */
@Composable
private fun Sample(spec: String) = Box(
  Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s).clip(Corners.card).border(1.dp, LinkWellTheme.colors.line, Corners.card).clearAndSetSemantics {},
) {
  WallpaperBackground(spec, Modifier.matchParentSize())
  Column(Modifier.fillMaxWidth().padding(Space.m).padding(bottom = Space.s)) {
    DayDivider("Today")
    Bubble(mine = false) { BubbleText(AnnotatedString("Can you read this well?"), false) { BubbleMeta("09:12", false) } }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
      Bubble(mine = true) { BubbleText(AnnotatedString("Yes, looks good"), true) { BubbleMeta("09:20", true, status = MessageStatus.Read) } }
    }
  }
}
