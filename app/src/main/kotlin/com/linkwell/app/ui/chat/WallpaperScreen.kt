package com.linkwell.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.ImageTools
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ActionColors
import com.linkwell.app.ui.components.ActionRow
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.app.ui.theme.LinkWellTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pick a chat background: presets with a live preview, or a picture from the gallery.
 * [chatId] null = the default for every chat that has none of its own.
 */
@Composable
fun WallpaperScreen(chatId: String?, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val dao = container.db.chats()
  val prefs by remember(chatId) { chatId?.let { dao.prefsFlow(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsStateWithLifecycle(null)
  val default by container.prefs.defaultWallpaper.collectAsStateWithLifecycle()
  val current = if (chatId == null) default ?: Wallpapers.DEFAULT else prefs?.wallpaper ?: default ?: Wallpapers.DEFAULT
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)

  fun choose(spec: String?) = runner.run {
    if (chatId == null) container.prefs.setDefaultWallpaper(spec)
    else dao.updatePrefs(chatId) { it.copy(wallpaper = spec) }
  }

  val pick = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    uri ?: return@rememberLauncherForActivityResult
    runner.run {
      // A private copy, so the background stays even if the photo is deleted from the gallery.
      val file = withContext(Dispatchers.Default) {
        val bmp = ImageTools.fit(ImageTools.decode(context, uri, 1800), 1800)
        val dir = File(context.filesDir, "wallpapers").apply { mkdirs() }
        File(dir, "${chatId ?: "default"}-${System.currentTimeMillis()}.jpg").apply { writeBytes(ImageTools.jpeg(bmp, 85)) }
      }
      if (chatId == null) container.prefs.setDefaultWallpaper("image:${file.absolutePath}")
      else dao.updatePrefs(chatId) { it.copy(wallpaper = "image:${file.absolutePath}") }
    }
  }

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
      ScreenHeader("Wallpaper", back, subtitle = if (chatId == null) "For all chats without their own" else "For this chat only")
      LazyVerticalGrid(
        GridCells.Fixed(3), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
          Column {
            ActionRow("Choose from gallery", "Use one of your photos", LwIcons.Image, ActionColors.Purple) {
              pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            if (chatId != null && prefs?.wallpaper != null) {
              ActionRow("Use the default", "Same as your other chats", LwIcons.Close, ActionColors.Teal) { choose(null) }
            }
          }
        }
        val imagePath = Wallpapers.imagePath(current)
        if (imagePath != null) item(span = { GridItemSpan(maxLineSpan) }) {
          Text("Your picture", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (imagePath != null) item { WallpaperTile(current, "Picture", selected = true) {} }
        item(span = { GridItemSpan(maxLineSpan) }) {
          Text("Colours", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        items(Wallpapers.presets, key = { it.id }) { p ->
          val spec = "preset:${p.id}"
          WallpaperTile(spec, p.name, selected = current == spec) { choose(spec) }
        }
      }
    }
  }
}

/** A small phone-shaped preview with two bubbles on the wallpaper. */
@Composable
private fun WallpaperTile(spec: String, name: String, selected: Boolean, onClick: () -> Unit) {
  val lw = LinkWellTheme.colors
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
      Modifier.fillMaxWidth().aspectRatio(0.6f).clip(RoundedCornerShape(18.dp))
        .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
        .clickable(onClick = onClick),
    ) {
      WallpaperBackground(spec, Modifier.fillMaxSize())
      Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Bottom) {
        Box(Modifier.width(52.dp).height(16.dp).background(lw.bubbleTheirs, RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
          Box(Modifier.width(44.dp).height(16.dp).background(BrandGradient, RoundedCornerShape(8.dp)))
        }
      }
      if (selected) Box(
        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
      ) { Icon(LwIcons.Check, "Selected", Modifier.size(14.dp), tint = Color.White) }
    }
    Spacer(Modifier.height(6.dp))
    Text(name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
  }
}
