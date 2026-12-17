# Sync and the hub's limits
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How messages get from the hub to the phone today (polling while the app is open) and how to switch to live delivery later. The phone's database is the real history.
Verified: 2026-12-17

## How it works
1. [ForegroundSync](../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) runs only while the app is visible (ProcessLifecycleOwner). Every 20 s: refresh the chat list and sync every chat. Every 5 s: sync the open chat and mark it read.
2. [ChatEngine.sync](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt) follows the hub's sync recipe: first time, the newest 100; then `after=<syncCursor>&peek=true` until a short page. One lock per chat so send and sync never race.
3. Reading older history: `loadOlder` uses `before=<olderCursor>` when scrolled to the top.
4. Read receipts: `markRead` stores the local read cursor and makes one tiny non-peek read (`limit=1`) so the hub records our position. Other devices' positions come back as `readers` and set `othersReadCursor` (✓✓).
5. Failures: 429 waits `Retry-After`; network errors back off 5 s to 30 s and show "Offline"; 401 signs out.
6. All limits live in [HubCapabilities](../core/src/main/kotlin/com/linkwell/core/hub/HubCapabilities.kt).

## Why it is this way
- The hosted hub is REST-only (WebSocket off), sleeps when idle (Render Free + Neon), asks for polling no faster than 5 s, and has no push. Owner's rule for now: fetch only while the app is open.
- New chats are created with retention 1000 (hub max), so a phone that is away can miss messages only after 1000 newer ones.

## Future switches (where to change)
- WebSocket on the hub: in ForegroundSync, open `/api/v1/live` with the bearer token, subscribe with `after=syncCursor`, and pass frames to the same applier path; keep REST for catch-up when `truncated=true`. Set `HubCapabilities.liveUpdates`.
- Push: add a background receiver that calls `ChatEngine.sync` for the chat it names.
- Higher limits: change `HubCapabilities` (later: read them from the server).

## Careful
- Each poll of each chat is one request; many chats means many requests every 20 s. Fine for small use; revisit with live delivery.
- Gaps are not detected: if more than retention messages arrive while away, the oldest are simply gone.

## Related
- [message protocol](./message-protocol.md), [accounts and devices](./accounts-and-devices.md)
