# core/.../chat
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Chat models, the storage contract, and the engine that syncs and sends.
Connects to: [core note](../../../../../../../_CONTEXT.md), topics: [sync](../../../../../../../../_context/sync.md), [protocol](../../../../../../../../_context/message-protocol.md).
Verified: 2026-12-24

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
- Live connection (called by [LiveSync](../live/LiveSync.kt)): `receive` stores one message (only for a caught-up chat; false = `sync` the chat: late, unknown sender name, nothing stored yet), `readByOther`, `presenceChanged`, `callChanged`, `typing`, `sendTyping`; `live` is set while it stands, then `markRead` sends a `read` frame instead of the REST read.
- Careful: `applied` remembers the last 500 hub ids, because an old edit or reaction frame leaves no row to recognise it by and applying it again could undo a newer one. `justSent`: a message that came live behind a newer one is surely new, so sync takes it. A `changes` answer does not touch `incomingCall` when a call frame came meanwhile.
- `unsaidReads`: read positions the hub did not confirm are said again by the next `catchUp`.
- Sending: `send`/`sendFile`/`retry` run in the engine's own scope, so leaving a screen does not cancel them. Request surely not sent (`HubException.Network.requestSent` false) → `queued`; unclear → FAILED. `flushQueued` sends the queue in order per chat; `recover` settles what a kill left. `retry` and every `after=` sync first look for the stored copy of an unclear message (`matchUnsent`).
- Also: `deleteWithUndo`/`undoDelete`, `addKey` (old code never replaces the key the hub calls current), `unusedWaitingChat`, `watchJoins`, `addCallLine`, `close` (sign-out). What the UI may rely on: [redesign core API](../../../../../../../../_context/redesign-core-api.md).
- Files: several may upload at once, but each is noted (`blobId`) and announced only after the one before it (`sendFile(after)`), so they arrive in the order picked. Never wait for `after` when sending from the queue: that holds the send lock and would deadlock. A file cut off before it was announced (`neverAnnounced`: no `blobId`) is queued again by `recover`. `createdAt` is taken at the tap.
- Files: `uploads` (progress by local id), `cancelUpload` (under the chat lock, so it either comes before the message is announced or answers false).
- Used by: app [ForegroundSync](../../../../../../../../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) and screens.
- Careful: ops are applied locally right after publish and again when synced (idempotent).

### [ClosableStore.kt](./ClosableStore.kt)
- Does: the engine's view of the store; after `ChatEngine.close` every write is refused inside its transaction, so nothing lands in the wiped database.

## Decisions
- 2026-12-23 Sync reads the last 20 cursor numbers again (`OVERLAP`) and looks once more at a chat that went quiet (`unsettled`), because the hub gives out cursors before it commits: 202 can be visible before 201. An unknown older message is taken only when a stored one after it is about as old, or chats cleared by 1.3.0 would fill up again.
- 2026-12-23 After a broken connection (not a timeout) a text or file message is looked for, and sent again once when the hub is awake and does not have it. Never a command.
- 2026-12-23 A deleted or cleared message without hub id leaves a hidden row with a hash of what it said (`trace`), so a lost answer can still be matched. `clearHistory` keeps empty rows for the numbers sync reads again.
- 2026-12-23 `ChatKeys.settle`: a new key made here is pending until the hub names it.
- 2026-12-23 A message is sent again by itself only when its request surely never left, because the hub has no idempotency key for chat messages and a second copy cannot be taken back.
- 2026-12-23 `sendControl` is never queued, because a command that runs an hour later could surprise.
- 2026-12-23 `retry` refuses commands; `sendControlAgain` looks for the first one, then replaces the failed row with a new command (fresh id and `ts`), because the script calls an old `ts` stale and ignores a known id. No `trace` of the old row stays: if it arrives late after all, the chat shows both, since both ran.
- 2026-12-23 Delete for me leaves an empty hidden row with the hub id, because sync would otherwise fetch the message again.

- 2026-12-23 A message refused with 401 is queued, not FAILED: the hub checks the token before anything else, so it surely was not stored. `send`/`sendFile`/`retry` return it `queued`; only `flushQueued` throws `Unauthorized`, so that the app asks for the password. 403, 400, 404 and unclear errors stay FAILED; commands always do.
- 2026-12-23 Undo of "delete only for me" lasts `UNDO_MS` = 8 s (replaces 2026-12-23 6 s, 4 s shown), because the tester did not reach it in time. The screen shows the bar exactly that long and erases 0.5 s later.

## Lessons
- 2026-12-23 The hub lists every message page newest first, also pages asked for with `after` (those hold the oldest messages after the cursor). The engine took the last one as the newest, so with the overlap `syncCursor` never moved and chats stayed unread; 1.3.0 made the same mistake but crept forward. `applyPage` now sorts each page itself; never rely on the hub's order. The test fake answered oldest first and hid it.
- 2026-12-23 Rows without a hub cursor are ordered by ISO text, so `createdAt` must always have milliseconds: "…:00Z" sorts after "…:00.500Z".
- 2026-12-23 A failing `async` cancels a scope without SupervisorJob; `detached` therefore returns a `Result` and rethrows after `await`.

## Open items
- Two edits of one message that arrive on different OLDER pages before the message itself (scrolling back) are applied in arrival order, so the older edit can win. `pending_ops` holds no cursor; fixing it needs a schema change or a rule in `MessageApplier`.
