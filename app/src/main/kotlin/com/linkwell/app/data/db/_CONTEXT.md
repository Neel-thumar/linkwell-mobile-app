# app/.../data/db
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Room database `linkwell.db`: the real chat history.
Connects to: [data](../_CONTEXT.md), core [ChatStore](../../../../../../../../../core/src/main/kotlin/com/linkwell/core/chat/ChatStore.kt).
Verified: 2026-12-17

## Files
### [Database.kt](./Database.kt)
- Does: entities `chats`, `messages` (unique `serverId`), `reactions`, `pending_ops`, `device_names`; `ChatDao` incl. `chatRows()` (list with last message and unread count) and `messagesFlow`; `AppDatabase` (version 1).
- Careful: schema change = bump version + write a Migration; schemas export to `app/schemas/`. Unsent messages (cursor null) sort last.
### [RoomChatStore.kt](./RoomChatStore.kt)
- Does: core `ChatStore` on Room, plus entity/model mappers (`toModel`, `toEntity`).
