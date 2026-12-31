package com.linkwell.core.voice

import com.linkwell.core.hub.HubJson
import kotlinx.serialization.Serializable

/** What TinyASR heard: a finished piece is a JSON list of words with their times. */
object Heard {
  @Serializable private data class Word(val text: String, val start: Float = 0f, val end: Float = 0f, val join: Boolean = false)

  /** [end]: seconds from the start of the recording. */
  data class Piece(val text: String, val end: Float)

  fun piece(json: String): Piece {
    val words = runCatching { HubJson.decodeFromString<List<Word>>(json) }.getOrDefault(emptyList())
    // join: written without a space before it.
    return Piece(words.fold("") { all, w -> if (all.isEmpty() || w.join) all + w.text else "$all ${w.text}" }.trim(), words.lastOrNull()?.end ?: 0f)
  }
}
