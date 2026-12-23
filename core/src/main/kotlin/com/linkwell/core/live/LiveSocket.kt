package com.linkwell.core.live

import com.linkwell.core.hub.HubException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Why a live connection ended, or was never made. */
sealed interface LiveEnd {
  /** 4401, or 401 on connect: the hub says the token is dead. Ask over REST before believing it: a proxy can answer 401 too. */
  data object SignedOut : LiveEnd
  /** 1001: the hub restarts. */
  data object Restarting : LiveEnd
  /** 404 (or 403) on connect: this hub offers no live connection. */
  data object Off : LiveEnd
  /** 429 on connect: too many connections of this phone, or too many tries. */
  data class Busy(val retryAfterSeconds: Long) : LiveEnd
  /** 1008 (too slow, bad frames) or another close by the hub. */
  data class Closed(val code: Int) : LiveEnd
  /** The network went away, nobody answered, or something that is not the hub did. */
  data object Lost : LiveEnd
}

class LiveEnded(val why: LiveEnd, cause: Throwable? = null) : Exception("Live connection ended: $why", cause) {
  /**
   * For code that knows only the hub's REST failures. Never "signed out": only REST decides that. `requestSent` is
   * false (try again soon); unless the hub could not be reached at all, the cause reads as "no answer", not as a refusal.
   */
  fun asHubException(): HubException {
    if (why is LiveEnd.Busy) return HubException.RateLimited(why.retryAfterSeconds)
    val c = cause
    val unreachable = c is ConnectException || c is UnknownHostException || c is NoRouteToHostException || c is SSLException
    return HubException.Network(if (unreachable) c else InterruptedIOException(message).also { it.initCause(this) }, requestSent = false)
  }
}

/** One open connection. */
interface LiveSocket {
  /** Text frames in order. When the connection ends this throws [LiveEnded]. */
  val incoming: ReceiveChannel<String>
  /** False when the connection is ending; [incoming] then says why. */
  fun send(text: String): Boolean
  /** Says goodbye (1000) at once; does not wait. */
  fun close()
}

fun interface LiveConnector {
  /** Throws [LiveEnded], or [HubException.Unauthorized] without a token. Cancelling it gives up. */
  suspend fun open(): LiveSocket
}

/**
 * The connection on OkHttp. OkHttp answers the hub's pings but does not tell us about them, so it also sends its own:
 * without an answer for [pingSeconds] the connection counts as lost (noticed after at most twice that).
 */
class OkHttpLive(client: OkHttpClient, private val url: HttpUrl, private val token: () -> String?, pingSeconds: Long = 20) : LiveConnector {
  // No cookies, and no Origin header (OkHttp sends none): the hub refuses browsers here.
  private val http = client.newBuilder().cookieJar(CookieJar.NO_COOKIES).pingInterval(pingSeconds, TimeUnit.SECONDS).build()

  override suspend fun open(): LiveSocket = suspendCancellableCoroutine { cont ->
    val bearer = token()
    if (bearer == null) { cont.resumeWithException(HubException.Unauthorized("No device token")); return@suspendCancellableCoroutine }
    val frames = Channel<String>(Channel.UNLIMITED)
    val ws = http.newWebSocket(Request.Builder().url(url).header("Authorization", "Bearer $bearer").build(), object : WebSocketListener() {
      override fun onOpen(webSocket: WebSocket, response: Response) =
        cont.resume(Opened(webSocket, frames)) { _, _, _ -> webSocket.close(NORMAL, null) }

      override fun onMessage(webSocket: WebSocket, text: String) { frames.trySend(text) }

      override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        frames.close(LiveEnded(closed(code)))
        webSocket.close(NORMAL, null)
      }

      override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        val end = LiveEnded(if (response == null || cont.isCompleted) LiveEnd.Lost else refused(response), t)
        frames.close(end)
        if (cont.isActive) cont.resumeWithException(end)
      }
    })
    cont.invokeOnCancellation { ws.cancel() }
  }

  private class Opened(private val ws: WebSocket, override val incoming: ReceiveChannel<String>) : LiveSocket {
    override fun send(text: String) = ws.send(text)
    override fun close() { ws.close(NORMAL, null) }
  }

  private fun closed(code: Int): LiveEnd = when (code) {
    4401 -> LiveEnd.SignedOut
    1001 -> LiveEnd.Restarting
    else -> LiveEnd.Closed(code)
  }

  private fun refused(r: Response): LiveEnd = when (r.code) {
    401 -> LiveEnd.SignedOut
    403, 404 -> LiveEnd.Off
    429 -> LiveEnd.Busy(r.header("Retry-After")?.toLongOrNull() ?: 5)
    else -> LiveEnd.Lost // asleep, deploying, a Wi-Fi login page
  }

  private companion object { const val NORMAL = 1000 }
}

/** Nobody answered in time. */
internal fun noAnswer() = LiveEnded(LiveEnd.Lost, IOException("No answer"))
