# core/.../live
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: One WebSocket to the hub while the app is on screen, instead of the long-poll.
Connects to: [core note](../../../../../../../_CONTEXT.md), topics [live and push](../../../../../../../../_context/live-and-push.md), [sync](../../../../../../../../_context/sync.md). Hub: `/home/neel/commut/packages/contracts/src/index.ts` ("Live WebSocket protocol"), `packages/transport-websocket/src/hub.ts`.
Verified: 2026-12-24

## Files
### [LiveFrames.kt](./LiveFrames.kt)
- Does: `LiveFrame.parse` (lenient: anything odd becomes `Unknown`; a message we cannot read keeps its chat id, so the chat is synced) and `LiveRequests` (exact: the hub refuses unknown fields and nulls).
### [LiveSocket.kt](./LiveSocket.kt)
- Does: `LiveConnector`/`LiveSocket` (what [LiveSync](./LiveSync.kt) needs; faked in tests), `OkHttpLive` (bearer, no cookies, no Origin), `LiveEnd` (why it ended), `LiveEnded.asHubException` for code that knows REST failures only.
- Careful: OkHttp answers the hub's pings but does not report them, so it sends its own every 20 s; a dead line is noticed after 20 to 40 s. `SignedOut` (4401 or 401) is a hint: REST decides.
- Used by: [OkHttpHub.live()](../hub/OkHttpHub.kt).
### [LiveConnection.kt](./LiveConnection.kt)
- Does: request ids, waiting for answers (30 s), pacing (28 at once, then 8/s; the hub allows 30 and 10/s).
### [LiveSync.kt](./LiveSync.kt)
- Does: one connection from `hello` to its end: connect order, which chats are subscribed and "covered" (caught up on this connection), what each frame does to [ChatEngine](../chat/ChatEngine.kt). `run` always throws.
- How: frames are read by one coroutine that never waits for the hub (calls, ticks, typing at once); everything that stores messages or changes the chat sets goes through one queue (`work`), so frames that come during the catch-up are stored after it.
- Used by: app [ForegroundSync](../../../../../../../../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt).
### [LiveFallback.kt](./LiveFallback.kt)
- Does: when to use the long-poll for a while: 404/403 → 30 min; 3 failures in a row → 5 min, then one try decides. A connection that worked for a minute resets the count.
### [Typing.kt](./Typing.kt)
- Does: `TypingPeers` (who writes, gone after 6 s without a repeat; `ChatEngine.typing`), `TypingSender` (key presses → frames: first key, every 4 s, once at the end or after 5 s without a key).

## Decisions
- 2026-12-24 Subscribing goes in steps of 25 chats with a catch-up after each, because all 50 would hold back the first news for about 3 s (the hub's frame limit).
- 2026-12-24 The opened chat takes the place of the quietest one when all 50 subscriptions are used; chats without one are checked every `catchUpEveryMs`.
- 2026-12-24 A subscribe without `after`: the hub's replay would come before the late-commit check that `catchUp` does.

## Lessons
- 2026-12-24 In tests give the engine `fetchScope = backgroundScope`: with real threads `runTest` runs the virtual clock ahead while a send waits.

Tests: [LiveSyncTest](../../../../../../test/kotlin/com/linkwell/core/LiveSyncTest.kt), [LivePartsTest](../../../../../../test/kotlin/com/linkwell/core/LivePartsTest.kt).
