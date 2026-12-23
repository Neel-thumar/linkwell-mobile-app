package com.linkwell.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

// LinkWell palette: "marigold and leaf". Why: see _context/design-system.md.
// Every colour the UI uses is a role in [LwColors]. Screens never write a hex value.
// Contrast pairs are checked by ThemeContrastTest; change a value and run it.

/** Fixed brand colours, the same in light and dark (logo, launch screen, code frame). */
object Brand {
  /** Yours: my messages, the next step, my ring in the logo. */
  val Marigold = Color(0xFFFBC952)
  /** The app's own dark green: launch screen, icon, call screen. Same value as `brand_leaf` in res/values/colors.xml. */
  val Leaf = Color(0xFF14382C)
  /** The other person's ring in the logo. */
  val Petal = Color(0xFFF4F1E6)
  val Ink = Color(0xFF17221D)
}

/** Colour roles. Read with [LinkWellTheme.colors]. */
@Immutable
data class LwColors(
  val isDark: Boolean,
  // Surfaces, from back to front.
  /** Screen background. */
  val paper: Color,
  /** Sheets, dialogs, menus. */
  val raised: Color,
  /** Filled controls on paper: search, secondary buttons, notices, selected rows. */
  val sunken: Color,
  /** Default chat background. */
  val chatBackground: Color,
  // Text and icons.
  val ink: Color,
  /** Secondary text; still 4.5:1 on every surface. */
  val inkSoft: Color,
  /** Hairlines between areas (decorative). */
  val line: Color,
  /** Edges a user must see: text fields, outlined controls (3:1). */
  val lineStrong: Color,
  // Accent: links, text buttons, switches, unread counts. Not for large areas.
  val accent: Color,
  val onAccent: Color,
  val accentSoft: Color,
  val onAccentSoft: Color,
  // Yours: my bubbles and the one primary action on a screen.
  val mine: Color,
  val onMine: Color,
  val onMineSoft: Color,
  /** Tint of a quote, file or voice control inside my bubble. */
  val mineInset: Color,
  // Theirs: bubbles of everyone else.
  val theirs: Color,
  val onTheirs: Color,
  val onTheirsSoft: Color,
  val theirsInset: Color,
  // Meaning.
  val danger: Color,
  val dangerSoft: Color,
  val onDangerSoft: Color,
  val online: Color,
  // Snackbar: the opposite of paper.
  val inverse: Color,
  val onInverse: Color,
  val inverseAccent: Color,
  /** People: avatar fill, avatar letters, name text. See [person]. */
  val people: List<PersonColor>,
) {
  /** The colour of a person or chat, stable for the same [key] (name or device id). */
  fun person(key: String): PersonColor = people[stableIndex(key, people.size)]

  // Names used by screens not rebuilt yet.
  @Deprecated("Use theirs", ReplaceWith("theirs")) val bubbleTheirs get() = theirs
  @Deprecated("Use onTheirs", ReplaceWith("onTheirs")) val onBubbleTheirs get() = onTheirs
  @Deprecated("Use onMine", ReplaceWith("onMine")) val onBubbleMine get() = onMine
  @Deprecated("Use onMineSoft", ReplaceWith("onMineSoft")) val metaMine get() = onMineSoft
  @Deprecated("Use onMine", ReplaceWith("onMine")) val readTick get() = onMine
  @Deprecated("Use line", ReplaceWith("line")) val divider get() = line
  @Deprecated("Use chatBackground: there is no glow", ReplaceWith("chatBackground")) val chatGlow get() = chatBackground
}

/** One person's colour: [soft] behind [onSoft] in avatars, [name] as text on any surface. */
@Immutable
data class PersonColor(val soft: Color, val onSoft: Color, val name: Color)

private val PeopleLight = listOf(
  PersonColor(Color(0xFFFED2CF), Color(0xFF622828), Color(0xFF8B3B3B)), // rose
  PersonColor(Color(0xFFFAD6C0), Color(0xFF5F2E09), Color(0xFF86430F)), // clay
  PersonColor(Color(0xFFD4E5C2), Color(0xFF30450B), Color(0xFF466312)), // moss
  PersonColor(Color(0xFFC2E9D3), Color(0xFF004A2D), Color(0xFF006A42)), // mint
  PersonColor(Color(0xFFB8E9EB), Color(0xFF00494F), Color(0xFF006970)), // lagoon
  PersonColor(Color(0xFFC3E2FE), Color(0xFF084066), Color(0xFF0D5C91)), // sky
  PersonColor(Color(0xFFDDD9FE), Color(0xFF3D3466), Color(0xFF584B90)), // iris
  PersonColor(Color(0xFFF8D1E6), Color(0xFF5B2847), Color(0xFF823C66)), // orchid
)

private val PeopleDark = listOf(
  PersonColor(Color(0xFF643A39), Color(0xFFFFDEDC), Color(0xFFF2A7A4)),
  PersonColor(Color(0xFF613E28), Color(0xFFFFE1D0), Color(0xFFEDAE88)),
  PersonColor(Color(0xFF3E4E2A), Color(0xFFE0EDD1), Color(0xFFADC98A)),
  PersonColor(Color(0xFF28523C), Color(0xFFD2F1DF), Color(0xFF89D0AA)),
  PersonColor(Color(0xFF145154), Color(0xFFCAF1F2), Color(0xFF71D0D5)),
  PersonColor(Color(0xFF2A4B66), Color(0xFFD3EBFF), Color(0xFF8CC4F4)),
  PersonColor(Color(0xFF474266), Color(0xFFE7E4FF), Color(0xFFBCB4F4)),
  PersonColor(Color(0xFF5F3A4F), Color(0xFFFDDEEE), Color(0xFFE8A7CB)),
)

val LightColors = LwColors(
  isDark = false,
  paper = Color(0xFFFDFDFC), raised = Color(0xFFFFFFFF), sunken = Color(0xFFEFF2F0), chatBackground = Color(0xFFE9EEEB),
  ink = Color(0xFF17221D), inkSoft = Color(0xFF4F5B55), line = Color(0xFFDFE4E1), lineStrong = Color(0xFF7C8982),
  accent = Color(0xFF1B5E48), onAccent = Color(0xFFFFFFFF), accentSoft = Color(0xFFD9EBE2), onAccentSoft = Color(0xFF123F30),
  mine = Color(0xFFFFD877), onMine = Color(0xFF17221D), onMineSoft = Color(0xFF574A22), mineInset = Color(0xFFF7C750),
  theirs = Color(0xFFFFFFFF), onTheirs = Color(0xFF17221D), onTheirsSoft = Color(0xFF4F5B55), theirsInset = Color(0xFFEFF2F0),
  danger = Color(0xFFB3261E), dangerSoft = Color(0xFFFBE3E0), onDangerSoft = Color(0xFF7A1812), online = Color(0xFF17784A),
  inverse = Color(0xFF22302A), onInverse = Color(0xFFF1F5F2), inverseAccent = Color(0xFFFBC952),
  people = PeopleLight,
)

val DarkColors = LwColors(
  isDark = true,
  paper = Color(0xFF101613), raised = Color(0xFF1C2521), sunken = Color(0xFF212B26), chatBackground = Color(0xFF0B100E),
  ink = Color(0xFFE8EEEA), inkSoft = Color(0xFFA9B5AF), line = Color(0xFF28332E), lineStrong = Color(0xFF75827B),
  accent = Color(0xFFF2C65A), onAccent = Color(0xFF17221D), accentSoft = Color(0xFF3B3521), onAccentSoft = Color(0xFFFBE3A9),
  mine = Color(0xFFE4B756), onMine = Color(0xFF17221D), onMineSoft = Color(0xFF43391A), mineInset = Color(0xFFCFA243),
  theirs = Color(0xFF222C27), onTheirs = Color(0xFFE8EEEA), onTheirsSoft = Color(0xFFA9B5AF), theirsInset = Color(0xFF2F3B35),
  danger = Color(0xFFFFB0A6), dangerSoft = Color(0xFF4A211D), onDangerSoft = Color(0xFFFFDAD5), online = Color(0xFF5CCB93),
  inverse = Color(0xFFE8EEEA), onInverse = Color(0xFF17221D), inverseAccent = Color(0xFF1B5E48),
  people = PeopleDark,
)

/** Call screens look the same in light and dark: a dark, quiet room. White text on all of these. */
object CallColors {
  val background = Brand.Leaf
  val on = Color(0xFFFFFFFF)
  val onSoft = Color(0xFFC7D6CE)
  /** Round control, off / on. */
  val control = Color(0xFF2B5243)
  val controlOn = Color(0xFFFFFFFF)
  val onControlOn = Brand.Ink
  val answer = Color(0xFF1E7A4B)
  val end = Color(0xFFC0342B)
  /** Behind text over a video or photo. */
  val scrim = Color(0x99000000)
}

fun stableIndex(key: String, size: Int): Int = (key.hashCode() and 0x7fffffff) % size

object LinkWellTheme {
  val colors: LwColors @Composable @ReadOnlyComposable get() = LocalLwColors.current
}
