package com.linkwell.app.data

import com.linkwell.core.links.QrLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * A friend's chat code that waits for its answer, for at most [KEEP_MS]: a newcomer may leave the app to fetch
 * a sign-up link. It opens the chat, so it is stored like a chat key and never logged.
 */
class HeldChatCode(private val secure: SecureStore, private val now: () -> Long = System::currentTimeMillis) {
  private class Held(val link: QrLink.Join, val since: Long)
  @Volatile private var stored: Held? = null

  /** The code of an earlier run. One that cannot be decrypted right now stays for the next start. */
  fun load(): QrLink.Join? {
    val text = secure.get(NAME) ?: return null
    val held = parse(text)
    if (held == null || left(held.since) <= 0) { save(null); return null }
    stored = held
    return held.link
  }

  fun save(link: QrLink.Join?) {
    if (link == null) {
      secure.putAll(mapOf(NAME to null))
      stored = null
    } else if (link != stored?.link) {
      val held = Held(link, now())
      secure.putAll(mapOf(NAME to listOf(held.since, if (link.direct) 1 else 0, link.inviteToken, link.key.orEmpty(), link.server.orEmpty()).joinToString("\n")))
      stored = held
    }
  }

  /** Saves every change of [code] and empties it when its time is up. [code] already has what [load] gave. */
  suspend fun keep(code: MutableStateFlow<QrLink.Join?>) {
    var before = stored?.link
    code.collectLatest { link ->
      // Nothing to write at the start: an entry that could not be read must stay.
      if (link != before) runCatching { save(link) }
      before = link
      val since = stored?.takeIf { it.link == link }?.since ?: return@collectLatest
      delay(left(since))
      code.compareAndSet(link, null)
    }
  }

  /** Nothing is left when the clock says it was scanned in the future: its age is unknown then. */
  private fun left(since: Long): Long = (now() - since).let { age -> if (age < -DAY_MS) 0 else KEEP_MS - age }

  private fun parse(text: String): Held? {
    val p = text.split('\n')
    if (p.size != 5 || p[2].isEmpty()) return null
    return Held(QrLink.Join(p[4].ifEmpty { null }, p[2], p[3].ifEmpty { null }, p[1] == "1"), p[0].toLongOrNull() ?: return null)
  }

  companion object {
    private const val NAME = "heldcode"
    private const val DAY_MS = 24 * 3_600_000L
    const val KEEP_MS = 7 * DAY_MS
  }
}
