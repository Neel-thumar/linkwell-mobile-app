package com.linkwell.app.ui.voice

import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.VoiceLook
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val TAU = (2 * PI).toFloat()

/** What the picture follows. Read it only while drawing: it changes with every frame. */
@Stable
internal class Pulse(time: Float) {
  /** Runs faster while something happens. */
  var time by mutableFloatStateOf(time); internal set
  /** The voice, 0 to 1: up at once, down slowly. */
  var loud by mutableFloatStateOf(0f); internal set
  /** 0 = resting, 1 = listening. */
  var open by mutableFloatStateOf(0f); internal set
}

/** With reduced motion the picture stands still and only shows the state. */
@Composable
internal fun rememberPulse(phase: VoicePhase, level: () -> Float): Pulse {
  val pulse = remember { Pulse(7f) }
  val now by rememberUpdatedState(phase); val heard by rememberUpdatedState(level)
  val still = Motion.reduced
  LaunchedEffect(still, if (still) phase else null) {
    if (still) { pulse.loud = 0f; pulse.open = if (phase == VoicePhase.Listening) 1f else 0f; return@LaunchedEffect }
    var before = 0L; var speed = 0.4f
    while (true) withFrameNanos { t ->
      val dt = if (before == 0L) 0f else ((t - before) / 1e9f).coerceAtMost(0.05f); before = t
      val busy = now == VoicePhase.Thinking || now == VoicePhase.Sending
      val live = now == VoicePhase.Listening || now == VoicePhase.Speaking
      speed += ((if (busy) 2.2f else if (live) 1f else 0.4f) - speed) * (dt * 3f)
      pulse.time += dt * speed
      val want = if (live) heard().coerceIn(0f, 1f) else 0f
      pulse.loud += (want - pulse.loud) * (dt * if (want > pulse.loud) 18f else 5f).coerceAtMost(1f)
      pulse.open += ((if (now == VoicePhase.Listening) 1f else 0f) - pulse.open) * (dt * 6f).coerceAtMost(1f)
    }
  }
  return pulse
}

/** One look, drawn. Keeps its paths and points, so that a frame makes next to nothing new. */
internal abstract class Scene(val look: VoiceLook) {
  /** The whole page. */
  open fun DrawScope.ground(p: Pulse) {}
  /** The circle, [r] its radius at rest; it may grow to about 1.35 of that. */
  abstract fun DrawScope.orb(p: Pulse, r: Float)

  protected fun DrawScope.halo(color: Color, r: Float, alpha: Float) =
    drawCircle(Brush.radialGradient(0f to color.copy(alpha = alpha), 0.45f to color.copy(alpha = alpha * 0.45f), 1f to Color.Transparent, center = center, radius = r), r)

  /** A closed soft line around the middle; [reach] gives the distance for an angle. */
  protected inline fun DrawScope.ring(path: Path, steps: Int, reach: (Float) -> Float) {
    path.rewind()
    for (i in 0..steps) {
      val a = TAU * i / steps; val d = reach(if (i == steps) 0f else a)
      val x = center.x + cos(a) * d; val y = center.y + sin(a) * d
      if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
  }
}

internal fun sceneOf(look: VoiceLook): Scene = when (look) {
  VoiceLook.Galaxy -> GalaxyScene()
  VoiceLook.Aurora -> AuroraScene()
  VoiceLook.Ocean -> OceanScene()
  VoiceLook.Lava -> LavaScene()
  VoiceLook.Ink -> InkScene()
}

/** Small lights spread over the page: x and y from 0 to 1, size and a time of their own. */
private class Lights(n: Int, seed: Int) {
  val x = FloatArray(n); val y = FloatArray(n); val s = FloatArray(n); val t = FloatArray(n)
  init { val r = Random(seed); for (i in 0 until n) { x[i] = r.nextFloat(); y[i] = r.nextFloat(); s[i] = r.nextFloat(); t[i] = r.nextFloat() * TAU } }
}

private fun DrawScope.stars(l: Lights, p: Pulse, color: Color, most: Float) {
  for (i in l.x.indices) {
    val glow = 0.35f + 0.65f * (0.5f + 0.5f * sin(p.time * (0.6f + l.s[i]) + l.t[i]))
    drawCircle(color, (0.5f + 1.1f * l.s[i] * l.s[i]) * density, Offset(l.x[i] * size.width, l.y[i] * size.height), alpha = most * glow)
  }
}

/** A turning ball of stars that bursts outward with the voice. */
private class GalaxyScene : Scene(VoiceLook.Galaxy) {
  private val n = 760
  private val px = FloatArray(n); private val py = FloatArray(n); private val pz = FloatArray(n)
  private val far = Lights(130, 3)
  private val layers = 6
  private val spots = Array(layers) { FloatArray(n * 2) }; private val count = IntArray(layers)
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

  init {
    for (i in 0 until n) {
      val y = 1 - 2f * (i + 0.5f) / n; val r = sqrt(1 - y * y); val a = i * 2.3999632f
      px[i] = cos(a) * r; py[i] = y; pz[i] = sin(a) * r
    }
  }

  override fun DrawScope.ground(p: Pulse) {
    val wide = size.width
    drawCircle(Brush.radialGradient(listOf(look.second.copy(alpha = 0.16f), Color.Transparent), Offset(wide * 0.1f, size.height * 0.22f), wide * 0.9f), wide * 0.9f, Offset(wide * 0.1f, size.height * 0.22f))
    drawCircle(Brush.radialGradient(listOf(look.third.copy(alpha = 0.12f), Color.Transparent), Offset(wide, size.height * 0.5f), wide * 0.8f), wide * 0.8f, Offset(wide, size.height * 0.5f))
    stars(far, p, look.on, 0.75f)
  }

  override fun DrawScope.orb(p: Pulse, r: Float) {
    val dot = r / 128f
    halo(lerp(look.second, look.glow, p.open), r * (1.35f + 0.35f * p.loud), 0.30f + 0.25f * p.loud)
    count.fill(0)
    val t = p.time; val ca = cos(t * 0.35f); val sa = sin(t * 0.35f); val cb = 0.921f; val sb = 0.389f
    for (i in 0 until n) {
      val x0 = px[i]; val y0 = py[i]; val z0 = pz[i]
      val wave = sin(x0 * 4f + t * 1.7f) * sin(y0 * 5f - t * 1.3f) + 0.5f * sin(z0 * 7f + t * 2.3f)
      val d = 0.90f + 0.03f * wave + p.loud * (0.08f + 0.20f * wave)
      val x1 = x0 * ca + z0 * sa; val z1 = z0 * ca - x0 * sa
      val y2 = y0 * cb - z1 * sb; val z2 = y0 * sb + z1 * cb
      val near = 1f / (1.55f - 0.45f * z2) * 1.45f
      val k = ((z2 + 1f) / 2f * layers).toInt().coerceIn(0, layers - 1); val at = count[k]
      spots[k][at] = center.x + x1 * d * near * r * 0.92f; spots[k][at + 1] = center.y + y2 * d * near * r * 0.92f; count[k] = at + 2
    }
    drawIntoCanvas { c ->
      for (k in 0 until layers) {
        val q = k / (layers - 1f)
        paint.color = lerp(lerp(look.second, look.third, 0.25f), lerp(look.on, look.glow, 0.35f + 0.65f * p.open), q).copy(alpha = 0.22f + 0.78f * q).toArgb()
        paint.strokeWidth = (1.1f + 2.0f * q + 1.2f * q * p.loud) * dot
        c.nativeCanvas.drawPoints(spots[k], 0, count[k], paint)
      }
    }
    // Keeps the sign readable in front of the stars.
    drawCircle(Brush.radialGradient(0f to look.core.copy(alpha = 0.95f), 0.6f to look.core.copy(alpha = 0.8f), 1f to Color.Transparent, center = center, radius = r * 0.5f), r * 0.5f)
  }
}

/** Curtains of light over a night sky, and a moon that rings with the voice. */
private class AuroraScene : Scene(VoiceLook.Aurora) {
  private val sky = Lights(90, 11)
  private val rays = listOf(look.glow, look.second, look.third).map { Brush.verticalGradient(0f to Color.Transparent, 0.42f to it.copy(alpha = 0.5f), 0.62f to it, 0.8f to it.copy(alpha = 0.35f), 1f to Color.Transparent) }
  private val ridge = Path()

  override fun DrawScope.ground(p: Pulse) {
    stars(sky, p, look.on, 0.6f)
    val n = 80; val step = size.width / n
    for (c in 0..2) {
      val t = p.time * (0.32f + 0.07f * c) + c * 2.1f
      for (i in 0..n) {
        val u = i / n.toFloat()
        val foot = size.height * (0.30f + 0.10f * c + 0.055f * sin(u * 5f + t) + 0.03f * sin(u * 11f - t * 1.6f))
        val high = size.height * (0.20f + 0.07f * sin(u * 7f + t * 1.3f + c) + 0.10f * p.loud)
        val light = (0.5f + 0.5f * sin(u * 23f + t * 2.6f) * sin(u * 9f - t)) * (0.24f + 0.34f * p.loud)
        withTransform({ translate(i * step - step / 2, foot - high) }) { drawRect(rays[c], size = Size(step * 1.7f, high), alpha = light, blendMode = BlendMode.Plus) }
      }
    }
    ridge.rewind(); ridge.moveTo(0f, size.height)
    for (i in 0..40) { val u = i / 40f; ridge.lineTo(u * size.width, size.height * (0.93f - 0.035f * abs(sin(u * 6.3f + 1f)) - 0.02f * abs(sin(u * 17f)))) }
    ridge.lineTo(size.width, size.height); ridge.close()
    drawPath(ridge, look.top)
  }

  override fun DrawScope.orb(p: Pulse, r: Float) {
    val dot = r / 128f
    halo(look.glow, r * (1.3f + 0.4f * p.loud), 0.35f + 0.35f * p.loud)
    for (i in 0..2) {
      val go = (p.time * 0.45f + i / 3f) % 1f
      drawCircle(lerp(look.glow, look.second, i / 2f), r * (0.62f + go * (0.35f + 0.4f * p.loud)), alpha = (1f - go) * (0.25f + 0.65f * p.loud), style = Stroke((1.5f + 3f * p.loud) * dot))
    }
    val moon = r * (0.60f + 0.06f * p.loud + 0.015f * sin(p.time * 2f))
    drawCircle(Brush.radialGradient(listOf(Color.White, look.core, lerp(look.core, look.glow, 0.45f + 0.35f * p.open)), Offset(center.x - moon * 0.3f, center.y - moon * 0.35f), moon * 1.7f), moon)
  }
}

/** A glass ball in deep water: the voice raises the waves in it. */
private class OceanScene : Scene(VoiceLook.Ocean) {
  private val drift = Lights(60, 5)
  private val bubbles = Lights(14, 8)
  private val water = Path(); private val ball = Path(); private val shaft = Path()

  override fun DrawScope.ground(p: Pulse) {
    for (i in 0..4) {
      val sway = sin(p.time * 0.25f + i * 1.7f); val x = size.width * (0.08f + 0.22f * i + 0.05f * sway); val w = size.width * (0.05f + 0.03f * (i % 3))
      shaft.rewind(); shaft.moveTo(x, 0f); shaft.lineTo(x + w, 0f); shaft.lineTo(x + w * 3.4f + size.width * 0.12f * sway, size.height * 0.75f); shaft.lineTo(x - w * 1.4f + size.width * 0.12f * sway, size.height * 0.75f); shaft.close()
      drawPath(shaft, Brush.verticalGradient(0f to look.third.copy(alpha = 0.13f + 0.05f * sway), 1f to Color.Transparent, endY = size.height * 0.75f))
    }
    for (i in drift.x.indices) {
      val y = ((drift.y[i] - p.time * (0.008f + 0.02f * drift.s[i])) % 1f + 1f) % 1f
      drawCircle(look.glow, (0.8f + 1.8f * drift.s[i]) * density, Offset((drift.x[i] + 0.02f * sin(p.time * 0.5f + drift.t[i])) * size.width, y * size.height), alpha = 0.15f + 0.4f * (0.5f + 0.5f * sin(p.time + drift.t[i])))
    }
  }

  override fun DrawScope.orb(p: Pulse, r: Float) {
    val dot = r / 128f
    val big = r * (0.84f + 0.08f * p.loud)
    halo(look.glow, r * (1.35f + 0.3f * p.loud), 0.28f + 0.35f * p.loud)
    ball.rewind(); ball.addOval(Rect(center, big))
    drawCircle(look.core, big, alpha = 0.72f)
    clipPath(ball) {
      for (k in 0..2) {
        val level = center.y + big * (0.34f - 0.14f * k - 0.42f * p.loud - 0.16f * p.open); val high = big * (0.05f + 0.17f * p.loud)
        water.rewind(); water.moveTo(center.x - big, center.y + big)
        for (i in 0..44) {
          val u = i / 44f
          water.lineTo(center.x - big + 2 * big * u, level + high * (sin(u * 7f + p.time * (1.9f + 0.4f * k) + k * 2f) + 0.4f * sin(u * 15f - p.time * 2.7f)))
        }
        water.lineTo(center.x + big, center.y + big); water.close()
        // Front water last and darkest, so that the white sign stays readable on it.
        drawPath(water, Brush.verticalGradient(listOf(lerp(look.glow, look.second, 0.35f + 0.3f * k), look.core), level - high, center.y + big), alpha = 0.55f)
      }
      for (i in bubbles.x.indices) {
        val go = (p.time * (0.12f + 0.25f * bubbles.s[i]) + bubbles.t[i]) % 1f
        drawCircle(look.third, (1.5f + 3.5f * bubbles.s[i]) * dot, Offset(center.x + big * (bubbles.x[i] * 1.5f - 0.75f) + 4 * dot * sin(go * 12f + bubbles.t[i]), center.y + big * (1f - 1.5f * go)), alpha = (1f - go) * 0.6f, style = Stroke(1.2f * dot))
      }
    }
    drawCircle(Brush.linearGradient(listOf(look.third, look.glow.copy(alpha = 0.25f), look.third.copy(alpha = 0.6f)), Offset(center.x - big, center.y - big), Offset(center.x + big, center.y + big)), big, style = Stroke(2.2f * dot))
    drawArc(look.third, 205f, 42f, false, Offset(center.x - big * 0.86f, center.y - big * 0.86f), Size(big * 1.72f, big * 1.72f), alpha = 0.75f, style = Stroke(4f * dot, cap = androidx.compose.ui.graphics.StrokeCap.Round))
  }
}

/** A drop of molten rock; sparks rise from below. */
private class LavaScene : Scene(VoiceLook.Lava) {
  private val sparks = Lights(46, 21)
  private val skin = Path()

  override fun DrawScope.ground(p: Pulse) {
    drawRect(Brush.verticalGradient(0.6f to Color.Transparent, 1f to look.second.copy(alpha = 0.30f + 0.25f * p.loud)))
    for (i in sparks.x.indices) {
      val go = (p.time * (0.05f + 0.09f * sparks.s[i]) + sparks.y[i]) % 1f
      drawCircle(lerp(look.glow, look.second, go), (0.8f + 2f * sparks.s[i]) * density, Offset((sparks.x[i] + 0.04f * sin(go * 9f + sparks.t[i])) * size.width, size.height * (1.02f - go)), alpha = (1f - go) * (0.4f + 0.5f * p.loud))
    }
  }

  override fun DrawScope.orb(p: Pulse, r: Float) {
    val dot = r / 128f
    val t = p.time; val wild = 0.045f + 0.16f * p.loud
    halo(look.second, r * (1.4f + 0.35f * p.loud), 0.55f + 0.25f * p.loud)
    fun layer(big: Float, k: Float, colors: List<Color>) {
      ring(skin, 140) { a -> r * big * (1f + wild * (sin(3 * a + t * 1.1f + k) + 0.7f * sin(2 * a - t * 1.6f + 2 * k) + 0.45f * sin(5 * a + t * 2.1f - k))) }
      drawPath(skin, Brush.radialGradient(colors, center, r * big * 1.25f))
    }
    layer(0.86f, 0f, listOf(look.second, look.third, look.third.copy(alpha = 0.75f)))
    layer(0.74f, 1.7f, listOf(look.glow, look.second, look.third))
    layer(0.60f, 3.1f, listOf(lerp(look.core, Color.White, 0.35f + 0.4f * p.open), look.core, look.second))
  }
}

/** One brush circle on paper, made of many hairs; the voice shakes the hand. */
private class InkScene : Scene(VoiceLook.Ink) {
  private val hair = Path()
  private val grain = Lights(150, 33)
  private val hairs = 16

  override fun DrawScope.ground(p: Pulse) {
    for (i in grain.x.indices) drawCircle(look.third, (0.4f + 0.6f * grain.s[i]) * density, Offset(grain.x[i] * size.width, grain.y[i] * size.height), alpha = 0.22f)
  }

  override fun DrawScope.orb(p: Pulse, r: Float) {
    val dot = r / 128f
    val t = p.time
    for (h in 0 until hairs) {
      val u = h / (hairs - 1f); val own = sin(h * 12.9f) * 0.5f
      ring(hair, 120) { a ->
        val hand = sin(2 * a + t * 0.7f + u * 1.4f) + 0.6f * sin(3 * a - t * 1.1f + u * 2.2f)
        val voice = sin(9 * a + t * 3.1f + u * 3f) + 0.6f * sin(14 * a - t * 4.3f + own)
        r * (0.70f + 0.20f * u * (0.55f + 0.45f * sin(a + t * 0.35f)) + 0.018f * hand + p.loud * (0.045f * voice + 0.07f * u))
      }
      drawPath(hair, look.glow, alpha = 0.30f + 0.4f * abs(own) + 0.15f * p.loud, style = Stroke((0.8f + 1.7f * abs(sin(h * 7.7f))) * dot))
    }
    val sun = r * (0.46f + 0.05f * p.loud + 0.03f * p.open)
    drawCircle(look.core, sun)
    drawCircle(look.core, sun + 3 * dot, alpha = 0.35f, style = Stroke(1.2f * dot))
  }
}
