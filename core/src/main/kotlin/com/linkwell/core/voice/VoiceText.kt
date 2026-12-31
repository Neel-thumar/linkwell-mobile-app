package com.linkwell.core.voice

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import com.linkwell.core.hub.HubJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** What voice mode sends along with a message and reads aloud (spec: _context/voice-mode.md). */
object VoiceText {
  /** Envelope `via` of a message that was spoken. */
  const val VOICE = "voice"
  /** Without a `say`, at most about this much of a message is read aloud. */
  const val MAX_SPOKEN = 320
  /** A `say` longer than this is cut: it is meant to be a sentence or two. */
  const val MAX_SAY = 1000
  const val REST = "The rest is on the screen."

  /** The stored form (`raw` of a TEXT message) of the two envelope fields; null when there is neither. */
  fun meta(via: String?, say: String?): String? {
    val spoken = say?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_SAY)
    if (via != VOICE && spoken == null) return null
    return HubJson.encodeToString(JsonObject.serializer(), buildJsonObject { if (via == VOICE) put("via", VOICE); spoken?.let { put("say", it) } })
  }

  fun via(m: ChatMessage): String? = field(m, "via")

  private fun field(m: ChatMessage, name: String): String? {
    if (m.content != Content.TEXT) return null
    val o = runCatching { HubJson.parseToJsonElement(m.raw ?: return null) as? JsonObject }.getOrNull() ?: return null
    return (o[name] as? JsonPrimitive)?.contentOrNull
  }

  /** [chosen]: the sender wrote these words for reading aloud (`say`). Otherwise they are the start of the message, tidied up. */
  data class Spoken(val text: String, val chosen: Boolean)

  /** What to read aloud for a message from the other side; null: nothing (running jobs, photos, notes, commands). */
  fun spoken(m: ChatMessage): Spoken? {
    if (m.mine || m.hidden || m.deleted) return null
    val say = when (m.content) {
      Content.TEXT -> field(m, "say")
      Content.CONTROL -> (ControlCodec.parseRaw(m.raw) as? Control.Card)?.say
      else -> return null
    }?.trim()?.takeIf { it.isNotEmpty() }
    if (say != null) return Spoken(plain(say.take(MAX_SAY)), true).takeIf { it.text.isNotEmpty() }
    val body = if (m.content == Content.TEXT) m.body else when (val c = ControlCodec.parseRaw(m.raw)) {
      is Control.Reply -> c.text.takeIf { c.status != "running" }
      is Control.Confirm -> c.text
      is Control.Card -> c.text
      else -> null
    }
    return body?.let(::shortened)?.takeIf { it.isNotEmpty() }?.let { Spoken(it, false) }
  }

  private val CODE_BLOCK = Regex("```.*?(```|$)", RegexOption.DOT_MATCHES_ALL)
  private val LINK = Regex("\\[([^\\]]*)]\\([^)]*\\)")
  private val URL = Regex("https?://\\S+")
  private val LINE_START = Regex("^\\s*(#{1,6}\\s+|>\\s?|[-*+•]\\s+)", RegexOption.MULTILINE)
  private val TABLE_LINE = Regex("^\\s*\\|.*$", RegexOption.MULTILINE)
  private val MARKS = Regex("\\*\\*|__|~~|`|(?<![\\p{L}\\p{N}])[*_]|[*_](?![\\p{L}\\p{N}])")
  private val PICTURES = Regex("[\\p{So}\\p{Cs}\\x{FE0F}\\x{200D}]")

  /** Markdown, code, links and emoji are for the eyes: what is left can be read aloud. */
  fun plain(text: String): String = text
    .replace(CODE_BLOCK, "\n").replace(TABLE_LINE, "").replace(LINK, "$1").replace(URL, "a link")
    .replace(LINE_START, "").replace(MARKS, "").replace(PICTURES, "")
    .lines().map { it.trim() }.filter { it.isNotEmpty() }
    // The end of a line is a pause, also without a full stop.
    .joinToString(" ") { if (it.last() in ".!?:;,…।") it else "$it." }
    .replace(Regex("\\s+"), " ").trim()

  /** "hi" or "gu" when most letters of [text] are of that script, else null: the offline voices speak English only. */
  fun language(text: String): String? {
    val letters = text.count { it.isLetter() }
    return when {
      text.count { it in '\u0900'..'\u097f' && it.isLetter() } * 2 > letters -> "hi"
      text.count { it in '\u0a80'..'\u0aff' && it.isLetter() } * 2 > letters -> "gu"
      else -> null
    }
  }

  /** The first sentences of [text], and a word that there is more. */
  private fun shortened(text: String): String {
    val all = plain(text)
    if (all.isEmpty() || all.length <= MAX_SPOKEN) return all
    val out = StringBuilder()
    for (s in sentences(all)) {
      if (out.isNotEmpty() && out.length + s.length > MAX_SPOKEN) break
      out.append(if (out.isEmpty()) s else " $s")
    }
    val start = if (out.length <= MAX_SPOKEN) out.toString() else out.take(MAX_SPOKEN).toString().substringBeforeLast(' ') + "."
    return "$start $REST"
  }

  // Hindi and Gujarati have no capital letters and may end a sentence with a danda.
  private val ENDS = Regex("(?<=[.!?…।])\\s+(?=[\\p{Lu}\\p{Lo}\\p{N}\"'“(])")
  private const val LONGEST = 220
  /** Shorter pieces join their neighbour: "Yes." alone sounds chopped. */
  private const val SHORTEST = 12

  /** [text] in pieces that are spoken one after the other: the first can sound while the next is being made. */
  fun sentences(text: String): List<String> {
    val out = ArrayList<String>()
    for (part in text.trim().split(ENDS).flatMap(::pieces)) {
      if (part.isBlank()) continue
      val last = out.lastOrNull()
      if (last != null && (last.length < SHORTEST || isAbbreviation(last))) out[out.lastIndex] = "$last $part" else out += part
    }
    return out
  }

  private fun isAbbreviation(s: String) = s.substringAfterLast(' ').lowercase() in setOf("mr.", "mrs.", "ms.", "dr.", "vs.", "no.", "st.")

  /** A very long sentence is cut at a comma, else at a space. */
  private fun pieces(s: String): List<String> {
    val out = ArrayList<String>()
    var rest = s
    while (rest.length > LONGEST) {
      val head = rest.take(LONGEST)
      val at = head.lastIndexOfAny(charArrayOf(',', ';', ':')).takeIf { it > LONGEST / 3 }?.plus(1) ?: head.lastIndexOf(' ').takeIf { it > 0 } ?: LONGEST
      out += rest.take(at).trim(); rest = rest.drop(at).trim()
    }
    return out + rest
  }
}
