package com.linkwell.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// LinkWell palette: violet-indigo brand ("iris") on cool neutrals.
// Every colour the UI uses comes from here or from MaterialTheme.colorScheme.

object Iris {
  val I50 = Color(0xFFF2F0FF)
  val I100 = Color(0xFFE6E2FF)
  val I200 = Color(0xFFCBC4FF)
  val I300 = Color(0xFFA99EFF)
  val I400 = Color(0xFF8B7DFF)
  val I500 = Color(0xFF6C5CFF)
  val I600 = Color(0xFF5A47F0)
  val I700 = Color(0xFF4635C9)
  val I800 = Color(0xFF2E2385)
  val I900 = Color(0xFF1B1452)
  val Violet = Color(0xFF9B5CFF)
  val Cyan = Color(0xFF7FE3FF)
}

object Neutral {
  // Light
  val L0 = Color(0xFFFFFFFF)
  val L50 = Color(0xFFF7F7FB)
  val L100 = Color(0xFFF0F0F6)
  val L200 = Color(0xFFE4E4EE)
  val L400 = Color(0xFF9A9BB0)
  val L600 = Color(0xFF5E5F75)
  val L900 = Color(0xFF15151F)
  // Dark
  val D0 = Color(0xFF0B0B12)
  val D50 = Color(0xFF12121B)
  val D100 = Color(0xFF1A1A26)
  val D200 = Color(0xFF242433)
  val D400 = Color(0xFF6F7088)
  val D600 = Color(0xFFA6A7BD)
  val D900 = Color(0xFFEDEDF6)
}

val Danger = Color(0xFFE5484D)
val DangerDark = Color(0xFFFF6B70)
val Success = Color(0xFF2BB673)

/** Brand gradient: own message bubbles, primary buttons, badges, the logo. */
val BrandGradient = Brush.linearGradient(listOf(Iris.I500, Iris.Violet))

/** Soft backdrop for the sign-in and QR screens. */
val HeroGradient = Brush.verticalGradient(listOf(Iris.I600, Iris.I500, Iris.Violet))

/** Avatar gradients, picked by a stable hash of the name. */
val AvatarGradients = listOf(
  listOf(Color(0xFF6C5CFF), Color(0xFF9B5CFF)),
  listOf(Color(0xFFFF7A59), Color(0xFFFF4F8B)),
  listOf(Color(0xFF16B9A5), Color(0xFF3B82F6)),
  listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
  listOf(Color(0xFF22C55E), Color(0xFF14B8A6)),
  listOf(Color(0xFF3B82F6), Color(0xFF6366F1)),
  listOf(Color(0xFFEC4899), Color(0xFF8B5CF6)),
  listOf(Color(0xFF0EA5E9), Color(0xFF22D3EE)),
)

/** Sender name colours in group chats (readable on both bubble backgrounds). */
val SenderColors = listOf(
  Color(0xFF7C6CFF), Color(0xFFFF6B4A), Color(0xFF10A894), Color(0xFFE0A100),
  Color(0xFF2F9E44), Color(0xFF3B82F6), Color(0xFFD6338A), Color(0xFF0891B2),
)

fun stableIndex(key: String, size: Int): Int = (key.hashCode() and 0x7fffffff) % size
