# core/.../chat
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Chat models, the storage contract, and the engine that syncs and sends.
Connects to: [core note](../../../../../../../_CONTEXT.md), topics: [sync](../../../../../../../../_context/sync.md), [protocol](../../../../../../../../_context/message-protocol.md).
Verified: 2026-12-23

## Files
### [Models.kt](./Models.kt)
- Does: `Chat` (hub channel + local cursors, direct flag, title, gone, `sharedName`/`nameCursor` from group renames), `ChatMessage` (localId, serverId, cursor, state, content kind, flags), `Content` (TEXT, LOCKED, TOO_NEW, OTHER, SYSTEM = event note such as "renamed the group"), `Reaction`, `PendingOp`.
- Careful: direct chats are hub channels named `Chat.DIRECT_PREFIX` + creator ("Direct · alice"); the title is the other member. This phone's own settings (custom name, pin, archive, draft) are NOT here: they live in the app's `chat_prefs` table, see [local chat features](../../../../../../../../_context/local-chat-features.md).
- `ChatMessage.queued`: never left the phone, will be sent when connected (state stays SENDING). `PendingOp.localDelete`: marks a "delete only for me" whose undo window is open.
### [CallLine.kt](./CallLine.kt)
- Does: a finished call as a local chat row (`CallLine`, `CallResult`, `ChatMessage.call`); stored as SYSTEM with `raw` = `call:{json}`. Used by: [CallEngine](../calls/CallEngine.kt), `ChatEngine.addCallLine`.
### [Attachment.kt](./Attachment.kt)
- Does: `Attachment` (+ `AttState` UPLOADING/REMOTE/DOWNLOADING/READY/EXPIRED/FAILED, `preview`), `MediaStore` (file bytes on the phone), `FileMeta`. See [files](../../../../../../../../_context/files.md).
### [ChatStore.kt](./ChatStore.kt)
- Does: `ChatStore` (storage the engine needs, incl. `otherSenderName` for direct-chat titles) and `ChatKeys` (per-chat enc1 keys: `key` = newest, `history` = all, newest first; `save` makes a key the newest and keeps older ones). `ChatEngine.changeKey` saves a new or pasted key and unlocks locked messages.
- Used by: implemented in app by [RoomChatStore](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/db/RoomChatStore.kt) and [SecureChatKeys](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/SecureRepos.kt); test fakes in Fakes.kt.
### [MessageApplier.kt](./MessageApplier.kt)
- Does: hub message to local state; same-device rule for edit/del; pending ops; `name` op → SYSTEM row + chat `sharedName` (highest cursor wins, any member may rename); `unlock` re-reads LOCKED messages when a key arrives.
### [ChatEngine.kt](./ChatEngine.kt)
- Does: `peers` (StateFlow of `Peer`: online, last seen, photo version; refreshed when the feed's `peersVersion` changes), read events from the feed, `sendFile`/`downloadAttachment`/`fetchPending`/`recoverFiles`, `refreshChats`, `sync`, `catchUp` / `awaitChanges` (change feed → sync only changed chats; refresh list when `channelIds` changes), `loadOlder`, `markRead`, `send`/`retry`, `edit`, `deleteForEveryone`, `react`, `renameGroup`, `deleteForMe`, `unlock`, `waitingForOther`.
- How: one Mutex per chat; sync never advances past messages it has not stored; own sent messages are deduped by serverId. After each sync, a direct chat still titled with my own name learns the other name (their messages' `from`, else hub members).
- Careful: groups are titled `sharedName ?: channel name`; refreshChats must keep `sharedName`. Write chat rows from a fresh `store.chat()` read after applying messages (applying can change the chat).
- Sending: `send`/`sendFile`/`retry` run in the engine's own scope, so leaving a screen does not cancel them. Request surely not sent (`HubException.Network.requestSent` false) → `queued`; unclear → FAILED. `flushQueued` sends the queue in order per chat; `recover` settles what a kill left. `retry` and every `after=` sync first look for the stored copy of an unclear message (`matchUnsent`).
- Also: `deleteWithUndo`/`undoDelete`, `addKey` (old code never replaces the key the hub calls current), `unusedWaitingChat`, `watchJoins`, `addCallLine`, `close` (sign-out). What the UI may rely on: [redesign core API](../../../../../../../../_context/redesign-core-api.md).
- Used by: app [ForegroundSync](../../../../../../../../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) and screens.
- Careful: ops are applied locally right after publish and again when synced (idempotent).

## Decisions
- 2026-12-23 A message is sent again by itself only when its request surely never left, because the hub has no idempotency key for chat messages and a second copy cannot be taken back.
- 2026-12-23 `sendControl` is never queued, because a command that runs an hour later could surprise.
- 2026-12-23 Delete for me leaves an empty hidden row with the hub id, because sync would otherwise fetch the message again.

## Lessons
- 2026-12-23 Rows without a hub cursor are ordered by ISO text, so `createdAt` must always have milliseconds: "…:00Z" sorts after "…:00.500Z".
- 2026-12-23 A failing `async` cancels a scope without SupervisorJob; `detached` therefore returns a `Result` and rethrows after `await`.
