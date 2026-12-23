# Sync and the hub's limits
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How messages get from the hub to the phone, only while the app is open: a long-poll change feed on new hubs, a timer over every chat on old hubs. The phone's database is the real history.
Verified: 2026-12-23

## How it works
1. [ForegroundSync](../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) runs only while the app is visible (ProcessLifecycleOwner). On every start it settles unfinished sends (`ChatEngine.recover`), reads `/capabilities` (first when unknown, alongside when known), then picks a mode from [HubCapabilities](../core/src/main/kotlin/com/linkwell/core/hub/HubCapabilities.kt) `changesFeed` (features `changes` + `changes-wait`).
2. Changes feed (new hubs):
   - Full check on start/resume, on `refreshNow()`, and every `catchUpEveryMs` (5 min): [ChatEngine.catchUp](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt) calls `GET /devices/me/changes` WITHOUT `after` and syncs every chat whose `latestCursor` is above its local `syncCursor`.
   - Loop: `ChatEngine.awaitChanges(cursor, wait=25)` → `changes?after=<cursor>&wait=25`; syncs only the listed chats, returns the new cursor; the loop keeps it only after those syncs succeed.
   - One global cursor (the hub's cursors are one sequence across chats), kept in memory: every resume starts with a full check, so it is not persisted.
   - `channelIds` differs from the last answer → `refreshChats()` (`GET /devices/me/channels`).
   - The open chat is marked read when the feed syncs it.
   - Read ticks (feature `read-events`): every changes call sends `readsAfter` (empty the first time, then the returned `reads.cursor`, kept in memory in ChatEngine); `reads.events` of other devices move `othersReadCursor`. Hubs without it: the open chat is re-read every `readTicksPollMs` (15 s).
   - Presence (feature `presence`): every call sends `peersVersion`; when the answer's version differs, `refreshPeers()` loads `GET /devices/me/peers` into `ChatEngine.peers` (online dot, "last seen", photo versions).
   - Calls (feature `calls`): every changes call sends `calls=1` (keeps this phone ringable for 60 s); `incomingCall` in the answer goes to `ChatEngine.incomingCall`. See [calls](./calls.md).
   - After the first contact in a session: fetch pending files, see [files](./files.md).
   - `refreshNow()` cancels a waiting request (calls are cancellable in OkHttpHub) and does a full check.
3. Old hubs: every 20 s refresh the chat list and sync every chat; every 5 s sync the open chat and mark it read. Unknown capabilities (hub unreachable) are asked for again with backoff, without polling; only a hub that answers them oddly is polled this way, and asked again every 30 s.
4. [ChatEngine.sync](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt) follows the hub's sync recipe: first time, the newest 100; then `after=<syncCursor - 20>&peek=true` until a short page (the overlap catches messages the hub committed late). One lock per chat so send and sync never race. Per-chat `syncCursor` is the source of truth; the feed cursor is a hint.
5. Older history: `loadOlder` uses `before=<olderCursor>` when scrolled to the top.
6. Read receipts: `markRead` stores the local read cursor and makes one tiny non-peek read (`limit=1`). Other devices' positions come back as `readers` and set `othersReadCursor` (✓✓). The changes call never marks anything read.
7. Failures: 429 waits `Retry-After`; errors back off 5 s to 30 s (from 1.5 s when nothing reached the hub), and a new network or `refreshNow()` ends the pause; 401 sets `signedOutByHub` and waits for `signInAgain`, nothing is deleted; messages refused that way wait in the queue and go out afterwards. What the UI shows: [Connection](../app/src/main/kotlin/com/linkwell/app/sync/Connection.kt). An empty answer that comes back in under 1 s (no chats, or hub refused to hold it) waits `openChatPollMs` so the loop never spins.
8. Offline sending: messages that never left are `queued`; ForegroundSync calls `flushQueued` once the hub answers. See [core/chat](../core/src/main/kotlin/com/linkwell/core/chat/_CONTEXT.md).

## Why it is this way
- Hosted hub: REST only, sleeps when idle (Render Free + Neon), poll no faster than 5 s, but a `changes?wait=25` long-poll may be repeated at once. Owner's rule: fetch only while the app is open.
- Full checks exist because two messages saved at the same instant can commit out of cursor order; waiting `after` the global cursor can step over the earlier one (test: `catch-up finds a message committed behind the global cursor`).
- New chats are created with retention 1000 (hub max), so a phone that is away can miss messages only after 1000 newer ones.

## Future switches (where to change)
- WebSocket on the hub (`liveWebSocket` in capabilities; the local hub has it on): in ForegroundSync, open `/api/v1/live` with the bearer token, subscribe with `after=syncCursor`, pass frames to the same applier path; keep REST for catch-up. Set `HubCapabilities.liveUpdates`.
- Push: add a background receiver that calls `ChatEngine.sync` for the chat it names.
- Read events: done (2026-12-19, hub R-1); the old poll remains only for hubs without `read-events`.

## Careful
- The hub holds at most 2 waiting changes requests per token; a third answers at once. Cancel the old loop before starting a new one (onStop does).
- Gaps are not detected: if more than retention messages arrive while away, the oldest are simply gone.

## Related
- [redesign core API](./redesign-core-api.md), [performance](./performance.md), [message protocol](./message-protocol.md), [accounts and devices](./accounts-and-devices.md), [app sync notes](../app/src/main/kotlin/com/linkwell/app/sync/_CONTEXT.md)
