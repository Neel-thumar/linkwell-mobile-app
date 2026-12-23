# app/.../data/db
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Room database `linkwell.db`: the real chat history.
Connects to: [data](../_CONTEXT.md), core [ChatStore](../../../../../../../../../core/src/main/kotlin/com/linkwell/core/chat/ChatStore.kt).
Verified: 2026-12-23

## Files
### [Database.kt](./Database.kt)
- Does: entities `chats` (+ v2 `sharedName`, `nameCursor`), `messages` (unique `serverId`), `reactions`, `pending_ops`, `device_names`, v2 `chat_prefs` (customName, pinnedAt, archived, draft) and `starred`; `ChatDao`: `chatRows()` (list with last message, unread, prefs; pinned first), `messagesFlow`, `searchText` and `searchInChat` (LIKE, `!` escape; text, captions, file names; `SearchHit.kind`), `starred`, `usage`, `updatePrefs`, `allMessages` (export). v4 `attachments` (file per message, see [files](../../../../../../../../../_context/files.md)); v5 adds `chat_prefs.wallpaper`, `markedUnread`. `chatRows` also gives `lastMime`/`lastFileName`, `markedUnread`. `AppDatabase` version 5 with AutoMigrations 1→2→3→4→5 (each tested by installing over the previous build on the owner's phone).
- Careful: schema change = bump version + Migration (AutoMigration works only for added tables/columns with defaults); schemas export to `app/schemas/` (commit them). Unsent messages (cursor null) sort last in every query; `failedInPlace` (ChatWindow.kt) then puts FAILED ones where they were written. Use it for every list a person sees, as the chat page and both exports do. In `chatRows()` a failed message is the preview only when newer than the last sent one. Never put this phone's settings in `chats`: the engine rewrites chat rows from earlier copies.
- Careful: change prefs only with `updatePrefs`: it reads and writes in one transaction (`changePrefs`), so a draft save and a pin at the same moment both stay. `upsertPrefs` with a copy read earlier loses one of them.
### [RoomChatStore.kt](./RoomChatStore.kt)
- Does: core `ChatStore` on Room, plus entity/model mappers (`toModel`, `toEntity`).
- How: `batch` is a Room transaction. Message state text `QUEUED` = SENDING + `queued` (no schema change).
### [ChatWindow.kt](./ChatWindow.kt)
- Does: the shown part of one chat (`page`, `loadOlder`, `reveal`), so a long chat is not read whole. See [performance](../../../../../../../../../_context/performance.md).
### [AgentDb.kt](./AgentDb.kt)
- Does: v3 tables `agent_rooms`, `agent_messages` (unique roomKey+serverId), `AgentDao` (`roomRows` with last message + unread, messages), `RoomAgentStore` (core `AgentStore`; `onRoomDeleted` drops the [draft](../AgentDrafts.kt)), mappers. See [agent rooms](../../../../../../../../../_context/agent-rooms.md).

## Decisions
- 2026-12-23 The redesign work kept schema version 5: queued messages, undo marks and call lines fit in existing columns, and a migration of live data could not be tried on a phone.
- 2026-12-19 This phone's chat settings live in `chat_prefs`, not `chats`, because ChatEngine upserts whole chat rows from copies read before a sync and would undo a pin or rename made meanwhile.
- 2026-12-23 File names the app makes up (`IMG_<date>_<time>.jpg`, `Voice message.m4a`) are not searched: they are never shown, and one word would list every photo or voice message. The names stand in `NAMED` and in FileActions/ConversationModel; change both. Names are looked up in one pass over `attachments`, not per message: on a desktop with 200,000 messages home search went from about 130-160 ms to 120-235 ms.
- 2026-12-19 Search uses LIKE over the local history (no FTS table yet): history is small and FTS would need a migration and triggers. Revisit if search gets slow.
