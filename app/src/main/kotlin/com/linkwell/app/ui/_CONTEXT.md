# app/.../ui
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Compose screens and the LinkWell design system. Each screen folder is one screen; shared pieces live in `theme` and `components`.
Connects to: [app package](../_CONTEXT.md), [design topic](../../../../../../../../_context/design-system.md), [local chat features](../../../../../../../../_context/local-chat-features.md), [redesign screens](../../../../../../../../_context/redesign-screens.md) (layout and owner of every file here).
Verified: 2026-12-23 (foundation, navigation and stubs; the entries of screens still describe the old screens until their builder replaces them)

## Files
### [theme/](./theme/_CONTEXT.md)
- Does: colour roles, type, sizes, motion.
### [components/](./components/_CONTEXT.md)
- Does: the shared parts of all screens, with a deprecated `Legacy.kt` for old names.
### [preview/](./preview/ComponentPreviews.kt)
- Does: `ComponentPreviews` (every component, light beside dark, and 200% text), `SamplePreviews` (home and a chat put together, media), `BrandPreviews` (mark against launcher icon). Drawn without a phone, see [design system](../../../../../../../../_context/design-system.md#check-before-calling-a-screen-done).
### [intro/](./intro/_CONTEXT.md)
- Does: launch animation and first-open welcome pages (`IntroGate` wraps the app in MainActivity).
### [auth/SignInScreen.kt](./auth/SignInScreen.kt)
- Does: gradient hero + card: Sign in / Join with invite tabs, password toggle, "Scan from my other phone" (pairing; also accepts agent-room QR), "Talk to an AI agent" (guest agent rooms), editable server row.
### [agent/](./agent/AgentRoomsScreen.kt)
- Does: `AgentRoomsScreen` (start, scan, paste, list, long-press remove), `AgentJoinScreen` (preview + join), `AgentRoomScreen` (chat, long-poll while visible, banners, extend/invite/replace/end), `AgentUi.kt` (`agentStatus`, `timeLeft`, invite sheet, start and paste dialogs). See [agent rooms](../../../../../../../../_context/agent-rooms.md).
### [chats/ChatListScreen.kt](./chats/ChatListScreen.kt)
- Does: quiet `UpdateStrip` (new version, closable), online dots and photos on direct chats, "📷 Photo"-style previews, round dot for "marked unread", long-press `QuickActions` list (pin, read/unread, rename, archive, info), large title, agent rooms + scan + settings actions (scan also opens agent-room links), "Agent room" tile in the New sheet, sync status pill, search (chat names + message hits from the whole history → jump to message), filter chips (All/Unread/Groups/Direct), "Archived" row, rows (avatar, lock, ticks, pin, draft, unread badge), long-press sheet (pin, mark read, rename for me, archive, info), "New" FAB, empty state, group-name and join dialogs. `archived = true` is the Archived screen. Publishes chat shortcuts when the top chats change.
- Careful: `showInvite` is a suspend function called inside `runner.run`; a nested `run` would be dropped by the busy guard.
### [calls/](./calls/CallOverlay.kt)
- Does: `CallOverlay`, drawn above the app in `MainActivity` (inside the lock gate): reads `Session.calls` (core [CallEngine](../../../../../../../../core/src/main/kotlin/com/linkwell/core/calls/CallEngine.kt)) and `CallController.speaker`, and gives them to the stateless `CallContent` (previews in [CallPreviews](./calls/CallPreviews.kt)). `CallPermissions` (mic, + camera for video) is shared with the chat screen. Words and times are plain functions (CallWordsTest). Topic: [calls](../../../../../../../../_context/calls.md).
- How: the engine's "why it ended" note lasts 2.5 s; when my call reached nobody (offline, no answer) the overlay itself keeps the note until "Send a message" or "Close" (`unanswered`, `closed`), without touching the engine. Before the first permission question the ring screen says why (`askText`).
- Careful: a camera permission granted during a call does not help (the capturer is made with the link), so the hint speaks of the next call. Back is swallowed during a call, otherwise it would walk through the screens underneath.
### [chat/ChatInfoScreen.kt](./chat/ChatInfoScreen.kt), [ChatPrivacyScreen.kt](./chat/ChatPrivacyScreen.kt)
- Does: info: name (for me, or for all in a group), Show code, media, starred, wallpaper, people of a group (owner: ⋮ on a person), privacy sentence, pin, archive, save a copy, delete messages, and one way out by `container.chatExit`. Privacy: plain facts, then "Advanced": show, sensitive copy, type, history of ids, new key → `ChatCodeKey(justMade = true)`.
- Careful: `exitWords`/`clearWords` must say what the code does (only LEAVE keeps the messages here; ChatInfoTest). Moving on after work is a state read by a `LaunchedEffect`, because `Runner` finishes even when the person has gone elsewhere.
- Careful: the shown key lives in plain `remember` and is hidden on pause. `makeKey` publishes the id first, reads it back (`publishKeyId` hides failures) and only then changes the key here, so a failure leaves the old key everywhere.
### [chat/WallpaperScreen.kt](./chat/WallpaperScreen.kt), [Wallpapers.kt](./chat/Wallpapers.kt)
- Does: `Wallpapers.choices` (plain and people tints that follow light and dark), `retired` (the gradients from before the redesign: still drawn, offered only while in use), pictures as `image:<path>` in `files/wallpapers`; a replaced copy is deleted.
- Careful: ids are stored on phones: never remove or rename one. `rose` and `mint` are old gradients; the new ones are `tint-rose`, `tint-mint`.
### [chat/MediaFilesScreen.kt](./chat/MediaFilesScreen.kt), [PhotoViewerScreen.kt](./chat/PhotoViewerScreen.kt), [StarredScreen.kt](./chat/StarredScreen.kt), [ChatExport.kt](./chat/ChatExport.kt)
- Does: photo grid and file list; full-screen photo (zoom around the fingers, `boundPan` keeps it on screen, tap hides the bars, share, save); starred messages with Undo; one chat as text with the same lines as [ChatArchive](../data/ChatArchive.kt) (`rememberChatExporter` is also used by the chat screen). Previews of all of these: [InfoPreviews](./chat/InfoPreviews.kt).
### [chat/](./chat/ChatScreen.kt)
- Does: `ChatScreen.kt` (video and voice call buttons in the top bar of direct chats on hubs with `video-calls`/`calls`, asks microphone (+ camera) first; in a chat whose script sent a `hello`: command bar, `/commands`, dangerous or needsAuth commands ask for the phone lock first via `confirmWithDeviceLock`; top bar → Chat info; in-chat search bar with "n of m" and up/down; `focus` jumps to and flashes a message; per-chat draft saved to `chat_prefs`; list with SYSTEM notes; composer (Enter sends optional); long-press sheet: reactions, reply, star, copy, forward (→ `shareKey`), share (Android sheet), edit, delete), `ControlCards.kt` (cards for script messages: reply with Copy/Show more/Load more, confirm with countdown, menu, form, job with progress/Stop/View log; chips for what the phone sent), `ControlBar.kt` (command buttons above the composer from the script's `hello`, `/` autocomplete, All-commands sheet, `collapseJobCards`, `answeredCards`, `parseSlash`), `ScriptSetupScreen.kt` (after "My computer or script": server, pairing code, chat key, phone device id, each with a sensitive Copy), `ChatMenu.kt` (⋮ dropdown), files UI `MediaContent.kt`/`MediaPlayback.kt` (VoicePlayer, VoiceRecorder)/`FileActions.kt` (see [files](../../../../../../../../_context/files.md)), presence line in the header (`common/Presence.kt`, tested), `MessageBubble.kt` (`MessageRow`: grouped bubble shapes, gradient own bubbles, reply quote, ticks, reactions, swipe-right-to-reply with haptics; `DayChip`, `EncryptedNotice`), `ChatItems.kt` (`buildChatItems`: day headers and sender runs, pure and unit tested).
- Careful: the list is `reverseLayout`; items are built oldest-first then reversed. Auto-scroll only when already at the bottom or when I sent.
### [qr/](./qr/CodeScreens.kt)
- Does: `Qr.kt` (`QrCode` drawing, `scanQr` Google code scanner), `CodeScanner.kt` (`rememberCodeScanner`: the one way to scan; recognises chat, phone and AI codes and routes them), `CodeScreens.kt` (`MyCodeScreen`, `ChatCodeScreen`, `PhoneCodeScreen`, stubs), `JoinChatScreen.kt` (stub).
- Careful: a code's text holds secrets: screen memory only, never a navigation key, saved state, log, clipboard or share.
### Stubs of the redesign
- [StartScreen](./auth/StartScreen.kt), [SignUpScreen](./auth/SignUpScreen.kt), [SignInAgain](./auth/SignInAgain.kt), [AccountGate](./auth/AccountGate.kt), [NewGroupScreen](./chats/NewGroupScreen.kt), [SendPreviewScreen](./chat/SendPreviewScreen.kt) and in settings/ `YouScreen`, `AddPhoneScreen`, `PhonesScreen`, `LookScreen`, `PrivacyScreen`, `AdvancedScreen`, `HelpScreen`, `SignOutScreen`, `ComputerSetupScreen`. Signatures are final (Navigation.kt calls them); bodies are placeholders or show the old screen.
### [settings/SettingsScreen.kt](./settings/SettingsScreen.kt)
- Does: profile header with photo (pick, upload to `PUT /devices/me/avatar`, remove), Add a device, wallpaper, message text size, auto-download, Starred and Storage links, Theme, Enter sends, App lock (+ lock delay), Screen privacy, "Signed-in phones" (app sessions; sign another phone out; shown only with an app token), security/server/info rows, sign out. `UpdateScreen.kt`: current version, check for updates, what's new (`common/Markdown.kt`), download and install. `StorageScreen.kt`: database size, per-chat size estimate and message count, clear per chat.
### [lock/AppLock.kt](./lock/AppLock.kt)
- Does: `AppLock` (locked at start and after `lockAfter` in background, via ProcessLifecycleOwner) and `LockGate` (lock screen; platform `BiometricPrompt` with biometrics or screen lock; Android 8 uses the keyguard confirm screen). `confirmWithDeviceLock(context, title, subtitle, onResult)`: the same prompt for risky actions (dangerous script commands): true when confirmed or when the phone has no lock to ask; false if cancelled or the prompt cannot start.
- Careful: needs a secure lock screen; if the phone loses it, the gate unlocks instead of trapping the user. No androidx.biometric dependency on purpose.
### [share/](./share/ChatShortcuts.kt)
- Does: `ChatShortcuts` (top 4 chats as dynamic, long-lived shortcuts: launcher long-press and direct share; ids `chat:<id>`), `SharePickerScreen` (pick a chat for shared/forwarded text; it becomes the draft, never sent unseen).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError` (never shows exception text), `Runner`/`rememberRunner` (one job at a time; `tag` + `isBusy(tag)` for pages with several buttons, `onError` to show a failure in place), `Connection.line` (sync state → `ConnectionLine`), time formatting.

## Open items
- `mayMakeKey` in [ChatPrivacyScreen](./chat/ChatPrivacyScreen.kt) is a stand-in for `container.canMakeKey` (core agent): replace at the merge.
- Wallpaper pictures (`files/wallpapers`) survive `deleteChatLocally` and `signOut` in [AppContainer](../AppContainer.kt); they should be deleted there.
- The redesign has only been rendered as previews, never run on a device.
- Until package A builds it, the signed-out-by-server dialog (`SignInAgainGate`) can only lead to the sign-out page.
- Ideas not built: typing indicators (need WebSocket), multi-select, widget, two-pane layout, video playback.
- In-chat search scans only messages loaded on this phone (all local history), not older hub pages not yet fetched.
