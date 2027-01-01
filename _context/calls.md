# Voice and video calls
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Peer-to-peer voice and video calls between two phones in a direct chat. The hub only passes WebRTC set-up (offer, answer, ICE) over HTTP; audio is phone to phone (STUN only, no TURN). A closed app is rung by a push on hubs with `push-calls`; else both apps must be open.
Verified: 2026-12-24

## How it works
1. Hub feature `calls` in `/capabilities` (+ `calls.stunServers`, ring 30 s, set-up 90 s) → [HubCapabilities](../core/src/main/kotlin/com/linkwell/core/hub/HubCapabilities.kt) `calls`, `stunServers`.
2. Ready + ring: with the live connection, watching `calls` makes the phone ready and a `call` frame (`ringing`, `accepted`, `ended`) reports the call (`ChatEngine.callChanged`, see [live and push](./live-and-push.md)); without it, every changes request sends `calls=1` ([ChatEngine](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt)); the frame or the answer's `incomingCall` goes to `ChatEngine.incomingCall`, which [CallController](../app/src/main/kotlin/com/linkwell/app/calls/CallController.kt) feeds to the engine.
3. Caller: call button in a direct chat's top bar → `CallEngine.start` → `POST /channels/:id/calls` (409 offline/busy → "Ended" note), offer posted, signals polled. Callee: ring screen → accept → polls signals, answers the offer. Both exchange ICE.
4. Each side posts `connected` when WebRTC reports connected, then stops polling. Hang-up goes over the WebRTC data channel `ctl` ("bye"); losing the connection for 8 s ends the call.
5. [CallEngine](../core/src/main/kotlin/com/linkwell/core/calls/CallEngine.kt) is the state machine (JVM-tested, [CallEngineTest](../core/src/test/kotlin/com/linkwell/core/CallEngineTest.kt)); [WebRtcLink](../app/src/main/kotlin/com/linkwell/app/calls/WebRtcLink.kt) is the audio; [CallOverlay](../app/src/main/kotlin/com/linkwell/app/ui/calls/CallOverlay.kt) the screens; [CallService](../app/src/main/kotlin/com/linkwell/app/calls/CallService.kt) keeps the mic alive when the user leaves the app mid-call.

6. Video (hub feature `video-calls`, local only on 2026-12-22): `startCall(video = true)` sends `{"media":"video"}` (audio keeps the body-less POST, so old hubs work); `media` comes back in the call view and `incomingCall`, so the ring screen says "video call". The camera track is in the first offer even when the camera is off, so camera on/off is `track.setEnabled` + `cam:1`/`cam:0` on the data channel (the other side shows the avatar), never a new offer. The camera pauses while the app is off screen (CallController), so no camera foreground service. 640x480@24 on metered networks, else 1280x720@30. Speaker on by default for video, unless a headset is connected.

7. App closed (hub feature `push-calls`): push → [PushCenter](../app/src/main/kotlin/com/linkwell/app/push/PushCenter.kt) → `CallController.pushed` → `CallEngine.onIncoming(pushed)` → [RingNotification](../app/src/main/kotlin/com/linkwell/app/calls/RingNotification.kt) rings → [CallActivity](../app/src/main/kotlin/com/linkwell/app/calls/CallActivity.kt) answers. The same call id from push and connection is one call. Ends by `call.ended`, by asking `GET /calls/:id` every 2 s, or at its time.
8. The caller sees "Calling…" until the hub ends the ringing (45 s when a phone was woken). "They aren't here now" is not asked on such hubs.

9. With a computer (2026-12-31): voice both ways; in a video call the computer sends its screen and the phone sends **no camera picture** (no track, no permission question, no Camera or Flip button). `CallEngine.isComputer` is asked with the hub's device before each connection → `PeerLinkFactory.create(camera = false)`; `CallEngine.computer` tells the page. A device is a computer when it sent a `hello` in the chat or is named "… script" (`AppContainer.isComputer`). The page draws the screen whole and zoomable with [ScreenView](../app/src/main/kotlin/com/linkwell/app/ui/calls/ScreenView.kt). What the PC has to do: [calls for agents](./calls-for-agents.md).

## Why it is this way
- 2026-12-31 No phone camera towards a computer (owner's wish). The device decides, not the chat: a person in the same chat still gets a normal video call.
- The hub is not needed after set-up (the socket is only open while the app is on screen), so hang-up uses the data channel.
- No TURN (owner's choice): strict NATs fail with "Couldn't connect".
- Hubs without `push-calls`: a phone that is not polling cannot be called (hub answers 409 `offline`).

## Careful
- Sound goes to connected buds or a headset by itself ([CallSound](../app/src/main/kotlin/com/linkwell/app/calls/CallSound.kt), 2027-01-02). To try with real buds: voice and video call, switching in the menu, buds connected and put away during a call.
- Needs RECORD_AUDIO at call time (asked on first call/answer), foreground service type microphone.
- 2026-12-20 tried on the owner's phone against the local hub with [call_peer.py](../tools/call_peer.py) (signalling only): ring screen, answer, phone-placed call (real SDP offer and ICE incl. STUN srflx reached the peer), clean end on a bad answer, no crash, service stopped. - 2026-12-20 the owner then tried real calls between two devices (v1.3.0) and they work.
- 2026-12-22 video tried the same way on the owner's phone: video ring screen + answer (camera permission prompt), phone-placed video call (offer 4,024 bytes with `m=video`, far under the 32 KiB limit), clean end, camera released. NOT tried: real video between two devices, camera off/flip, self view, background pause.
- Turning an audio call into video mid-call is not built (would need a new offer over the data channel; the hub is gone after `connected`).
- `uiautomator dump` can hang while a video surface is on screen, and OPPO may hold `adb install` on a "Continue installation" screen: check with a dump.
- 2026-12-31 real calls between the owner's phone and `computer_call.py` on the laptop (two accounts, local hub): voice and video, each side calling, decline, each side hanging up, whole screen, zoom, landscape. The phone asked only for the microphone and the camera was never opened; speech recognition on the PC understood the phone's sound word for word. NOT tried: hearing the PC's voice at the phone (the laptop has no microphone to check it), a real screen instead of the test picture, Windows, other networks, a locked phone, `cam:0` from the PC.
- Calls with a computer of the own account (chat with one member) work on hubs with `own-device-calls` (production since 2027-01-01, R-18); older hubs answer 409 and the call page says why. Not yet tried with a real phone and PC. The app does not send the optional `deviceId`.
- Real sound and picture without a second phone: [computer_call.py](../tools/computer_call.py) (needs `pip install aiortc mss`).
- Each finished call leaves a line in the chat on this phone only ([CallLine](../core/src/main/kotlin/com/linkwell/core/chat/CallLine.kt)).

## Related
- [calls for agents](./calls-for-agents.md), [live and push](./live-and-push.md), [app/calls](../app/src/main/kotlin/com/linkwell/app/calls/_CONTEXT.md), [redesign core API](./redesign-core-api.md), Hub spec: `/home/neel/commut/mobile-bridge/HUB-UPDATES.md` entry "Peer-to-peer voice calls". [sync](./sync.md), [core/calls](../core/src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md)
