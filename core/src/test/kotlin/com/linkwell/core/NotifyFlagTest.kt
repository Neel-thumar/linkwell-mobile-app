package com.linkwell.core

import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.FileMeta
import com.linkwell.core.chat.Me
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.crypto.Enc1Key
import kotlinx.coroutines.test.runTest
import com.linkwell.core.control.ControlCodec
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which of my messages may ring the other phones (hub feature `push-notify`). */
class NotifyFlagTest {
  private val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Friends", encrypted = true) }

  private suspend fun phone(caps: HubCapabilities): ChatEngine {
    val key = Enc1Key.generate()
    return ChatEngine(hub.device("dA"), FakeStore(), FakeKeys().apply { map["c1"] = key }, { Me("dA", "alice") }, { caps }, FakeMedia(), hub.transfer).also { it.refreshChats(); it.sync("c1") }
  }

  private suspend fun sent(caps: HubCapabilities): Map<String, Boolean?> {
    val e = phone(caps); val out = linkedMapOf<String, Boolean?>()
    suspend fun <T> doing(what: String, block: suspend () -> T): T { hub.notifies.clear(); return block().also { out[what] = hub.notifies.single() } }
    val text = doing("text") { e.send("c1", "hi") }
    doing("file") { e.sendFile("c1", ByteArray(20), FileMeta("image/jpeg", "a.jpg")) }
    doing("edit") { e.edit(text, "hello") }
    doing("reaction") { e.react(text, "👍") }
    doing("command") { e.sendControl("c1", "cmd", ControlCodec.cmdData("c1x", "status", null, 1000)) }
    doing("rename") { e.renameGroup("c1", "Trip") }
    doing("delete") { e.deleteForEveryone(text) }
    return out
  }

  @Test fun `only texts and files are worth a notification`() = runTest {
    assertEquals(
      mapOf<String, Boolean?>("text" to true, "file" to true, "edit" to null, "reaction" to null, "command" to null, "rename" to null, "delete" to null),
      sent(HubCapabilities(features = setOf("blobs", "push-notify"))),
    )
  }

  @Test fun `a text in a plain chat rings too`() = runTest {
    hub.channels += ChannelDto("p1", "chat", "Notes")
    val e = phone(HubCapabilities(features = setOf("blobs", "push-notify")))
    e.sync("p1"); hub.notifies.clear()
    e.send("p1", "hi")
    assertEquals(listOf<Boolean?>(true), hub.notifies.toList())
  }

  @Test fun `hubs that do not know the flag never see it`() = runTest {
    assertEquals(setOf(null), sent(HubCapabilities(features = setOf("blobs", "push"))).values.toSet())
  }

  @Test fun `a woken phone rings its full time before the caller gives up`() {
    assertEquals(90_000, HubCapabilities().copy(callSetupSeconds = 90, callPushedRingSeconds = 45).callSetupMs)
    assertEquals(115_000, HubCapabilities().copy(callSetupSeconds = 90, callPushedRingSeconds = 100).callSetupMs)
  }
}
