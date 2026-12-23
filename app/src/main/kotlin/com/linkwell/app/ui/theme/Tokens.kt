package com.linkwell.app.ui.theme

import android.animation.ValueAnimator
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Distances. A 4 dp grid; pick the nearest one instead of inventing a size. */
object Space {
  /** Between an icon and its text inside a line. */
  val xs = 4.dp
  val s = 8.dp
  val m = 12.dp
  val l = 16.dp
  val xl = 24.dp
  val xxl = 32.dp
  val huge = 48.dp
  /** Left and right edge of every screen, row, sheet and bar. */
  val gutter = 20.dp
  /** Smallest thing a finger must hit. */
  val target = 48.dp
  /** Widest a column of text or controls gets on big screens. */
  val maxWidth = 600.dp
}

/** Sizes of recurring parts. */
object Sizes {
  val avatarHero = 104.dp
  val avatarRow = 52.dp
  val avatarSmall = 40.dp
  /** Beside a group message. */
  val avatarTiny = 28.dp
  val icon = 24.dp
  val iconSmall = 20.dp
  /** Inside a line of small text. */
  val iconTiny = 16.dp
  val button = 52.dp
  val bubbleMax = 300.dp
  /** Room a floating button needs under the last list row. */
  val fabClearance = 104.dp
}

/** Corners. Controls 14, bubbles 18, sheets and dialogs 26. Round is for people, counts and the send button only. */
object Corners {
  val control: Shape = RoundedCornerShape(14.dp)
  val media: Shape = RoundedCornerShape(14.dp)
  val card: Shape = RoundedCornerShape(18.dp)
  val dialog: Shape = RoundedCornerShape(26.dp)
  val sheet: Shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
  val inset: Shape = RoundedCornerShape(10.dp)
  val round: Shape = CircleShape
  /** Avatars that are not one person: groups, computers, AI agents. */
  val squared: Shape = RoundedCornerShape(percent = 32)

  /** A bubble in a run: corners on the sender's side are tight where it touches the next bubble. */
  fun bubble(mine: Boolean, first: Boolean, last: Boolean): Shape {
    val r = 18.dp; val t = 5.dp
    val top = if (first) r else t
    val bottom = if (last) r else t
    return if (mine) RoundedCornerShape(r, top, bottom, r) else RoundedCornerShape(top, r, r, bottom)
  }
}

/** Shadows. Paper is flat; only things that float over content cast one. */
object Elevation {
  val flat = 0.dp
  /** Composer pieces, jump button, New chat. */
  val floating = 2.dp
  val menu = 6.dp
}

/** Wired by [LinkWellTheme]; true when the phone's "Remove animations" is on. */
val LocalReducedMotion = staticCompositionLocalOf { false }

internal fun systemReducedMotion(): Boolean = !ValueAnimator.areAnimatorsEnabled()

/**
 * Motion: short, and only to show where something came from. With reduced motion things
 * appear in place. Endless movement (skeletons, pulses) must check [reduced] itself.
 */
object Motion {
  /** Pressed, ticked, swapped icon. */
  const val QUICK = 120
  /** Something appears, a row expands. */
  const val STANDARD = 220
  /** Screen to screen. */
  const val SCREEN = 300
  val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

  val reduced: Boolean @Composable @ReadOnlyComposable get() = LocalReducedMotion.current

  @Composable @ReadOnlyComposable
  fun <T> spec(millis: Int = STANDARD): FiniteAnimationSpec<T> = if (reduced) snap() else tween(millis, easing = easing)

  /** Things that follow a finger back to rest (swipe to reply). */
  @Composable @ReadOnlyComposable
  fun <T> settle(): FiniteAnimationSpec<T> = if (reduced) snap() else spring(dampingRatio = 0.75f, stiffness = 500f)

  /** For lines that push content down (notices, connection line, reply strip). */
  @Composable @ReadOnlyComposable
  fun expand(): EnterTransition = if (reduced) EnterTransition.None else expandVertically(tween(STANDARD, easing = easing)) + fadeIn(tween(STANDARD))

  @Composable @ReadOnlyComposable
  fun collapse(): ExitTransition = if (reduced) ExitTransition.None else shrinkVertically(tween(STANDARD, easing = easing)) + fadeOut(tween(QUICK))
}

val LinkWellShapes = Shapes(
  extraSmall = RoundedCornerShape(10.dp),
  small = RoundedCornerShape(14.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(18.dp),
  extraLarge = RoundedCornerShape(26.dp),
)
