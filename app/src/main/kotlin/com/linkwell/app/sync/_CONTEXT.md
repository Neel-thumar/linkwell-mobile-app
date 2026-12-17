# app/.../sync
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Fetch messages while the app is on screen.
Connects to: [app package](../_CONTEXT.md), topic [sync](../../../../../../../../_context/sync.md).
Verified: 2026-12-17

## Files
### [ForegroundSync.kt](./ForegroundSync.kt)
- Does: on app start/stop (ProcessLifecycleOwner) starts/stops a loop: full refresh every 20 s, open chat every 5 s + markRead; `status` (IDLE/OK/CONNECTING/OFFLINE); `refreshNow()`.
- Careful: no background work by design (owner's rule for current hosting). 401 sets `signedOutByHub`; 429 waits; errors back off to 30 s.
