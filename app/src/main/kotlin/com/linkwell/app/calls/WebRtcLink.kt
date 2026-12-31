package com.linkwell.app.calls

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import com.linkwell.core.calls.PeerEvents
import com.linkwell.core.calls.PeerLink
import com.linkwell.core.calls.PeerLinkFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Makes [WebRtcLink]s; the WebRTC factory and the shared GL context are created once, on the
 * first call. [current] is the link of the call on now, so the call screen can draw its video.
 */
class WebRtcLinkFactory(context: Context) : PeerLinkFactory {
  private val app = context.applicationContext
  /** GL context shared by the camera, the codecs and the on-screen renderers. */
  val egl: EglBase by lazy { EglBase.create() }
  private val factory: PeerConnectionFactory by lazy {
    PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
    PeerConnectionFactory.builder()
      .setAudioDeviceModule(JavaAudioDeviceModule.builder(app).setUseHardwareAcousticEchoCanceler(true).setUseHardwareNoiseSuppressor(true).createAudioDeviceModule())
      .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
      .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
      .createPeerConnectionFactory()
  }

  private val _current = MutableStateFlow<WebRtcLink?>(null)
  val current: StateFlow<WebRtcLink?> = _current.asStateFlow()

  override fun create(stunServers: List<String>, video: Boolean, camera: Boolean, events: PeerEvents): PeerLink {
    // Mobile data (metered): a smaller picture uses much less data; peer to peer, so it is the user's data.
    val metered = app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false
    return WebRtcLink(app, factory, if (video) egl else null, camera, stunServers, events, lowRes = metered) { done -> _current.compareAndSet(done, null) }
      .also { _current.value = it }
  }
}

/**
 * WebRTC connection for one call: audio always, video when [egl] is given (my camera only with [camera]). A data
 * channel "ctl" carries the hang-up ("bye") and camera on/off ("cam:1"/"cam:0"), so nothing
 * stays open on the hub. STUN only, no TURN: strict networks fail and the call says so.
 * Set-up strings: SDP as is; an ICE candidate as a small JSON object (only our app reads it).
 */
class WebRtcLink(
  private val context: Context,
  private val factory: PeerConnectionFactory,
  private val egl: EglBase?,
  /** False: only watch. No camera track at all, so the offer or answer says that video goes one way. */
  camera: Boolean,
  stunServers: List<String>,
  private val events: PeerEvents,
  private val lowRes: Boolean,
  private val onClosed: (WebRtcLink) -> Unit,
) : PeerLink {
  private val main = Handler(Looper.getMainLooper())
  /** Camera start/stop block: never on the main thread. */
  private val cameraThread = Executors.newSingleThreadExecutor()
  private val remoteIceQueue = mutableListOf<IceCandidate>()
  private var remoteSet = false
  private var reportedConnected = false
  private var reportedFailed = false
  private var channel: DataChannel? = null
  @Volatile private var closed = false
  @Volatile private var cameraWanted = camera
  private var capturing = false

  val video: Boolean get() = egl != null
  val eglContext: EglBase.Context? get() = egl?.eglBaseContext

  private val _localVideo = MutableStateFlow<VideoTrack?>(null)
  val localVideo: StateFlow<VideoTrack?> = _localVideo.asStateFlow()
  private val _remoteVideo = MutableStateFlow<VideoTrack?>(null)
  val remoteVideo: StateFlow<VideoTrack?> = _remoteVideo.asStateFlow()
  private val _frontCamera = MutableStateFlow(true)
  /** The self view is mirrored only for the front camera. */
  val frontCamera: StateFlow<Boolean> = _frontCamera.asStateFlow()

  private val source = factory.createAudioSource(MediaConstraints().apply {
    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
  })
  private val track: AudioTrack = factory.createAudioTrack("lw-audio", source)

  private var capturer: CameraVideoCapturer? = null
  private var textureHelper: SurfaceTextureHelper? = null
  private var videoSource: VideoSource? = null
  private var videoTrack: VideoTrack? = null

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
      override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) {
        (r.track() as? VideoTrack)?.let { _remoteVideo.value = it }
      }
      override fun onSignalingChange(s: PeerConnection.SignalingState) {}
      override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
      override fun onIceConnectionReceivingChange(b: Boolean) {}
      override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
      override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
      override fun onAddStream(s: MediaStream) {}
      override fun onRemoveStream(s: MediaStream) {}
      override fun onRenegotiationNeeded() {}
    },
  ) ?: error("WebRTC could not start")

  init {
    pc.addTrack(track, listOf("lw-stream"))
    // Without a track of mine, `OfferToReceiveVideo` puts a receive-only video line into my offer; an answer gets one from theirs.
    if (egl != null && camera) startVideo(egl)
  }

  /** Camera track is in the first offer even if the camera is later turned off, so on/off never needs a new offer. */
  private fun startVideo(egl: EglBase) {
    val cams = Camera2Enumerator(context)
    val name = cams.deviceNames.firstOrNull { cams.isFrontFacing(it) } ?: cams.deviceNames.firstOrNull()
    val vs = factory.createVideoSource(false)
    videoSource = vs
    val vt = factory.createVideoTrack("lw-video", vs)
    videoTrack = vt
    pc.addTrack(vt, listOf("lw-stream"))
    _localVideo.value = vt
    val allowed = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
      android.content.pm.PackageManager.PERMISSION_GRANTED
    // No camera or no permission: the call still sends audio and receives video.
    if (name == null || !allowed) { cameraWanted = false; vt.setEnabled(false); return }
    _frontCamera.value = cams.isFrontFacing(name)
    val helper = SurfaceTextureHelper.create("lw-camera", egl.eglBaseContext)
    textureHelper = helper
    val cap = cams.createCapturer(name, null)
    capturer = cap
    cap.initialize(helper, context, vs.capturerObserver)
    cameraThread.execute { startCapture() }
  }

  private fun startCapture() {
    val cap = capturer ?: return
    if (capturing || closed) return
    if (lowRes) cap.startCapture(640, 480, 24) else cap.startCapture(1280, 720, 30)
    capturing = true
  }

  private fun stopCapture() {
    if (!capturing) return
    runCatching { capturer?.stopCapture() }
    capturing = false
  }

  private fun fail() { if (!reportedFailed && !closed) { reportedFailed = true; events.onFailed() } }

  private fun attach(dc: DataChannel) {
    channel = dc
    dc.registerObserver(object : DataChannel.Observer {
      override fun onBufferedAmountChange(previous: Long) {}
      override fun onStateChange() {
        // Tell the other side where my camera stands as soon as the channel opens.
        if (dc.state() == DataChannel.State.OPEN && video) send(if (cameraWanted) CAM_ON else CAM_OFF)
      }
      override fun onMessage(b: DataChannel.Buffer) {
        val bytes = ByteArray(b.data.remaining()).also { b.data.get(it) }
        when (String(bytes)) {
          HANGUP -> events.onRemoteHangup()
          CAM_ON -> events.onRemoteCamera(true)
          CAM_OFF -> events.onRemoteCamera(false)
        }
      }
    })
  }

  private fun send(text: String) {
    runCatching { channel?.takeIf { it.state() == DataChannel.State.OPEN }?.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray()), false)) }
  }

  override suspend fun createOffer(): String {
    attach(pc.createDataChannel("ctl", DataChannel.Init()) ?: error("no data channel"))
    val offer = sdp { pc.createOffer(it, constraints()) }
    setLocal(offer)
    return offer.description
  }

  override suspend fun acceptOffer(offer: String): String {
    setRemote(SessionDescription(SessionDescription.Type.OFFER, offer))
    val answer = sdp { pc.createAnswer(it, constraints()) }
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

  override fun setCameraOn(on: Boolean) {
    if (!video || capturer == null) return
    cameraWanted = on
    videoTrack?.setEnabled(on)
    // Stopping the capture frees the camera (privacy dot off, other apps can use it).
    cameraThread.execute { if (on) startCapture() else stopCapture() }
    send(if (on) CAM_ON else CAM_OFF)
  }

  override fun switchCamera() {
    val cap = capturer ?: return
    cap.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
      override fun onCameraSwitchDone(front: Boolean) { _frontCamera.value = front }
      override fun onCameraSwitchError(error: String?) {}
    })
  }

  override fun sendHangup() = send(HANGUP)

  override fun close() {
    if (closed) return
    closed = true
    onClosed(this)
    // Leave a moment for the hang-up message to leave before tearing the connection down.
    main.postDelayed({
      cameraThread.execute {
        stopCapture()
        runCatching { capturer?.dispose() }
        main.post {
          runCatching { channel?.close(); channel?.dispose() }
          runCatching { pc.close(); pc.dispose() }
          runCatching { videoTrack?.dispose(); videoSource?.dispose(); textureHelper?.dispose() }
          runCatching { track.dispose(); source.dispose() }
          _localVideo.value = null
          _remoteVideo.value = null
        }
      }
      cameraThread.shutdown()
    }, 400)
  }

  private fun constraints() = MediaConstraints().apply {
    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (video) "true" else "false"))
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

  private companion object {
    const val HANGUP = "bye"
    const val CAM_ON = "cam:1"
    const val CAM_OFF = "cam:0"
  }
}
