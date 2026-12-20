# app/calls
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Android half of voice calls: WebRTC audio, ringing and audio routing, the foreground service.
Connects to: [app note](../../../../../../_CONTEXT.md), [core/calls](../../../../../../../../core/src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md), topic [calls](../../../../../../../../_context/calls.md). UI: [CallOverlay](../ui/calls/CallOverlay.kt).
Verified: 2026-12-20

## Files
### [WebRtcLink.kt](./WebRtcLink.kt)
- Does: `PeerLink` over `io.getstream:stream-webrtc-android`: audio track, data channel `ctl` for hang-up, STUN from the hub. ICE candidates travel as `{"m","i","c"}` JSON, SDP as is.
- Careful: remote ICE is queued until the remote description is set. `close()` waits 400 ms so the hang-up message leaves. Needs RECORD_AUDIO granted before it is created.
### [CallController.kt](./CallController.kt)
- Does: collects the session's `engine.incomingCall` into `session.calls`; reacts to `CallState`: ringtone + vibration (incoming), ringback tone (outgoing), `MODE_IN_COMMUNICATION` + audio focus + speaker switch, starts/stops [CallService](./CallService.kt). Created in `LinkWellApp`.
### [CallService.kt](./CallService.kt)
- Does: foreground service (type microphone) with the "Call in progress" notification, only while a call is on.
