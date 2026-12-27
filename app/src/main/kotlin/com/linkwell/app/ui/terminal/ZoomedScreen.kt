package com.linkwell.app.ui.terminal

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.linkwell.core.terminal.TerminalSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** For a computer's screen that needs very small letters to be all in view. */
internal const val SMALLEST_SP = 2f
/** Letters are never zoomed beyond this. */
private const val BIGGEST_SP = 22f

/**
 * The terminal. With [whole] null it fills the space. Otherwise it is a terminal of that size, at first all of it in
 * view: two fingers zoom, and one finger moves what is zoomed. The terminal's own pinch springs back, hence this.
 * A swipe in a direction with nothing to move stays the terminal's, so scrolling back still works.
 */
@Composable
internal fun ZoomedScreen(
  whole: TerminalSize?, face: Typeface,
  /** [biggest] is the largest font the terminal may choose: with [whole] the one that was zoomed to. */
  terminal: @Composable (modifier: Modifier, biggest: TextUnit) -> Unit,
) {
  BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    // One letter's width and height for each pixel of font size, measured as the terminal measures.
    val cell = remember(face) {
      val p = Paint().apply { typeface = face; textSize = 100f }
      p.measureText("M") / 100f to ceil(p.fontMetrics.descent - p.fontMetrics.ascent) / 100f
    }
    var zoom by remember(whole) { mutableFloatStateOf(1f) }
    var moved by remember(whole) { mutableStateOf(Offset.Zero) }
    val fits = whole?.let { min(width / (it.cols * cell.first), height / (it.rows * cell.second)) } ?: 0f
    val density = LocalDensity.current
    val most = if (whole == null) 1f else (with(density) { BIGGEST_SP.sp.toPx() } / fits).coerceAtLeast(1f)

    // The size of the terminal at a zoom: a pixel more for each row, because the terminal rounds rows up.
    fun sizeAt(z: Float): Pair<Int, Int> {
      val w = whole ?: return width to height
      val font = fits * z
      return ceil(w.cols * cell.first * font).toInt() + 1 to (w.rows * ceil(cell.second * font)).toInt() + w.rows
    }
    fun within(o: Offset, size: Pair<Int, Int>) =
      Offset(o.x.coerceIn(0f, (size.first - width).coerceAtLeast(0).toFloat()), o.y.coerceIn(0f, (size.second - height).coerceAtLeast(0).toFloat()))

    val gestures = if (whole == null) Modifier else Modifier.pointerInput(whole, width, height, fits) {
      awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var ours: Boolean? = null // undecided until the finger has gone far enough
        var gone = Offset.Zero
        while (true) {
          val event = awaitPointerEvent(PointerEventPass.Initial)
          if (event.changes.none { it.pressed }) break
          val pan = event.calculatePan()
          if (event.changes.count { it.pressed } > 1) {
            ours = true
            val next = (zoom * event.calculateZoom()).coerceIn(1f, most)
            // What is between the fingers stays between them.
            val middle = event.calculateCentroid()
            if (middle != Offset.Unspecified) moved = within((moved + middle) * (next / zoom) - middle - pan, sizeAt(next))
            zoom = next
          } else if (ours == null) {
            gone += pan
            if (gone.getDistance() > viewConfiguration.touchSlop) {
              val size = sizeAt(zoom)
              ours = if (abs(gone.x) > abs(gone.y)) size.first > width + 1 else size.second > height + whole.rows
              if (ours == true) moved = within(moved - gone, size)
            }
          } else if (ours == true) moved = within(moved - pan, sizeAt(zoom))
          if (ours == true) event.changes.forEach { it.consume() }
        }
      }
    }

    Box(Modifier.fillMaxSize().then(gestures)) {
      // The terminal fits its font to the space without regard to Android's font size setting and then draws with it,
      // so the font is capped at what the space was made for.
      val biggest = if (whole == null) 30.sp else with(density) { (fits * zoom).toSp() }.value.coerceAtLeast(SMALLEST_SP).sp
      terminal(
        if (whole == null) Modifier.fillMaxSize() else Modifier.layout { measurable, c ->
          val (w, h) = sizeAt(zoom)
          val placed = measurable.measure(Constraints.fixed(w, h))
          val at = within(moved, w to h)
          layout(c.maxWidth, c.maxHeight) { placed.place(-at.x.roundToInt(), -at.y.roundToInt()) }
        },
        biggest,
      )
    }
  }
}
