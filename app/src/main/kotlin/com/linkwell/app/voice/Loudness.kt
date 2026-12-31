package com.linkwell.app.voice

import kotlin.math.sqrt

/** Loudness of speech as 0..1 for the picture; ordinary speech reaches about the middle. */
internal fun loudness(samples: FloatArray, from: Int, count: Int): Float {
  if (count <= 0) return 0f
  var sum = 0.0
  for (i in from until from + count) sum += samples[i] * samples[i].toDouble()
  return (sqrt(sum / count) * 5).toFloat().coerceIn(0f, 1f)
}

/** How many threads to use, from the highest speed of each core: those above the slowest kind, 2 to 4. */
internal fun fastCores(speeds: List<Long?>): Int {
  val known = speeds.filterNotNull()
  return known.count { it > (known.minOrNull() ?: 0) }.coerceIn(2, 4)
}
