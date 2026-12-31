package com.linkwell.app.voice

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.voice.VoiceText
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTest {
  private fun msg(cursor: Long?, body: String, mine: Boolean = false, say: String? = null) =
    ChatMessage("m$cursor", "s$cursor", "c", cursor, "d", "PC", mine, body, createdAt = "", raw = VoiceText.meta(null, say))
  private fun card(cursor: Long, text: String, say: String? = null) = ChatMessage(
    "m$cursor", "s$cursor", "c", cursor, "d", "PC", false, text, Content.CONTROL, createdAt = "",
    raw = """{"k":"card","d":{"id":"1","text":"$text"${say?.let { ",\"say\":\"$it\"" }.orEmpty()}}}""",
  )
  private fun Turns.words(vararg m: ChatMessage) = news(m.toList()).map { it.second }

  @Test fun `only answers after the start are read, each one once`() {
    val t = Turns()
    assertEquals(emptyList<String>(), t.words(msg(1, "old")))
    t.startAfter(5)
    val list = arrayOf(msg(5, "old"), msg(6, "question", mine = true), msg(7, "one"), msg(8, "two"), msg(null, "waits", mine = true))
    assertEquals(listOf("one.", "two."), t.words(*list)); assertEquals(emptyList<String>(), t.words(*list))
    assertEquals(listOf("three."), t.words(*list, msg(9, "three")))
  }

  @Test fun `a card that changes speaks again only with new words of its own`() {
    val t = Turns().apply { startAfter(0) }
    assertEquals(listOf("Working."), t.words(card(1, "Working")))
    assertEquals(emptyList<String>(), t.words(card(1, "Working 50%")))
    assertEquals(listOf("Deploy finished."), t.words(card(1, "Done", "Deploy finished.")))
    assertEquals(emptyList<String>(), t.words(card(1, "Done, 3 files", "Deploy finished.")))
  }

  @Test fun `times name only the steps that happened`() {
    assertNull(Times().words())
    assertEquals("Understood 0.4 s · Sent 0.6 s · Answer 5.2 s · Voice 0.5 s", Times(1000, 1400, 2000, 7200, 7700).words()?.replace('\u00a0', ' '))
    assertEquals("Answer 2.0 s", Times(0, 1000, 0, 3000, 0).words()?.replace('\u00a0', ' '))
  }

  private fun archive(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { bytes ->
    TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { tar ->
      for ((name, text) in files) { tar.putArchiveEntry(TarArchiveEntry(name, true).apply { size = text.length.toLong() }); tar.write(text.toByteArray()); tar.closeArchiveEntry() }
    }
  }.toByteArray()

  @Test fun `unpacking leaves out the top folder and never leaves the folder`() {
    val dir = Files.createTempDirectory("voice").toFile()
    try {
      val to = File(dir, "pack")
      VoiceFiles.unpack(ByteArrayInputStream(archive("top/tokens.txt" to "abc", "top/data/en" to "x")), to)
      assertEquals("abc", File(to, "tokens.txt").readText()); assertEquals("x", File(to, "data/en").readText())
      assertThrows(IOException::class.java) { VoiceFiles.unpack(ByteArrayInputStream(archive("top/../../evil" to "x")), to) }
      assertFalse(File(dir, "evil").exists())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun `voices have their own ids and an unknown one is the phone's`() {
    assertEquals(Voice.entries.size, Voice.entries.map { it.id }.toSet().size)
    assertEquals(Voice.Phone, Voice.of("gone")); assertEquals(Voice.Phone, Voice.of(null)); assertEquals(Voice.John, Voice.of("john"))
    assertTrue(VoicePack.entries.all { it.sha256.length == 64 })
  }

  @Test fun `English of the phone's country, and problems in words`() {
    assertEquals("en-IN", Ear.englishFor(Locale.forLanguageTag("gu-IN"))); assertEquals("en-US", Ear.englishFor(Locale.GERMANY))
    assertEquals(EarProblem.Nothing, Ear.problem(7)); assertEquals(EarProblem.Offline, Ear.problem(2)); assertEquals(EarProblem.Language, Ear.problem(13)); assertEquals(EarProblem.Other, Ear.problem(8))
  }

  @Test fun `only the fast cores are used`() {
    assertEquals(2, fastCores(List(6) { 2_000_000L } + List(2) { 2_400_000L })); assertEquals(4, fastCores(List(2) { 1L } + List(6) { 2L }))
    assertEquals(2, fastCores(List(8) { null })); assertEquals(2, fastCores(List(4) { 5L })); assertEquals(2, fastCores(emptyList()))
  }

  @Test fun `loudness stays between 0 and 1`() {
    assertEquals(0f, loudness(FloatArray(10), 0, 10)); assertEquals(1f, loudness(FloatArray(10) { 1f }, 0, 10)); assertEquals(0f, loudness(FloatArray(0), 0, 0))
  }

  @Test fun `languages share their files, and removing one keeps what another needs`() {
    val dir = Files.createTempDirectory("ear").toFile()
    try {
      EarPack.entries.filter { it != EarPack.Gujarati }.forEach { File(dir, it.file).writeText("x") }
      val f = EarFiles(dir)
      assertTrue(f.ready(Hearing.English)); assertTrue(f.ready(Hearing.Phone)); assertFalse(f.ready(Hearing.All)); assertEquals(EarPack.Gujarati.bytes, f.missing(Hearing.All))
      f.remove(Hearing.English)
      assertEquals(PackState.Missing, f.state.value[Hearing.English]); assertTrue(f.ready(Hearing.Hindi))
      f.remove(Hearing.Hindi)
      assertEquals(emptyList<String>(), dir.list()!!.toList()); assertEquals(PackState.Ready, f.state.value[Hearing.Phone])
      assertEquals(Hearing.Phone, Hearing.of("gone")); assertTrue(EarPack.entries.all { it.sha256.length == 64 })
    } finally {
      dir.deleteRecursively()
    }
  }
}
