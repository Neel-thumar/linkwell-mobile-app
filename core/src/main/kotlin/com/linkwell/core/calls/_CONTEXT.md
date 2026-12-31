# core/calls
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Voice-call logic that is not Android: the call state machine over the hub's set-up endpoints and an abstract audio link.
Connects to: [core note](../../../../../../../_CONTEXT.md), [hub client](../hub/_CONTEXT.md), topic [calls](../../../../../../../../_context/calls.md). Android side: [app/calls](../../../../../../../../app/src/main/kotlin/com/linkwell/app/calls/_CONTEXT.md).
Verified: 2026-12-24

## Files
### [CallEngine.kt](./CallEngine.kt)
- Does: one call at a time. `start(chatId, peerName)`, `onIncoming(dto, name)` (`name`: what this phone calls the chat), `accept()`, `decline()`, `hangUp()`, `setMuted()`; exposes `state: StateFlow<CallState>` and `muted`.
- How: every call is one coroutine reading one event channel (local ICE, signals polled from the hub, link connected/failed/hang-up, user hang-up, timeout), so handling is sequential. Signals are long-polled (`wait=25`) only until the link reports `connected`; then the poll is cancelled and `POST connected` is sent. Hang-up after that goes over the link (`PeerLink.sendHangup`), before it over `POST /end`.
- Video: `start(..., video)`, `setCameraOn`, `switchCamera`, `cameraOn`, `remoteCameraOn`; every state carries `video`. A link made after mute/camera-off starts that way (`applyMedia`). A set-up that fails on my side (FAILED/ERROR) sends `POST /end` so the other phone stops waiting.
- Computers: `isComputer(chatId, peer)` is asked in `connect` before each link; true = `create(camera = false)` and `cameraOn` false. `computer: StateFlow<Boolean?>` (null until the device is known).
- Exposes: `CallState` (Idle, Outgoing, Incoming, Connecting, Connected, Ended(why)), `CallEnd`, `PeerLink` / `PeerEvents` / `PeerLinkFactory` (implemented by the app with WebRTC; strings are opaque set-up data).
- Needs: `CallApi` in [hub](../hub/HubApi.kt). Fed by `ChatEngine.incomingCall`.
- Pushes: `onIncoming(..., pushed = true)` is checked with the hub at once; `onRingEnded(id)` also counts when it comes before its call; `missedCalls`. `onIncoming(null)` ends only a call that the hub connection itself reported (it starts out as null).
- Careful: `handled` remembers call ids so a late changes answer cannot ring a call again after decline/end. An incoming call also polls `GET /calls/:id` every 2 s, because the changes feed is slow to report a stopped ring (the app's changes loop waits 5 s when the hub answers at once).
- `onFinished(chatId, CallLine)` fires once per call; the app writes it into the chat ([CallLine](../chat/CallLine.kt)).
