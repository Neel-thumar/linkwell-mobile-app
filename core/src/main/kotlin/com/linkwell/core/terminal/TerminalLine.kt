package com.linkwell.core.terminal

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.KeyboardInteractiveCallback
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshClientConfig
import org.connectbot.sshlib.SshSession
import org.connectbot.sshlib.SshSigning
import org.connectbot.sshlib.transport.TransportFactory

/** Where a paired computer is found, and how it proves who it is. */
data class Computer(val url: String, val token: String, /** "SHA256:…" of its host key, from its own QR code. */ val fingerprint: String)

sealed class TerminalProblem(message: String, cause: Throwable? = null) : Exception(message, cause) {
  /** Off, asleep or without internet. */
  class NotReachable(cause: Throwable?) : TerminalProblem("The computer did not answer", cause)
  /** Someone else answers in its place, or it was set up again. Never offer to go on. */
  class OtherComputer : TerminalProblem("The computer's key is not the one from pairing")
  /** The computer has removed this phone. */
  class NotTrusted : TerminalProblem("The computer does not know this phone")
  class Broken(message: String, cause: Throwable? = null) : TerminalProblem(message, cause)
}

/** One terminal on the computer. */
@Serializable
data class TerminalInfo(
  val id: String,
  /** Given by the user. */ val name: String = "",
  /** The program in front: "bash", "vim". */ val running: String = "",
  val folder: String = "",
  val started: Long = 0,
  /** A phone shows it right now. */ val watched: Boolean = false,
  /** Its size now; 0 from a computer that does not say. */ val cols: Int = 0,
  val rows: Int = 0,
  /** Started in a window of the computer. */ val computer: Boolean = false,
  /** A window of the computer shows it right now. */ val open: Boolean = false,
)

/** The size of a terminal in characters. */
data class TerminalSize(val cols: Int, val rows: Int)

/** One connection to a computer; [open] shows a shell on it. */
class TerminalLine private constructor(private val ssh: SshClient) {
  /**
   * Opens the shell called [id], or returns to it when it still runs: then its last output comes first. [cols] and [rows]
   * are this phone's screen; with [follow] a running shell keeps the size the others gave it.
   */
  suspend fun open(id: String, cols: Int, rows: Int, follow: Boolean = false): TerminalShell {
    val s = ssh.openSession() ?: throw TerminalProblem.Broken("No session")
    if (!s.requestEnv(SESSION, id)) { s.close(); throw TerminalProblem.Broken("The computer opened no terminal") }
    val sized = s.requestEnv(SIZE, if (follow) "follow" else "fit") // an older computer says no
    if (!s.requestPty("xterm-256color", cols, rows) || !s.requestShell()) {
      s.close()
      throw TerminalProblem.Broken("The computer opened no terminal")
    }
    return TerminalShell(s, sized)
  }

  /** All terminals that run on the computer, oldest first. */
  suspend fun list(): List<TerminalInfo> = ask("terminals")

  /** Ends the terminal and the program in front in it. Returns what still runs. */
  suspend fun kill(id: String): List<TerminalInfo> = ask("kill $id")

  /** An empty [name] takes the name away. */
  suspend fun rename(id: String, name: String): List<TerminalInfo> = ask("rename $id $name")

  private suspend fun ask(words: String): List<TerminalInfo> {
    val s = ssh.openSession() ?: throw TerminalProblem.Broken("No session")
    try {
      if (!s.requestExec(words)) throw TerminalProblem.Broken("The computer needs a newer linkwell")
      val out = java.io.ByteArrayOutputStream()
      for (b in s.stdout) out.write(b)
      return json.decodeFromString(out.toString(Charsets.UTF_8.name()))
    } catch (e: kotlinx.serialization.SerializationException) {
      throw TerminalProblem.Broken("No list of terminals", e)
    } finally { s.close() }
  }

  suspend fun close() = ssh.disconnect()

  companion object {
    private val json = Json { ignoreUnknownKeys = true }
    private const val SESSION = "LINKWELL_SESSION"
    private const val SIZE = "LINKWELL_SIZE"
    // Bounds what is still under way after Ctrl+C, and still fills a slow line.
    private const val WINDOW = 256 * 1024

    suspend fun connect(http: OkHttpClient, computer: Computer, key: PhoneKey): TerminalLine {
      val ssh = SshClient(SshClientConfig {
        host = "computer"
        transportFactory = TransportFactory { RelayTransport.open(http, computer.url, computer.token) }
        hostKeyVerifier = object : HostKeyVerifier {
          override suspend fun verify(key: PublicKey) = KeyFingerprint.sha256(key.encoded).trimEnd('=') == computer.fingerprint
        }
        sessionWindowSize = WINDOW
        autoDisconnectOnLastChannelClose = false
        obscureKeystrokeTimingIntervalMs = 0 // would hold keys back; the relay learns when keys are typed, not which
        handshakeTimeoutMs = 90_000 // the computer may have to wake up first
      })
      var done = false
      try {
        when (val r = ssh.connect()) {
          is ConnectResult.Success -> Unit
          is ConnectResult.HostKeyRejected -> throw TerminalProblem.OtherComputer()
          is ConnectResult.TransportError -> throw TerminalProblem.NotReachable(r.cause)
          is ConnectResult.ProtocolError -> throw TerminalProblem.NotReachable(r.cause)
          is ConnectResult.AlgorithmMismatch -> throw TerminalProblem.Broken(r.message)
        }
        when (val r = ssh.authenticate("linkwell", KeyOnly(key))) {
          is AuthResult.Success -> Unit
          is AuthResult.Failure -> throw TerminalProblem.NotTrusted()
          is AuthResult.Error -> throw TerminalProblem.Broken(r.message, r.cause)
        }
        done = true
        return TerminalLine(ssh)
      } finally {
        if (!done) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { ssh.disconnect() }
      }
    }
  }
}

/** A shell on the computer, as long as this phone looks at it. */
class TerminalShell internal constructor(private val s: SshSession, /** The computer says the terminal's size. */ val sized: Boolean) {
  /** What the terminal shows, in order. Ends when the shell or the line ends. */
  val output: ReceiveChannel<ByteArray> get() = s.stdout
  suspend fun write(bytes: ByteArray) = s.write(bytes)
  suspend fun resize(cols: Int, rows: Int) { s.resizeTerminal(cols, rows, 0, 0) }
  /** Take the size the others give the terminal, until the next [resize]. Only when [sized]. */
  suspend fun follow() { s.resizeTerminal(0, 0, 0, 0) }
  /** The terminal's size: at once and after each change. Collect it when [sized], or the computer's lines pile up. */
  val sizes: Flow<TerminalSize> = flow {
    var rest = ""
    for (bytes in s.stderr) {
      val lines = (rest + bytes.decodeToString()).split('\n')
      rest = lines.last()
      for (line in lines.dropLast(1)) sizeOf(line)?.let { emit(it) }
    }
  }
  /** After [output] ended: the shell's exit code, or null when only the line broke and the shell still runs. */
  suspend fun exitCode(): Int? = (s.exitInfo.await() as? SessionExit.Status)?.code?.toInt()
  fun close() = s.close()
}

private fun sizeOf(line: String): TerminalSize? {
  val w = line.split(' ')
  if (w.size != 3 || w[0] != "size") return null
  return TerminalSize(w[1].toIntOrNull()?.takeIf { it in 1..1000 } ?: return null, w[2].toIntOrNull()?.takeIf { it in 1..1000 } ?: return null)
}

private class KeyOnly(private val key: PhoneKey) : AuthHandler {
  override suspend fun onPublicKeysNeeded() = listOf(AuthPublicKey(KEY_TYPE, key.sshBlob()))
  override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray) = SshSigning.encodeEcdsaSignature(KEY_TYPE, this.key.sign(dataToSign))
  override suspend fun onKeyboardInteractivePrompt(name: String, instruction: String, prompts: List<KeyboardInteractiveCallback.Prompt>): List<String>? = null
  override suspend fun onPasswordNeeded(): String? = null
}
