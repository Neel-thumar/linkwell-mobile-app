package com.linkwell.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The looks of the voice page, the only place that does not wear LinkWell's colours. The moving picture of each is in
 * ui/voice/VoiceScenes.kt. [top] and [bottom]: the ground behind everything. [glow]: the look's own light.
 */
@Immutable
enum class VoiceLook(
  val id: String, val title: String, val dark: Boolean, val top: Color, val bottom: Color, val on: Color, val onSoft: Color,
  /** Round control, off and on. */
  val control: Color, val controlOn: Color, val onControlOn: Color,
  val glow: Color, val second: Color, val third: Color,
  /** The sign in the middle of the circle, on [core]. */
  val core: Color, val onCore: Color,
) {
  Galaxy("galaxy", "Galaxy", true, Color(0xFF05060F), Color(0xFF0D1230), Color(0xFFFFFFFF), Color(0xFFB9C2E6), Color(0xFF222A55), Color(0xFFFFD98A), Color(0xFF05060F),
    Color(0xFFFFD98A), Color(0xFF7FB4FF), Color(0xFFFF8FB8), Color(0xFF0B1030), Color(0xFFFFF4DC)),
  Aurora("aurora", "Aurora", true, Color(0xFF04121C), Color(0xFF0A2530), Color(0xFFF4FFFB), Color(0xFFAFD3CC), Color(0xFF1B4450), Color(0xFF7CF5C4), Color(0xFF04121C),
    Color(0xFF5CF2B2), Color(0xFF3CC3E8), Color(0xFFE97BD0), Color(0xFFEAF7F2), Color(0xFF0A2530)),
  Ocean("ocean", "Ocean", true, Color(0xFF0A4C6B), Color(0xFF021520), Color(0xFFFFFFFF), Color(0xFFBCDDE8), Color(0xFF14506A), Color(0xFFA6F4F0), Color(0xFF021520),
    Color(0xFF49E0E0), Color(0xFF1C8FC4), Color(0xFFD9FFFB), Color(0xFF063249), Color(0xFFFFFFFF)),
  Lava("lava", "Lava", true, Color(0xFF120607), Color(0xFF2B0B0A), Color(0xFFFFF6EC), Color(0xFFE6BFAE), Color(0xFF56211A), Color(0xFFFFB347), Color(0xFF120607),
    Color(0xFFFFB02E), Color(0xFFFF5A1F), Color(0xFFB3122A), Color(0xFFFFC24A), Color(0xFF2B0B0A)),
  Ink("ink", "Ink", false, Color(0xFFF7F1E4), Color(0xFFE9DFCB), Color(0xFF1B1713), Color(0xFF5A5045), Color(0xFFD9CCB3), Color(0xFF1B1713), Color(0xFFF7F1E4),
    Color(0xFF1B1713), Color(0xFFB8321F), Color(0xFF7D6F5E), Color(0xFFB8321F), Color(0xFFFFF8EC));

  companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Galaxy }
}
