package com.linkwell.core.terminal

import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Against the real `linkwell` program and its dev relay. Runs only with LINKWELL_TERMINAL_BIN = the folder with both programs. */
class TerminalLineTest {
  private class SoftKey : PhoneKey {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    override val public = pair.public as ECPublicKey
    override fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(data); sign() }
  }

  private val http = OkHttpClient()
  private val key = SoftKey()
  private val running = mutableListOf<Process>()
  private lateinit var computer: Computer
  private lateinit var home: File

  private fun program(name: String, vararg args: String, env: Map<String, String> = emptyMap(), wait: Boolean = false): String {
    val p = ProcessBuilder(File(System.getenv("LINKWELL_TERMINAL_BIN"), name).path, *args).redirectErrorStream(true)
      .apply { environment().putAll(env + mapOf("LINKWELL_HOME" to home.path, "DEVRELAY_TOKEN" to "t", "SHELL" to "/bin/sh")) }
    if (!wait) { running += p.redirectOutput(File(home, "$name.log")).start(); return "" }
    return p.start().let { it.waitFor(10, TimeUnit.SECONDS); it.inputStream.bufferedReader().readText().trim() }
  }

  @Before fun start() {
    assumeTrue(System.getenv("LINKWELL_TERMINAL_BIN") != null)
    home = Files.createTempDirectory("linkwell").toFile()
    val port = ServerSocket(0).use { it.localPort }
    program("devrelay", "-addr", "127.0.0.1:$port")
    program("linkwell", "dev-setup", "http://127.0.0.1:$port", "t", key.sshLine(), wait = true)
    // The tests need no wake service.
    File(home, "config.json").run { writeText(readText().replace("https://ntfy.sh", "http://127.0.0.1:1")) }
    program("linkwell", "run")
    computer = Computer("http://127.0.0.1:$port/api/v1/terminal/connect/x", "t", program("linkwell", "fingerprint", wait = true))
  }

  @After fun stop() { running.asReversed().forEach { it.destroy(); it.waitFor(5, TimeUnit.SECONDS) }; if (::home.isInitialized) home.deleteRecursively() }

  private fun test(block: suspend () -> Unit) = runBlocking(Dispatchers.IO) { withTimeout(25_000) { block() } }

  private suspend fun TerminalShell.until(want: String): String {
    val seen = StringBuilder()
    var from = 0 // look only at what is new, or megabytes take forever
    while (seen.indexOf(want, from) < 0) { from = maxOf(0, seen.length - want.length); seen.append(String(output.receive())) }
    return seen.toString()
  }

  @Test fun `a real shell with size, Ctrl+C and exit code`() = test {
    val line = TerminalLine.connect(http, computer, key)
    val sh = line.open("a", 80, 24)
    sh.write("stty size; tty\n".toByteArray())
    assertTrue("24 80" in sh.until("/dev/pts/"))
    sh.resize(100, 40)
    sh.write("stty size\n".toByteArray())
    sh.until("40 100")
    sh.write("sleep 60\n".toByteArray()); delay(300); sh.write(byteArrayOf(3))
    sh.write("echo ok-${"$"}((2+3)); exit 4\n".toByteArray())
    sh.until("ok-5")
    for (rest in sh.output) Unit
    assertEquals(4, sh.exitCode())
    line.close()
  }

  @Test fun `the shell goes on without the phone`() = test {
    var line = TerminalLine.connect(http, computer, key)
    line.open("b", 80, 24).run { write("X=still; echo hi-${"$"}((1+1))\n".toByteArray()); until("hi-2") }
    line.close()
    line = TerminalLine.connect(http, computer, key)
    line.open("b", 80, 24).run { until("hi-2"); write("echo \$X-${"$"}((3+3))\n".toByteArray()); until("still-6") }
    line.close()
  }

  @Test fun `several terminals, named and killed`() = test {
    val line = TerminalLine.connect(http, computer, key)
    val one = line.open("one", 80, 24)
    val two = line.open("two", 80, 24)
    one.write("cd /tmp; echo a-${"$"}((1+1))\n".toByteArray()); one.until("a-2")
    two.write("echo b-${"$"}((1+2)); sleep 77\n".toByteArray()); two.until("b-3"); delay(300)
    line.list().let { l -> assertEquals(listOf("one", "two"), l.map { it.id }); assertEquals("/tmp", l[0].folder); assertEquals("sleep", l[1].running) }
    assertEquals("My build", line.rename("one", "My build")[0].name)
    assertEquals(listOf("one"), line.kill("two").map { it.id })
    for (rest in two.output) Unit
    one.write("echo c-${"$"}((2+2))\n".toByteArray()); one.until("c-4")
    line.close()
  }

  @Test fun `a window of the computer and the phone share a shell`() = test {
    // `script` gives the computer's command a terminal of its own, 120 wide.
    val window = ProcessBuilder("script", "-qfc", "stty cols 120 rows 33; exec '${System.getenv("LINKWELL_TERMINAL_BIN")}/linkwell' new --keep", "/dev/null")
      .apply { environment().putAll(mapOf("LINKWELL_HOME" to home.path, "SHELL" to "/bin/sh", "TERM" to "xterm")); environment().remove("LINKWELL_SESSION") }
      .redirectOutput(File(home, "window.log")).start()
    running += window
    val line = TerminalLine.connect(http, computer, key)
    var all = line.list()
    while (all.isEmpty()) { delay(100); all = line.list() }
    val t = all.single()
    assertTrue("$t", t.computer && t.open && t.cols == 120 && t.rows == 33)
    coroutineScope {
      val sh = line.open(t.id, 40, 70, follow = true)
      assertTrue(sh.sized)
      val sizes = Channel<TerminalSize>(Channel.UNLIMITED)
      val reading = launch { sh.sizes.collect { sizes.send(it) } }
      assertEquals(TerminalSize(120, 33), sizes.receive())
      sh.write("stty size\n".toByteArray()); sh.until("33 120") // typing while following changes nothing
      sh.resize(40, 70)
      assertEquals(TerminalSize(40, 70), sizes.receive())
      sh.follow()
      assertEquals(TerminalSize(120, 33), sizes.receive())
      window.outputStream.run { write("echo typed-on-${"$"}((1+1))-computer\n".toByteArray()); flush() }
      sh.until("typed-on-2-computer")
      reading.cancel()
    }
    line.close()
  }

  @Test fun `five megabytes arrive`() = test {
    val line = TerminalLine.connect(http, computer, key)
    val sh = line.open("c", 80, 24)
    val began = System.nanoTime()
    sh.write("head -c 5000000 /dev/zero | tr '\\0' x; echo; echo end-${"$"}((6+6))\n".toByteArray())
    assertTrue(sh.until("end-12").count { it == 'x' } >= 5_000_000)
    println("5 MB in ${(System.nanoTime() - began) / 1_000_000} ms")
    line.close()
  }

  @Test fun `another computer and an unknown phone are refused`() = test {
    assertTrue(runCatching { TerminalLine.connect(http, computer.copy(fingerprint = "SHA256:other"), key) }.exceptionOrNull() is TerminalProblem.OtherComputer)
    val e = runCatching { TerminalLine.connect(http, computer, SoftKey()) }.exceptionOrNull()
    assertTrue("$e", e is TerminalProblem.NotTrusted)
  }
}

class WakeTest {
  @Test fun `same text as the Go side`() = assertEquals("1700000000000.", wakeMessage("k".toByteArray(), 1_700_000_000_000).take(14)).also {
    assertEquals(14 + 43, wakeMessage("k".toByteArray(), 1_700_000_000_000).length)
  }
}
