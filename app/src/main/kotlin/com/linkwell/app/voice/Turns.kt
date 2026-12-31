package com.linkwell.app.voice

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.voice.VoiceText

/** Which of the chat's messages are read aloud, each one once. */
class Turns {
  /** Messages after this cursor are answers. Null until it is known where the chat stood when voice mode opened. */
  var after: Long? = null
    private set
  private val said = HashMap<String, String>()

  /** Older messages, also those that arrive late, stay silent. */
  fun startAfter(cursor: Long) { after = cursor }

  /**
   * What is new in [messages] (oldest first). A card that changes in place speaks again only when its sender wrote
   * other words for it (`say`): progress would otherwise be read out all the time.
   */
  fun news(messages: List<ChatMessage>): List<Pair<ChatMessage, String>> {
    val from = after ?: return emptyList()
    return messages.mapNotNull { m ->
      if ((m.cursor ?: return@mapNotNull null) <= from) return@mapNotNull null
      val s = VoiceText.spoken(m) ?: return@mapNotNull null
      val before = said[m.localId]
      if (before == s.text || (before != null && !s.chosen)) return@mapNotNull null
      said[m.localId] = s.text
      m to s.text
    }
  }
}

/** When each step of one answer happened (elapsed milliseconds), for "how long did it take?". */
data class Times(val silence: Long = 0, val understood: Long = 0, val sent: Long = 0, val answer: Long = 0, val sound: Long = 0) {
  /** "Understood 0.4 s · Sent 0.6 s · Answer 5.2 s · Voice 0.5 s"; only the steps that happened. A line breaks between steps, not inside one. */
  fun words(): String? {
    fun part(name: String, from: Long, to: Long) = if (from > 0 && to >= from) "$name ${"%.1f".format(java.util.Locale.ROOT, (to - from) / 1000.0)} s".replace(' ', '\u00a0') else null
    return listOfNotNull(part("Understood", silence, understood), part("Sent", understood, sent), part("Answer", if (sent > 0) sent else understood, answer), part("Voice", answer, sound))
      .takeIf { it.isNotEmpty() }?.joinToString(" · ")
  }
}
