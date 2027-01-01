# app/calls
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Android half of voice calls: WebRTC audio, ringing and audio routing, the foreground service.
Connects to: [app note](../../../../../../../_CONTEXT.md), [core/calls](../../../../../../../../core/src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md), topic [calls](../../../../../../../../_context/calls.md). Pushes come from [app/push](../push/_CONTEXT.md). UI: [CallOverlay](../ui/calls/CallOverlay.kt).
Verified: 2026-12-24

## Files
### [WebRtcLink.kt](./WebRtcLink.kt)
- Does: `PeerLink` over `io.getstream:stream-webrtc-android`: audio track, and for video a Camera2 capture track (front first, flip, on/off) plus the remote track; data channel `ctl` for hang-up (`bye`) and camera state (`cam:1`/`cam:0`). STUN from the hub. ICE candidates travel as `{"m","i","c"}` JSON, SDP as is. `WebRtcLinkFactory` holds the shared `EglBase` and `current` (the live link, read by the call screen for its video tracks).
- `camera = false` (a computer on the other side): no camera track at all; `OfferToReceiveVideo` puts a receive-only video line into the offer.
- Careful: remote ICE is queued until the remote description is set. `close()` waits 400 ms so the hang-up message leaves. Needs RECORD_AUDIO granted before it is created; without CAMERA permission a video call sends no picture (receives still). Camera start/stop run on their own thread (they block).
### [CallController.kt](./CallController.kt)
- Does: pauses the camera when the app leaves the screen and resumes it on return (video calls); Collects the session's `engine.incomingCall` into `session.calls`; reacts to `CallState`: ringtone + vibration (incoming), ringback tone (outgoing), `MODE_IN_COMMUNICATION` + audio focus + [CallSound](./CallSound.kt) (`sound`), starts/stops [CallService](./CallService.kt). Created in `LinkWellApp`.
- `callerName`: an incoming call carries this phone's name for its chat (own name, else title; the caller's device name only when the chat is unknown or still waiting), so the call screen and the notification agree with outgoing calls. Tested in [CallerNameTest](../../../../../../test/kotlin/com/linkwell/app/calls/CallerNameTest.kt).
- Careful: reads the session off the main thread (its first read may wait) and keeps it in `session` for the lifecycle callbacks.
- Ringing: `ringerFor` picks one ringer: the app (on screen) or [RingNotification](./RingNotification.kt) (else), and switches when the app comes or goes. `pushed` (call from a push; asks the hub when the time is over by this phone's clock or the chat is unknown), `pushedEnd`, `declineFromNotification`, `missed`. Tested in [RingerTest](../../../../../../test/kotlin/com/linkwell/app/calls/RingerTest.kt).
- Careful: "on screen" is [AppScreen](../AppScreen.kt), which ignores the call page. `shownCaller` hides the name while app lock or "Hide my chats" is on.
### [CallSound.kt](./CallSound.kt)
- Does: where a call is heard: Bluetooth, wired or USB headset, speaker, ear. `state` (places, current one), `choose`, `toggleSpeaker`; `start`/`stop` by [CallController](./CallController.kt) with the call's audio. Pure rules `automaticPlace` and `chosenAfter`, tested in [CallSoundTest](../../../../../../test/kotlin/com/linkwell/app/calls/CallSoundTest.kt).
- How: a headset wins at the start, also for video; one that connects during the call takes over; a choice stays until its place is gone. Android 12+: `setCommunicationDevice`, checked after 3 s, asked once more, then the real place is shown. Older: Bluetooth SCO.
- Used by: [CallOverlay](../ui/calls/CallOverlay.kt) (`SoundButton`).
- Careful: needs no Bluetooth permission. Not yet heard with real buds.
### [RingNotification.kt](./RingNotification.kt)
- Does: incoming call with the app closed: CallStyle, full-screen intent, channel `ringing` (ringtone, insistent), ends at `expiresInSeconds`. `DeclineReceiver` works in a fresh process too. Answer opens the activity directly: Android forbids going through a receiver.
### [RungCall.kt](./RungCall.kt)
- Does: remembers the ringing call (ids only) over the end of the process. `CallController.pushedEnd` in a new process turns it into the missed notice and the line in the chat; answered or declined calls are cleared. Without it a call whose process Android ended left no trace.
### [CallActivity.kt](./CallActivity.kt)
- Does: the only page allowed over the phone's lock screen: `CallOverlay(OwnCallPage)` and nothing else, own task, closes with the call. Picks a call up again from the ids in its intent when the process is new; "already ended" for 2.5 s when it is over.
- Careful: the microphone service may start only while this page is visible, so Answer waits for `withResumed`. A missing permission is asked for after unlocking the phone.
### [CallService.kt](./CallService.kt)
- Does: foreground service (type microphone) with the "Call in progress" notification, only while a call is on. A tap leads to `CallActivity` when the call is there (`ownPage`), else into the app.

## Lessons
- 2027-01-02 Android does not send a call to Bluetooth by itself: in `MODE_IN_COMMUNICATION` the app must ask for the device. `isSpeakerphoneOn = false` alone means the ear, and video calls switched the speaker on in spite of connected buds.

## Decisions
- 2026-12-24 The call page is an activity of its own and `MainActivity` is never shown over the lock screen: it would show the chats.
- 2026-12-24 "Missed call" (quiet, no name) stays after a call that rang with the app closed; otherwise nothing would tell of it.
