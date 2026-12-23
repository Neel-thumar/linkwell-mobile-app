package com.linkwell.app.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import com.linkwell.app.ui.common.rememberCachedImage
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.LwColors

/**
 * Chat backgrounds. A wallpaper is stored as a string: "preset:<id>" or "image:<path>"
 * (a picture the user chose, copied into the app's files). Null or unknown = [DEFAULT].
 * Never remove or rename an id: phones have them stored.
 */
object Wallpapers {
  const val DEFAULT = "preset:default"

  /** [person]: index in LwColors.people whose soft colour tints the paper, so it follows light and dark. [old]: fixed colours from before the redesign. */
  data class Preset(val id: String, val name: String, val person: Int? = null, val old: List<Color>? = null) { val spec get() = "preset:$id" }

  /** What the picker offers. */
  val choices = listOf(
    Preset("default", "Plain"),
    Preset("tint-rose", "Rose", 0), Preset("tint-clay", "Clay", 1), Preset("tint-moss", "Moss", 2), Preset("tint-mint", "Mint", 3),
    Preset("tint-lagoon", "Lagoon", 4), Preset("tint-sky", "Sky", 5), Preset("tint-iris", "Iris", 6), Preset("tint-orchid", "Orchid", 7),
  )

  /** Not offered any more, still drawn for people who chose them. */
  val retired = listOf(
    Preset("midnight", "Midnight", old = listOf(Color(0xFF0F2027), Color(0xFF203A43), Color(0xFF2C5364))),
    Preset("aurora", "Aurora", old = listOf(Color(0xFF1B1B3A), Color(0xFF3A1C71), Color(0xFF0B6E4F))),
    Preset("sunset", "Sunset", old = listOf(Color(0xFF42275A), Color(0xFF734B6D), Color(0xFF9E5A63))),
    Preset("ocean", "Ocean", old = listOf(Color(0xFF0B3D91), Color(0xFF0E5E8C), Color(0xFF127C8C))),
    Preset("forest", "Forest", old = listOf(Color(0xFF0B3D2E), Color(0xFF1E5640), Color(0xFF2F6D4F))),
    Preset("rose", "Rose", old = listOf(Color(0xFF3A1C32), Color(0xFF5E2B4E), Color(0xFF7A3E65))),
    Preset("sand", "Sand", old = listOf(Color(0xFFF6EBDD), Color(0xFFEADBC4), Color(0xFFE0CBAE))),
    Preset("mint", "Mint", old = listOf(Color(0xFFE6F8F2), Color(0xFFD2F0E6), Color(0xFFBFE6D8))),
    Preset("graphite", "Graphite", old = listOf(Color(0xFF1C1C1E), Color(0xFF1C1C1E))),
  )

  fun presetOf(spec: String?): Preset? =
    spec?.takeIf { it.startsWith("preset:") }?.removePrefix("preset:")?.let { id -> (choices + retired).firstOrNull { it.id == id } }

  fun imagePath(spec: String?): String? = spec?.takeIf { it.startsWith("image:") }?.removePrefix("image:")

  /** What is painted for [spec] when it is not a picture. */
  fun brush(spec: String?, c: LwColors): Brush {
    val p = presetOf(spec) ?: choices.first()
    return when {
      p.old != null -> Brush.verticalGradient(p.old)
      p.person != null -> SolidColor(lerp(c.chatBackground, c.people[p.person].soft, if (c.isDark) 0.4f else 0.55f))
      else -> SolidColor(c.chatBackground)
    }
  }
}

/** Draws a chat background. Pictures get a dark veil so bubbles stay the brightest thing. A picture that is gone leaves the plain background. */
@Composable
fun WallpaperBackground(spec: String?, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  val path = Wallpapers.imagePath(spec)
  if (path == null) { Box(modifier.background(Wallpapers.brush(spec, c))); return }
  val img = rememberCachedImage(path, 1600)
  Box(modifier.background(c.chatBackground)) {
    if (img != null) {
      Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
      Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (c.isDark) 0.45f else 0.22f)))
    }
  }
}
