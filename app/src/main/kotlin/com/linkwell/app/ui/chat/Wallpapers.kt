package com.linkwell.app.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.linkwell.app.ui.theme.LinkWellTheme

/**
 * Chat backgrounds. A wallpaper is stored as a string: "preset:<id>" or "image:<path>"
 * (a picture the user chose, copied into the app's files). Null or unknown = [DEFAULT].
 */
object Wallpapers {
  const val DEFAULT = "preset:default"

  data class Preset(val id: String, val name: String, val colors: List<Color>?)

  /** colors null = follows the theme (the LinkWell default). */
  val presets = listOf(
    Preset("default", "LinkWell", null),
    Preset("midnight", "Midnight", listOf(Color(0xFF0F2027), Color(0xFF203A43), Color(0xFF2C5364))),
    Preset("aurora", "Aurora", listOf(Color(0xFF1B1B3A), Color(0xFF3A1C71), Color(0xFF0B6E4F))),
    Preset("sunset", "Sunset", listOf(Color(0xFF42275A), Color(0xFF734B6D), Color(0xFF9E5A63))),
    Preset("ocean", "Ocean", listOf(Color(0xFF0B3D91), Color(0xFF0E5E8C), Color(0xFF127C8C))),
    Preset("forest", "Forest", listOf(Color(0xFF0B3D2E), Color(0xFF1E5640), Color(0xFF2F6D4F))),
    Preset("rose", "Rose", listOf(Color(0xFF3A1C32), Color(0xFF5E2B4E), Color(0xFF7A3E65))),
    Preset("sand", "Sand", listOf(Color(0xFFF6EBDD), Color(0xFFEADBC4), Color(0xFFE0CBAE))),
    Preset("mint", "Mint", listOf(Color(0xFFE6F8F2), Color(0xFFD2F0E6), Color(0xFFBFE6D8))),
    Preset("graphite", "Graphite", listOf(Color(0xFF1C1C1E), Color(0xFF1C1C1E))),
  )

  fun presetOf(spec: String?): Preset? =
    spec?.takeIf { it.startsWith("preset:") }?.removePrefix("preset:")?.let { id -> presets.firstOrNull { it.id == id } }

  fun imagePath(spec: String?): String? = spec?.takeIf { it.startsWith("image:") }?.removePrefix("image:")
}

/** Draws a chat background. Pictures get a dark veil so bubbles and day chips stay readable. */
@Composable
fun WallpaperBackground(spec: String?, modifier: Modifier = Modifier) {
  val lw = LinkWellTheme.colors
  val path = Wallpapers.imagePath(spec)
  if (path != null) {
    val img = rememberFileImage(path, 1600)
    Box(modifier.background(lw.chatBackground)) {
      img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
      Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (lw.isDark) 0.45f else 0.22f)))
    }
    return
  }
  val colors = (Wallpapers.presetOf(spec) ?: Wallpapers.presets.first()).colors ?: listOf(lw.chatGlow, lw.chatBackground)
  Box(modifier.background(Brush.verticalGradient(colors)))
}
