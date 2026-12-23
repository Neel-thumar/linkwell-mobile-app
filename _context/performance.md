# performance
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: What made the app slow, what was changed on 2026-12-23, and the rules and helpers that keep screens fast. Reasoned from the code; nothing was measured on a device. The only measurement is a desktop SQLite run over synthetic data (38,503 messages, 40 chats, one of about 20,000).
Verified: 2026-12-23 (core, data, sync; UI lines are from the code of that day, while screens were being rebuilt)

## What was slow, what changed
| Cost | Change |
|---|---|
| Chat list query ran several subqueries over messages per chat, again on every table write (desktop: 333 ms) | [Database.kt](../app/src/main/kotlin/com/linkwell/app/data/db/Database.kt) `chatRows` finds the last message once by index (1.2 ms; same rows, checked against the v5 schema) |
| An open chat read its whole history on every change (desktop: 121 ms for 20,000 rows) | [ChatWindow](../app/src/main/kotlin/com/linkwell/app/data/db/ChatWindow.kt) reads a window (0.5 ms for 80). The UI must use it |
| A sync wrote each message, cursor and name on its own, and each write re-ran the list queries | One transaction per page (`ChatStore.batch`); chats, names and rooms are written only when changed: [ChatEngine](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt) |
| Keystore decryption for every key read; identity and TLS set-up on the main thread at start | Keys cached in memory ([SecureRepos](../app/src/main/kotlin/com/linkwell/app/data/SecureRepos.kt)); session built on another thread ([AppContainer](../app/src/main/kotlin/com/linkwell/app/AppContainer.kt)) |
| Each hub client made its own TLS set-up and pool; JSON decoded on the caller's thread | Shared lazy client, decoding on Dispatchers.Default: [OkHttpHub](../core/src/main/kotlin/com/linkwell/core/hub/OkHttpHub.kt) |
| Pictures decoded again on each scroll | [ImageCache](../app/src/main/kotlin/com/linkwell/app/data/ImageCache.kt); avatars limited by bytes, not count |
| Sync woke 1 to 4 times a second to look for changes; long pauses after a lost network | [ForegroundSync](../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) suspends on flows; a new network ends the pause |

## Helpers for screens
- `remember(chatId) { ChatWindow(container.db.chats(), chatId) { engine.loadOlder(chatId) } }`; collect `page` (`messages`, `attachments`, `replied` quotes by hub id, `hasOlder`), call `loadOlder()` near the top, `reveal(localId)` before scrolling to a search hit or the first unread. Unchanged messages keep the same object.
- `rememberCachedImage(path, maxSide)` and `rememberCachedThumb(messageLocalId, base64)` in [ImageTools](../app/src/main/kotlin/com/linkwell/app/ui/common/ImageTools.kt); sizes in `ImageSizes` (GRID, BUBBLE, FULL).
- `ChatDao.attachmentFlow(localId)` for one file, `searchInChat(chatId, query)`, `container.avatars.peek` for a first frame without a flash, `peers.inChat` (now a map lookup).

## Rules for Compose here
- Strong skipping is on (Kotlin 2.3): an unchanged object skips its row. Keep instances; do not rebuild lists of new objects in composition.
- Lazy lists: `key` = localId, and a `contentType`.
- No file, Keystore, bitmap, `MediaPlayer.prepare()`, regex or date-pattern work in composition or on the main thread. Compute rows on Dispatchers.Default next to the query and `remember` the rest.
- Read fast-changing state (scroll, playback position, typing dots) in the smallest composable, or in a draw/layout lambda.
- Endless animations only while visible and needed.
- Collect with `collectAsStateWithLifecycle`.

## Hot spots left in the UI (not changed here; owned by the screens)
- [ChatScreen](../app/src/main/kotlin/com/linkwell/app/ui/chat/ChatScreen.kt): `messagesFlow` and `attachmentsFlow` load the whole chat, all items are rebuilt per change → ChatWindow. The largest gain left.
- [MediaContent](../app/src/main/kotlin/com/linkwell/app/ui/chat/MediaContent.kt): `rememberFileImage` has no cache; `rememberThumb` decodes on the main thread in composition; every voice row collects `VoicePlayer.state` (ticks 5 times a second) → collect only in the playing row.
- [MediaPlayback](../app/src/main/kotlin/com/linkwell/app/ui/chat/MediaPlayback.kt): `mp.prepare()` on the main thread.
- [PhotoViewerScreen](../app/src/main/kotlin/com/linkwell/app/ui/chat/PhotoViewerScreen.kt): observes all files of the chat for one photo → `attachmentFlow`.
- [MediaFilesScreen](../app/src/main/kotlin/com/linkwell/app/ui/chat/MediaFilesScreen.kt), [Wallpapers](../app/src/main/kotlin/com/linkwell/app/ui/chat/Wallpapers.kt): uncached `rememberFileImage`; filtering in composition.
- [RichText](../app/src/main/kotlin/com/linkwell/app/ui/components/RichText.kt) (build once per text), [Ui.kt](../app/src/main/kotlin/com/linkwell/app/ui/common/Ui.kt), [Presence](../app/src/main/kotlin/com/linkwell/app/ui/common/Presence.kt) and [ChatItems](../app/src/main/kotlin/com/linkwell/app/ui/chat/ChatItems.kt): `DateTimeFormatter.ofPattern` and `Instant.parse` on each call → constants, parse once.
- [StorageScreen](../app/src/main/kotlin/com/linkwell/app/ui/settings/StorageScreen.kt): walks files again on each database change.

## Left alone on purpose
- R8/minification: likely the largest gain in size and start time, but it can break serialization, Room and WebRTC, so it needs a device test. Recommended next, with a baseline profile.
- Search stays `LIKE` (desktop: 49 ms over everything): a full-text table needs a migration on live data.
- An index for the control chat's `latestHello` (desktop: 7 ms) is not worth a schema change.
- Compose stability config for core classes: strong skipping plus kept instances covers it.

## Careful
- `chatRows` depends on index `messages(chatId, cursor)`. After changing SQL compare rows with the old query on the exported schema; JVM tests do not run Room.

## Related
- [root](../_CONTEXT.md), [redesign core API](./redesign-core-api.md), [sync](./sync.md), [db notes](../app/src/main/kotlin/com/linkwell/app/data/db/_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md)
