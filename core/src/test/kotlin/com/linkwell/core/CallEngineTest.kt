package com.linkwell.core

import com.linkwell.core.calls.CallEnd
import com.linkwell.core.calls.CallEngine
import com.linkwell.core.calls.CallState
import com.linkwell.core.calls.PeerEvents
import com.linkwell.core.calls.PeerLink
import com.linkwell.core.chat.CallLine
import com.linkwell.core.chat.CallResult
import com.linkwell.core.hub.CallApi
import com.linkwell.core.hub.CallDto
import com.linkwell.core.hub.CallPeerDto
import com.linkwell.core.hub.CallSignalDto
import com.linkwell.core.hub.CallSignalsResponse
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.IncomingCallDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hub stand-in: the test pushes the other side's signals and call status. */
private class FakeCallApi : CallApi {
  val log = mutableListOf<String>()
  val sent = mutableListOf<Pair<String, String>>()
  var startError: HubException? = null
  var status = "ringing"
  var reason: String? = null
  private val pending = ArrayDeque<CallSignalDto>()
  private var seq = 0
  private fun view(role: String = "caller") = CallDto("c1", "ch1", status, reason, role, CallPeerDto("d2", "Bob"))

  fun push(type: String, data: String) { pending += CallSignalDto(++seq, type, data) }

  var lastVideo = false
  override suspend fun startCall(channelId: String, video: Boolean): CallDto { log += "start"; lastVideo = video; startError?.let { throw it }; return view() }
  var looks = 0
  override suspend fun call(callId: String): CallDto { looks++; return view("callee") }
  override suspend fun acceptCall(callId: String): CallDto { log += "accept"; status = "accepted"; return view("callee") }
  override suspend fun endCall(callId: String): CallDto { log += "end"; status = "ended"; return view() }
  override suspend fun callConnected(callId: String): CallDto { log += "connected"; return view() }
  override suspend fun sendCallSignal(callId: String, type: String, data: String) { sent += type to data }
  override suspend fun callSignals(callId: String, after: Int, waitSeconds: Int): CallSignalsResponse {
    log += "poll"
    // Like the hub: held until a signal arrives, the call changes, or the wait runs out.
    val startStatus = status
    var waited = 0L
    while (pending.isEmpty() && status == startStatus && status != "ended" && waited < waitSeconds * 1000L) { delay(100); waited += 100 }
    val out = pending.filter { it.seq > after }.also { pending.clear() }
    return CallSignalsResponse(view(), out, out.lastOrNull()?.seq ?: after)
  }
}

private class FakeLink : PeerLink {
  lateinit var events: PeerEvents
  val remoteIce = mutableListOf<String>()
  var answerApplied: String? = null
  var hungUp = false
  var closed = false
  var mutedNow = false
  var video = false
  var camera = true
  var mayFilm: Boolean? = null
  var flips = 0
  override suspend fun createOffer() = "OFFER"
  override suspend fun acceptOffer(offer: String) = "ANSWER($offer)"
  override suspend fun applyAnswer(answer: String) { answerApplied = answer }
  override suspend fun addRemoteIce(candidate: String) { remoteIce += candidate }
  override fun setMuted(muted: Boolean) { mutedNow = muted }
  override fun setCameraOn(on: Boolean) { camera = on }
  override fun switchCamera() { flips++ }
  override fun sendHangup() { hungUp = true }
  override fun close() { closed = true }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CallEngineTest {
  private fun TestScope.engine(api: FakeCallApi, link: FakeLink) =
    CallEngine(api, { _, video, camera, events -> link.also { it.events = events; it.video = video; it.mayFilm = camera } }, { listOf("stun:x") }, { 90_000 }, backgroundScope, { testScheduler.currentTime })

  private val incoming = IncomingCallDto("c1", "ch1", CallPeerDto("d2", "Bob"), 30)

  @Test fun `outgoing call goes through offer, answer, ice, connected, then polling stops`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    assertEquals(CallState.Outgoing("ch1", "Bob"), e.state.value)
    assertEquals("OFFER", api.sent.single { it.first == "offer" }.second)

    link.events.onLocalIce("ice-mine"); runCurrent()
    assertTrue("ice" to "ice-mine" in api.sent)

    api.status = "accepted"; api.push("answer", "ANS"); api.push("ice", "ice-theirs"); advanceTimeBy(200); runCurrent()
    assertEquals(CallState.Connecting("ch1", "Bob"), e.state.value)
    assertEquals("ANS", link.answerApplied)
    assertEquals(listOf("ice-theirs"), link.remoteIce)

    link.events.onConnected(); runCurrent()
    assertTrue(e.state.value is CallState.Connected)
    assertTrue("connected" in api.log)
    val polls = api.log.count { it == "poll" }
    advanceTimeBy(120_000); runCurrent()
    assertEquals("nothing is polled after the call connected", polls, api.log.count { it == "poll" })
  }

  @Test fun `hanging up while connected goes over the link, not the hub`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    api.status = "accepted"; link.events.onConnected(); runCurrent()
    e.hangUp(); runCurrent()
    assertTrue(link.hungUp); assertTrue(link.closed)
    assertFalse("end" in api.log)
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `cancelling while ringing ends the call on the hub`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    e.hangUp(); runCurrent()
    assertTrue("end" in api.log)
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `the other person declines`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    api.status = "ended"; api.reason = "declined"; advanceTimeBy(1_000); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.DECLINED), e.state.value)
    assertTrue(link.closed)
    advanceTimeBy(3_000); runCurrent()
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `offline and busy are told apart`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    api.startError = HubException.Conflict("offline")
    e.start("ch1", "Bob"); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.OFFLINE), e.state.value)
    advanceTimeBy(3_000); runCurrent()
    api.startError = HubException.Conflict("busy")
    e.start("ch1", "Bob"); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.BUSY), e.state.value)
  }

  @Test fun `connection that never forms fails after the set-up time`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    api.status = "accepted"
    advanceTimeBy(91_000); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.FAILED), e.state.value)
  }

  @Test fun `link failure after audio flowed is a lost connection`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    link.events.onConnected(); runCurrent()
    link.events.onFailed(); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.CONNECTION_LOST), e.state.value)
  }

  @Test fun `remote hang-up over the link ends the call`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    link.events.onConnected(); runCurrent()
    link.events.onRemoteHangup(); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.HUNG_UP), e.state.value)
  }

  @Test fun `incoming call accepted answers the offer`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.onIncoming(incoming)
    assertEquals(CallState.Incoming(incoming), e.state.value)
    e.accept(); runCurrent()
    assertTrue("accept" in api.log)
    assertEquals(CallState.Connecting("ch1", "Bob"), e.state.value)
    api.push("offer", "OFF"); api.push("ice", "i1"); advanceTimeBy(200); runCurrent()
    assertEquals("ANSWER(OFF)", api.sent.single { it.first == "answer" }.second)
    assertEquals(listOf("i1"), link.remoteIce)
    link.events.onConnected(); runCurrent()
    assertTrue(e.state.value is CallState.Connected)
  }

  @Test fun `incoming call declined tells the hub and is not rung again`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.onIncoming(incoming); e.decline(); runCurrent()
    assertTrue("end" in api.log)
    assertEquals(CallState.Idle, e.state.value)
    e.onIncoming(incoming) // a changes answer that was already in flight
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `ring that stops by itself clears the incoming screen`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.onIncoming(incoming)
    e.onIncoming(null)
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `muting reaches the link`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    e.setMuted(true)
    assertTrue(link.mutedNow); assertTrue(e.muted.value)
  }

  @Test fun `video call asks the hub for video and builds a video link`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob", video = true); runCurrent()
    assertTrue(api.lastVideo); assertTrue(link.video)
    assertEquals(CallState.Outgoing("ch1", "Bob", video = true), e.state.value)
    e.setCameraOn(false); e.switchCamera()
    assertFalse(link.camera); assertEquals(1, link.flips); assertFalse(e.cameraOn.value)
    link.events.onRemoteCamera(false)
    assertFalse(e.remoteCameraOn.value)
    link.events.onConnected(); runCurrent()
    assertEquals(true, (e.state.value as CallState.Connected).video)
  }

  @Test fun `incoming video call answers with a video link`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.onIncoming(incoming.copy(media = "video"))
    assertTrue((e.state.value as CallState.Incoming).call.video)
    e.accept(); runCurrent()
    assertTrue(link.video)
    assertEquals(CallState.Connecting("ch1", "Bob", video = true), e.state.value)
  }

  @Test fun `audio call keeps an audio-only link`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    assertFalse(api.lastVideo); assertFalse(link.video)
  }

  @Test fun `camera turned off before the link exists reaches the link`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.onIncoming(incoming.copy(media = "video"))
    e.accept(); e.setCameraOn(false); runCurrent()
    assertFalse(link.camera)
  }

  @Test fun `failed set-up tells the hub so the other phone stops waiting`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.start("ch1", "Bob"); runCurrent()
    link.events.onFailed(); runCurrent()
    assertTrue("end" in api.log)
    assertEquals(CallEnd.FAILED, (e.state.value as CallState.Ended).why)
  }

  // ---- the line each call leaves in the chat ----

  private fun TestScope.logged(api: FakeCallApi, link: FakeLink, lines: MutableList<CallLine>) = CallEngine(
    api, { _, video, camera, events -> link.also { it.events = events; it.video = video; it.mayFilm = camera } }, { emptyList() }, { 90_000 }, backgroundScope,
    { testScheduler.currentTime }, onFinished = { chat, line -> assertEquals("ch1", chat); lines += line },
  )

  @Test fun `each finished call is reported once, with how it went`() = runTest {
    val lines = mutableListOf<CallLine>()
    // Answered, 65 seconds, I hang up.
    var api = FakeCallApi(); var link = FakeLink(); var e = logged(api, link, lines)
    e.start("ch1", "Bob", video = true); runCurrent(); link.events.onConnected(); runCurrent()
    advanceTimeBy(65_000); e.hangUp(); runCurrent()
    assertEquals(CallLine(true, true, CallResult.ANSWERED, 65), lines.single()); assertEquals("You called · 1:05", lines.single().text)
    // Nobody answers.
    lines.clear(); api = FakeCallApi(); e = logged(api, FakeLink(), lines)
    e.start("ch1", "Bob"); runCurrent(); api.reason = "missed"; api.status = "ended"; advanceTimeBy(1_000)
    assertEquals(CallResult.NO_ANSWER, lines.single().result)
    // I give up.
    lines.clear(); e = logged(FakeCallApi(), FakeLink(), lines)
    e.start("ch1", "Bob"); runCurrent(); e.hangUp(); runCurrent()
    assertEquals(CallResult.CANCELLED, lines.single().result)
    // Not there.
    lines.clear(); api = FakeCallApi().apply { startError = HubException.Conflict("offline") }; e = logged(api, FakeLink(), lines)
    e.start("ch1", "Bob"); runCurrent()
    assertEquals(CallResult.OFFLINE, lines.single().result)
  }

  @Test fun `incoming calls are missed or declined, once`() = runTest {
    val lines = mutableListOf<CallLine>()
    var e = logged(FakeCallApi(), FakeLink(), lines)
    e.onIncoming(incoming); runCurrent(); e.onIncoming(null); advanceTimeBy(60_000)
    assertEquals(listOf(CallLine(false, false, CallResult.MISSED)), lines)
    lines.clear(); e = logged(FakeCallApi(), FakeLink(), lines)
    e.onIncoming(incoming); runCurrent(); e.decline(); e.onIncoming(null); advanceTimeBy(60_000)
    assertEquals(listOf(CallLine(false, false, CallResult.DECLINED)), lines)
  }

  @Test fun `an incoming call keeps this phone's name for the chat from ringing to the end`() = runTest {
    val api = FakeCallApi(); val link = FakeLink(); val e = engine(api, link)
    e.onIncoming(incoming, "Mum")
    assertEquals("Mum", (e.state.value as CallState.Incoming).peerName)
    e.accept(); assertEquals("Mum", (e.state.value as CallState.Connecting).peerName)
    runCurrent(); link.events.onConnected(); runCurrent()
    assertEquals("Mum", (e.state.value as CallState.Connected).peerName)
    link.events.onRemoteHangup(); runCurrent()
    assertEquals("Mum", (e.state.value as CallState.Ended).peerName)
  }

  @Test fun `an incoming call from an unknown chat keeps the caller's name`() = runTest {
    val e = engine(FakeCallApi(), FakeLink())
    e.onIncoming(incoming, null)
    assertEquals("Bob", (e.state.value as CallState.Incoming).peerName)
  }

  // ---- calls reported by a push ----

  @Test fun `the silent start of the hub connection does not end a pushed call`() = runTest {
    val e = engine(FakeCallApi(), FakeLink())
    e.onIncoming(incoming, "Mum", pushed = true)
    e.onIncoming(null); runCurrent()
    assertTrue(e.state.value is CallState.Incoming)
    // Once the connection knows the call, its silence counts.
    e.onIncoming(incoming, "Mum"); e.onIncoming(null)
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `one call reported by push and hub rings once and is missed once`() = runTest {
    val lines = mutableListOf<CallLine>()
    val e = logged(FakeCallApi(), FakeLink(), lines); val seen = mutableListOf<CallState>()
    backgroundScope.launch { e.state.collect { seen += it } }; runCurrent()
    e.onIncoming(incoming, pushed = true); runCurrent(); e.onIncoming(incoming); e.onIncoming(incoming, pushed = true); runCurrent()
    e.onRingEnded("c1"); runCurrent(); e.onIncoming(null); e.onIncoming(incoming, pushed = true); e.onIncoming(incoming); advanceTimeBy(60_000)
    assertEquals(listOf(CallState.Idle, CallState.Incoming(incoming), CallState.Idle), seen)
    assertEquals(listOf(CallLine(false, false, CallResult.MISSED)), lines)
  }

  @Test fun `a pushed call that is already over stops at once`() = runTest {
    val api = FakeCallApi().apply { status = "ended"; reason = "missed" }; val e = engine(api, FakeLink())
    val missed = mutableListOf<String>(); backgroundScope.launch { e.missedCalls.collect { missed += it.id } }; runCurrent()
    e.onIncoming(incoming, pushed = true); runCurrent()
    assertEquals(CallState.Idle, e.state.value); assertEquals(1, api.looks); assertEquals(listOf("c1"), missed)
  }

  @Test fun `an end that overtakes its call keeps the phone quiet`() = runTest {
    val e = engine(FakeCallApi(), FakeLink())
    e.onRingEnded("c1"); e.onIncoming(incoming, pushed = true)
    assertEquals(CallState.Idle, e.state.value)
  }

  @Test fun `the end of another call changes nothing`() = runTest {
    val e = engine(FakeCallApi(), FakeLink())
    e.onIncoming(incoming, pushed = true); e.onRingEnded("other")
    assertTrue(e.state.value is CallState.Incoming)
    e.accept(); e.onRingEnded("c1"); runCurrent()
    assertTrue("an answered call goes on", e.state.value is CallState.Connecting)
  }

  @Test fun `answering a pushed call that ended meanwhile says so`() = runTest {
    val api = object : CallApi by FakeCallApi() { override suspend fun acceptCall(callId: String): CallDto = throw HubException.Conflict("ended") }
    val e = CallEngine(api, { _, _, _, _ -> FakeLink() }, { emptyList() }, { 90_000 }, backgroundScope, { testScheduler.currentTime })
    e.onIncoming(incoming, pushed = true); e.accept(); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.MISSED), e.state.value)
  }

  @Test fun `the caller waits as long as the hub lets a woken phone ring`() = runTest {
    val api = FakeCallApi(); val e = engine(api, FakeLink())
    e.start("ch1", "Bob"); runCurrent()
    advanceTimeBy(44_000); runCurrent()
    assertEquals(CallState.Outgoing("ch1", "Bob"), e.state.value)
    api.status = "ended"; api.reason = "missed"; advanceTimeBy(1_000); runCurrent()
    assertEquals(CallState.Ended("ch1", "Bob", CallEnd.MISSED), e.state.value)
  }

  private fun TestScope.withComputer(api: FakeCallApi, link: FakeLink, asked: MutableList<Pair<String, String>>) = CallEngine(
    api, { _, video, camera, events -> link.also { it.events = events; it.video = video; it.mayFilm = camera } }, { emptyList() }, { 90_000 }, backgroundScope,
    { testScheduler.currentTime }, isComputer = { chat, peer -> asked += chat to peer.deviceId; peer.deviceId == "d2" },
  )

  @Test fun `a video call with a computer never uses my camera, whoever calls`() = runTest {
    for (iCall in listOf(true, false)) {
      val api = FakeCallApi(); val link = FakeLink(); val asked = mutableListOf<Pair<String, String>>(); val e = withComputer(api, link, asked)
      if (iCall) e.start("ch1", "PC", video = true) else { e.onIncoming(incoming.copy(media = "video")); assertEquals(null, e.computer.value); e.accept() }
      runCurrent()
      assertEquals(listOf("ch1" to "d2"), asked)
      assertTrue(link.video)
      assertEquals(false, link.mayFilm)
      assertFalse(e.cameraOn.value)
      assertEquals(true, e.computer.value)
      e.hangUp(); runCurrent()
    }
  }

  @Test fun `a person in the same chat still gets my camera`() = runTest {
    val link = FakeLink(); val e = withComputer(FakeCallApi(), link, mutableListOf())
    e.onIncoming(incoming.copy(media = "video", from = CallPeerDto("d9", "Priya"))); e.accept(); runCurrent()
    assertEquals(true, link.mayFilm)
    assertTrue(e.cameraOn.value)
    assertEquals(false, e.computer.value)
  }
}
