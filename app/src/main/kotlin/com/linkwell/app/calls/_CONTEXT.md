# app/calls
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Android half of voice calls: WebRTC audio, ringing and audio routing, the foreground service.
Connects to: [app note](../../../../../../../_CONTEXT.md), [core/calls](../../../../../../../../core/src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md), topic [calls](../../../../../../../../_context/calls.md). UI: [CallOverlay](../ui/calls/CallOverlay.kt).
Verified: 2026-12-23

## Files
### [WebRtcLink.kt](./WebRtcLink.kt)
- Does: `PeerLink` over `io.getstream:stream-webrtc-android`: audio track, and for video a Camera2 capture track (front first, flip, on/off) plus the remote track; data channel `ctl` for hang-up (`bye`) and camera state (`cam:1`/`cam:0`). STUN from the hub. ICE candidates travel as `{"m","i","c"}` JSON, SDP as is. `WebRtcLinkFactory` holds the shared `EglBase` and `current` (the live link, read by the call screen for its video tracks).
- Careful: remote ICE is queued until the remote description is set. `close()` waits 400 ms so the hang-up message leaves. Needs RECORD_AUDIO granted before it is created; without CAMERA permission a video call sends no picture (receives still). Camera start/stop run on their own thread (they block).
### [CallController.kt](./CallController.kt)
- Does: pauses the camera when the app leaves the screen and resumes it on return (video calls); speaker on for video. Collects the session's `engine.incomingCall` into `session.calls`; reacts to `CallState`: ringtone + vibration (incoming), ringback tone (outgoing), `MODE_IN_COMMUNICATION` + audio focus + speaker switch, starts/stops [CallService](./CallService.kt). Created in `LinkWellApp`.
- `callerName`: an incoming call carries this phone's name for its chat (own name, else title; the caller's device name only when the chat is unknown or still waiting), so the call screen and the notification agree with outgoing calls. Tested in [CallerNameTest](../../../../../../test/kotlin/com/linkwell/app/calls/CallerNameTest.kt).
- Careful: reads the session off the main thread (its first read may wait) and keeps it in `session` for the lifecycle callbacks.
### [CallService.kt](./CallService.kt)
- Does: foreground service (type microphone) with the "Call in progress" notification, only while a call is on.
