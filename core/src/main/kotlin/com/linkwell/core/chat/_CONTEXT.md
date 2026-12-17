# core/.../chat
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Chat models, the storage contract, and the engine that syncs and sends.
Connects to: [core note](../../../../../../../_CONTEXT.md), topics: [sync](../../../../../../../../_context/sync.md), [protocol](../../../../../../../../_context/message-protocol.md).
Verified: 2026-12-18

## Files
### [Models.kt](./Models.kt)
- Does: `Chat` (hub channel + local cursors, direct flag, title, gone), `ChatMessage` (localId, serverId, cursor, state, content kind, flags), `Reaction`, `PendingOp`.
- Careful: direct chats are hub channels named `Chat.DIRECT_PREFIX` + creator ("Direct · alice"); the title is the other member.
### [ChatStore.kt](./ChatStore.kt)
- Does: `ChatStore` (storage the engine needs) and `ChatKeys` (per-chat enc1 keys).
- Used by: implemented in app by [RoomChatStore](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/db/RoomChatStore.kt) and [SecureChatKeys](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/SecureRepos.kt); test fakes in Fakes.kt.
### [MessageApplier.kt](./MessageApplier.kt)
- Does: hub message to local state; same-device rule for edit/del; pending ops; `unlock` re-reads LOCKED messages when a key arrives.
### [ChatEngine.kt](./ChatEngine.kt)
- Does: `refreshChats`, `sync`, `catchUp` / `awaitChanges` (change feed → sync only changed chats; refresh list when `channelIds` changes), `loadOlder`, `markRead`, `send`/`retry`, `edit`, `deleteForEveryone`, `react`, `deleteForMe`, `unlock`.
- How: one Mutex per chat; sync never advances past messages it has not stored; own sent messages are deduped by serverId.
- Used by: app [ForegroundSync](../../../../../../../../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) and screens.
- Careful: ops are applied locally right after publish and again when synced (idempotent).
