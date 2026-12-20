# Voice calls
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Peer-to-peer voice calls between two phones in a direct chat. The hub only passes WebRTC set-up (offer, answer, ICE) over HTTP; audio is phone to phone (STUN only, no TURN). Works only while both apps are open (no push).
Verified: 2026-12-20

## How it works
1. Hub feature `calls` in `/capabilities` (+ `calls.stunServers`, ring 30 s, set-up 90 s) → [HubCapabilities](../core/src/main/kotlin/com/linkwell/core/hub/HubCapabilities.kt) `calls`, `stunServers`.
2. Ready + ring: every changes request sends `calls=1` ([ChatEngine](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt)); the answer's `incomingCall` goes to `ChatEngine.incomingCall`, which [CallController](../app/src/main/kotlin/com/linkwell/app/calls/CallController.kt) feeds to the engine.
3. Caller: call button in a direct chat's top bar → `CallEngine.start` → `POST /channels/:id/calls` (409 offline/busy → "Ended" note), offer posted, signals polled. Callee: ring screen → accept → polls signals, answers the offer. Both exchange ICE.
4. Each side posts `connected` when WebRTC reports connected, then stops polling. Hang-up goes over the WebRTC data channel `ctl` ("bye"); losing the connection for 8 s ends the call.
5. [CallEngine](../core/src/main/kotlin/com/linkwell/core/calls/CallEngine.kt) is the state machine (JVM-tested, [CallEngineTest](../core/src/test/kotlin/com/linkwell/core/CallEngineTest.kt)); [WebRtcLink](../app/src/main/kotlin/com/linkwell/app/calls/WebRtcLink.kt) is the audio; [CallOverlay](../app/src/main/kotlin/com/linkwell/app/ui/calls/CallOverlay.kt) the screens; [CallService](../app/src/main/kotlin/com/linkwell/app/calls/CallService.kt) keeps the mic alive when the user leaves the app mid-call.

## Why it is this way
- Hub is REST-only and sleeps (Render Free): nothing may stay open after set-up, so hang-up uses the data channel.
- No TURN (owner's choice): strict NATs fail with "Couldn't connect".
- Foreground only (owner's rule, no push): a phone that is not polling cannot be called (hub answers 409 `offline`).

## Careful
- Needs RECORD_AUDIO at call time (asked on first call/answer), foreground service type microphone.
- 2026-12-20 tried on the owner's phone against the local hub with [call_peer.py](../tools/call_peer.py) (signalling only): ring screen, answer, phone-placed call (real SDP offer and ICE incl. STUN srflx reached the peer), clean end on a bad answer, no crash, service stopped. NOT tried: real audio between two devices, in-call screen, mute/speaker, hang-up over the data channel.
- The laptop has no WebRTC library (no aiortc), so a stand-in peer cannot carry audio.

## Related
- Hub spec: `/home/neel/commut/mobile-bridge/HUB-UPDATES.md` entry "Peer-to-peer voice calls". [sync](./sync.md), [core/calls](../core/src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md)
