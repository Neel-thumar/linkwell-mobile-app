# app/.../sync
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Fetch messages while the app is on screen.
Connects to: [app package](../_CONTEXT.md), topics [sync](../../../../../../../../_context/sync.md), [live and push](../../../../../../../../_context/live-and-push.md).
Verified: 2026-12-24

## Files
### [ForegroundSync.kt](./ForegroundSync.kt)
- Does: on app start/stop (ProcessLifecycleOwner) starts/stops sync. Each start: `engine.recover`, capabilities (`refreshHubOrThrow` when unknown, else `refreshHub` alongside), then `liveLoop` (hub has `liveUpdates` and [LiveFallback](../../../../../../../../core/src/main/kotlin/com/linkwell/core/live/LiveFallback.kt) allows it: [LiveSync](../../../../../../../../core/src/main/kotlin/com/linkwell/core/live/LiveSync.kt), one connection after the other), `changesLoop` (hub has the change feed: catch-up + `awaitChanges` long-poll, read-ticks poll of the open chat) or `pollLoop` (old hubs: all chats every 20 s, open chat every 5 s). `status` (IDLE/OK/CONNECTING/OFFLINE); `refreshNow()` (cancels a waiting poll, forces a full check).
- Exposes also: `connection`, `lastChecked`, `refreshAndWait`. Sends the offline queue once the hub answers. After a 401 it waits for `container.signIns`.
- Live: `guarded` runs around a connection for as long as it lasts, so success is reported from inside (`worked`, `checked`). A network change (`moves`) reconnects at once. After 4401/401 one REST catch-up decides whether the phone is signed out. `lastChecked` moves every 25 s while the connection stands.
- Careful: live connection and long-poll never run together: `changesLoop` ends by itself when `liveDue`.
- Careful: no background work by design (owner's rule for current hosting). Stopping must cancel the long-poll (hub allows 2 waiting per token). 401 sets `signedOutByHub`; 429 waits; errors back off to 30 s; empty instant answers wait 5 s so the loop never spins. Details: [sync topic](../../../../../../../../_context/sync.md).
### [Connection.kt](./Connection.kt)
- Does: pure rules from "since when is it failing" to what the home screen says (`Connection`, `connectionAt`), and which errors count as refused. Tested in [ConnectionTest](../../../../../../test/kotlin/com/linkwell/app/sync/ConnectionTest.kt).

## Decisions
- 2026-12-23 With unknown capabilities the app asks for them again with backoff instead of polling every chat, because polling a waking hub the old way cost many requests.
