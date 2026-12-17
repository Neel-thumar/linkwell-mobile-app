# app/.../sync
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Fetch messages while the app is on screen.
Connects to: [app package](../_CONTEXT.md), topic [sync](../../../../../../../../_context/sync.md).
Verified: 2026-12-18

## Files
### [ForegroundSync.kt](./ForegroundSync.kt)
- Does: on app start/stop (ProcessLifecycleOwner) starts/stops sync. Each start: `container.refreshHub`, then `changesLoop` (hub has the change feed: catch-up + `awaitChanges` long-poll, read-ticks poll of the open chat) or `pollLoop` (old hubs: all chats every 20 s, open chat every 5 s). `status` (IDLE/OK/CONNECTING/OFFLINE); `refreshNow()` (cancels a waiting poll, forces a full check).
- Careful: no background work by design (owner's rule for current hosting). Stopping must cancel the long-poll (hub allows 2 waiting per token). 401 sets `signedOutByHub`; 429 waits; errors back off to 30 s; empty instant answers wait 5 s so the loop never spins. Details: [sync topic](../../../../../../../../_context/sync.md).
