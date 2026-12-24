package com.linkwell.core.terminal

import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.connectbot.sshlib.transport.Transport
import org.connectbot.sshlib.transport.TransportException

/** The byte stream to the computer, through the relay. What goes through it is SSH: the relay reads nothing. */
internal class RelayTransport private constructor(private val ws: WebSocket, private val frames: Channel<ByteString>) : Transport {
  private val rest = Buffer()
  @Volatile private var closed = false

  // SSH's own window bounds what can wait in [frames], so nothing piles up while the screen is busy.
  override suspend fun read(count: Int): ByteArray {
    while (rest.size < count) rest.write(frames.receiveCatching().let { it.getOrNull() ?: throw TransportException("Line ended", it.exceptionOrNull()) })
    return rest.readByteArray(count.toLong())
  }

  override suspend fun write(data: ByteArray) {
    if (!ws.send(data.toByteString())) throw TransportException("Line ended")
  }

  override suspend fun close() { closed = true; ws.close(1000, null); frames.close() }

  override val isConnected: Boolean get() = !closed && !frames.isClosedForReceive

  companion object {
    /** Waits as long as the relay does for the computer to wake up. Cancelling gives up. */
    suspend fun open(client: OkHttpClient, url: String, token: String): RelayTransport = suspendCancellableCoroutine { cont ->
      val http = client.newBuilder().pingInterval(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
      val frames = Channel<ByteString>(Channel.UNLIMITED)
      val ws = http.newWebSocket(Request.Builder().url(url).header("Authorization", "Bearer $token").build(), object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = cont.resume(RelayTransport(webSocket, frames)) { _, _, _ -> webSocket.cancel() }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) { frames.trySend(bytes) }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { frames.close(RelayClosed(code)); webSocket.close(1000, null) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          val e = TransportException(response?.let { "Relay said ${it.code}" } ?: "Line ended", t)
          frames.close(e)
          if (cont.isActive) cont.resumeWithException(e)
        }
      })
      cont.invokeOnCancellation { ws.cancel() }
    }
  }
}

/** The relay ended the line. 4404: the computer did not come. */
internal class RelayClosed(val code: Int) : Exception("Relay closed: $code")
