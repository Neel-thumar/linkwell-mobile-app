# Local chat features (names, pin, archive, drafts, stars, search, share in)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Everything the user controls on their own phone, without the hub: their own chat names, pinned and archived chats, drafts, starred messages, search, storage, export, sharing text in, launcher/share shortcuts, app lock, theme. Shared state (group name) goes through the protocol instead.
Verified: 2026-12-20 (search: 2026-12-23)

## How it works
1. Per-chat settings are rows in `chat_prefs` ([Database.kt](../app/src/main/kotlin/com/linkwell/app/data/db/Database.kt)), changed with `ChatDao.updatePrefs`. `chatRows()` joins them: title = `customName ?: chats.title`, pinned first.
2. Starred messages: table `starred` by message localId. Search: `ChatDao.searchText` (LIKE over text, captions and file names; `SearchHit.kind`/`media` say what a hit is). In-chat search asks `searchInChat` (all stored messages of the chat) from [ConversationModel](../app/src/main/kotlin/com/linkwell/app/ui/chat/ConversationModel.kt).
3. Jump to a message: `ChatKey(chatId, focus = localId)` from search or starred ([Navigation.kt](../app/src/main/kotlin/com/linkwell/app/Navigation.kt)).
4. Group rename for everyone: protocol `name` op ([message protocol](./message-protocol.md)), `ChatEngine.renameGroup`.
5. Share in: another app's `ACTION_SEND text/plain` → [MainActivity](../app/src/main/kotlin/com/linkwell/app/MainActivity.kt) `handle` → `AppContainer.pendingShare` → `AppNavigation` opens [SharePickerScreen](../app/src/main/kotlin/com/linkwell/app/ui/share/SharePickerScreen.kt) → text becomes that chat's draft. A direct-share or launcher shortcut carries the chat id (`pendingOpenChat`) and skips the picker. Forward uses the same picker.
6. Shortcuts: [ChatShortcuts](../app/src/main/kotlin/com/linkwell/app/ui/share/ChatShortcuts.kt) publishes the top 4 chats, matching `res/xml/shortcuts.xml` share-target category.
7. Chat ⋮ menu ([ChatMenu](../app/src/main/kotlin/com/linkwell/app/ui/chat/ChatMenu.kt)): search, photos and files, add people (groups), wallpaper, chat info, leave (not for owners); the rest is in Chat info. Long-press in the list (`QuickActions` in [ChatListScreen](../app/src/main/kotlin/com/linkwell/app/ui/chats/ChatListScreen.kt)): pin, read/unread, rename, archive, info, delete-from-phone for gone chats. The owner wants these two kept different.
8. Wallpaper per chat (`chat_prefs.wallpaper`, db v5) or default for all (`AppPrefs.defaultWallpaper`): "preset:<id>" or "image:<path>" (copied to `files/wallpapers/`; deleted with the chat and on sign-out). Mark as unread: `chat_prefs.markedUnread`, cleared when the chat opens. Message text size: `AppPrefs.textScale`, applied to the message list only.
9. App-wide settings (theme, app lock, screen privacy, Enter sends, auto-download, wallpaper, text size): [AppPrefs](../app/src/main/kotlin/com/linkwell/app/data/AppPrefs.kt); lock in [AppLock](../app/src/main/kotlin/com/linkwell/app/ui/lock/AppLock.kt).

## Why it is this way
- The owner wants more user control, like WhatsApp/Signal/Telegram, while the hub stays a thin relay: anything personal stays on the phone.
- Shared or forwarded text lands as a draft so nothing is sent without the user seeing it.

## Careful
- Prefs are never written into `chats` rows (engine overwrites them). Clearing history deletes messages, reactions, stars, pending ops, and sets `olderCursor = null` so paging doesn't refetch.
- Shortcut titles are chat names only, never message text.
- Archive is sticky: new messages do not unarchive (unlike WhatsApp's default). Change in `chatRows` users if the owner wants otherwise.
- Save all chats as a zip: [ChatArchive](../app/src/main/kotlin/com/linkwell/app/data/ChatArchive.kt). Delete only for me has an undo window in `ChatEngine.deleteWithUndo`.

## Related
- [redesign core API](./redesign-core-api.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [db notes](../app/src/main/kotlin/com/linkwell/app/data/db/_CONTEXT.md), [data notes](../app/src/main/kotlin/com/linkwell/app/data/_CONTEXT.md), [app package](../app/src/main/kotlin/com/linkwell/app/_CONTEXT.md), [core/chat](../core/src/main/kotlin/com/linkwell/core/chat/_CONTEXT.md)
