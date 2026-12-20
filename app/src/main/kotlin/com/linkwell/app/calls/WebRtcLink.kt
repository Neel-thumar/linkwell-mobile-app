package com.linkwell.app.calls

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.linkwell.core.calls.PeerEvents
import com.linkwell.core.calls.PeerLink
import com.linkwell.core.calls.PeerLinkFactory
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Makes [WebRtcLink]s; the WebRTC factory is created once, on the first call. */
class WebRtcLinkFactory(context: Context) : PeerLinkFactory {
  private val app = context.applicationContext
  private val factory: PeerConnectionFactory by lazy {
    PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
    PeerConnectionFactory.builder()
      .setAudioDeviceModule(JavaAudioDeviceModule.builder(app).setUseHardwareAcousticEchoCanceler(true).setUseHardwareNoiseSuppressor(true).createAudioDeviceModule())
      .createPeerConnectionFactory()
  }

  override fun create(stunServers: List<String>, events: PeerEvents): PeerLink = WebRtcLink(factory, stunServers, events)
}

/**
 * Audio-only WebRTC connection (one data channel "ctl" carries the hang-up, so nothing
 * stays open on the hub). STUN only, no TURN: strict networks fail and the call says so.
 * Set-up strings: SDP as is; an ICE candidate as a small JSON object (only our app reads it).
 */
class WebRtcLink(
  private val factory: PeerConnectionFactory,
  stunServers: List<String>,
  private val events: PeerEvents,
) : PeerLink {
  private val main = Handler(Looper.getMainLooper())
  private val remoteIceQueue = mutableListOf<IceCandidate>()
  private var remoteSet = false
  private var reportedConnected = false
  private var reportedFailed = false
  private var channel: DataChannel? = null
  private var closed = false

  private val source = factory.createAudioSource(MediaConstraints().apply {
    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
  })
  private val track: AudioTrack = factory.createAudioTrack("lw-audio", source)

  private val pc: PeerConnection = factory.createPeerConnection(
    PeerConnection.RTCConfiguration(stunServers.map { PeerConnection.IceServer.builder(it).createIceServer() }).apply {
      sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
      continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    },
    object : PeerConnection.Observer {
      override fun onIceCandidate(c: IceCandidate) { events.onLocalIce(encode(c)) }
      override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {
        when (s) {
          PeerConnection.PeerConnectionState.CONNECTED -> if (!reportedConnected) { reportedConnected = true; events.onConnected() }
          PeerConnection.PeerConnectionState.FAILED -> fail()
          // A short drop heals by itself; a long one is a lost call.
          PeerConnection.PeerConnectionState.DISCONNECTED -> main.postDelayed({
            if (!closed && pc.connectionState() == PeerConnection.PeerConnectionState.DISCONNECTED) fail()
          }, 8_000)
          else -> Unit
        }
      }
      override fun onDataChannel(dc: DataChannel) { attach(dc) }
      override fun onSignalingChange(s: PeerConnection.SignalingState) {}
      override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
      override fun onIceConnectionReceivingChange(b: Boolean) {}
      override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
      override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
      override fun onAddStream(s: MediaStream) {}
      override fun onRemoveStream(s: MediaStream) {}
      override fun onRenegotiationNeeded() {}
      override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) {}
    },
  ) ?: error("WebRTC could not start")

  init {
    pc.addTrack(track, listOf("lw-stream"))
  }

  private fun fail() { if (!reportedFailed && !closed) { reportedFailed = true; events.onFailed() } }

  private fun attach(dc: DataChannel) {
    channel = dc
    dc.registerObserver(object : DataChannel.Observer {
      override fun onBufferedAmountChange(previous: Long) {}
      override fun onStateChange() {}
      override fun onMessage(b: DataChannel.Buffer) {
        val bytes = ByteArray(b.data.remaining()).also { b.data.get(it) }
        if (String(bytes) == HANGUP) events.onRemoteHangup()
      }
    })
  }

  override suspend fun createOffer(): String {
    attach(pc.createDataChannel("ctl", DataChannel.Init()) ?: error("no data channel"))
    val offer = sdp { pc.createOffer(it, audioOnly()) }
    setLocal(offer)
    return offer.description
  }

  override suspend fun acceptOffer(offer: String): String {
    setRemote(SessionDescription(SessionDescription.Type.OFFER, offer))
    val answer = sdp { pc.createAnswer(it, audioOnly()) }
    setLocal(answer)
    return answer.description
  }

  override suspend fun applyAnswer(answer: String) = setRemote(SessionDescription(SessionDescription.Type.ANSWER, answer))

  override suspend fun addRemoteIce(candidate: String) {
    val c = decode(candidate) ?: return
    // Candidates can arrive before the offer/answer is applied: hold them until then.
    if (remoteSet) pc.addIceCandidate(c) else remoteIceQueue += c
  }

  override fun setMuted(muted: Boolean) { track.setEnabled(!muted) }

  override fun sendHangup() {
    runCatching { channel?.send(DataChannel.Buffer(ByteBuffer.wrap(HANGUP.toByteArray()), false)) }
  }

  override fun close() {
    if (closed) return
    closed = true
    // Leave a moment for the hang-up message to leave before tearing the connection down.
    main.postDelayed({
      runCatching { channel?.close(); channel?.dispose() }
      runCatching { pc.close(); pc.dispose() }
      runCatching { track.dispose(); source.dispose() }
    }, 400)
  }

  private fun audioOnly() = MediaConstraints().apply {
    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
  }

  private suspend fun sdp(create: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { cont ->
    create(object : SdpObserver {
      override fun onCreateSuccess(d: SessionDescription) { cont.resume(d) }
      override fun onCreateFailure(e: String?) { cont.resumeWithException(IllegalStateException(e ?: "sdp")) }
      override fun onSetSuccess() {}
      override fun onSetFailure(e: String?) {}
    })
  }

  private suspend fun setLocal(d: SessionDescription) = setDescription { pc.setLocalDescription(it, d) }

  private suspend fun setRemote(d: SessionDescription) {
    setDescription { pc.setRemoteDescription(it, d) }
    remoteSet = true
    remoteIceQueue.forEach { pc.addIceCandidate(it) }
    remoteIceQueue.clear()
  }

  private suspend fun setDescription(set: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { cont ->
    set(object : SdpObserver {
      override fun onSetSuccess() { cont.resume(Unit) }
      override fun onSetFailure(e: String?) { cont.resumeWithException(IllegalStateException(e ?: "sdp")) }
      override fun onCreateSuccess(d: SessionDescription?) {}
      override fun onCreateFailure(e: String?) {}
    })
  }

  private fun encode(c: IceCandidate): String =
    JSONObject().put("m", c.sdpMid).put("i", c.sdpMLineIndex).put("c", c.sdp).toString()

  private fun decode(s: String): IceCandidate? = runCatching {
    val o = JSONObject(s)
    IceCandidate(o.optString("m"), o.getInt("i"), o.getString("c"))
  }.getOrNull()

  private companion object { const val HANGUP = "bye" }
}
