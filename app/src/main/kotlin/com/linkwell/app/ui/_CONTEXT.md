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
- Does: `CallOverlay` is full-screen call UI drawn above the app in `MainActivity` (inside the lock gate): incoming (Answer/Decline, asks microphone), calling/connecting, in-call (timer, mute, speaker, end), and a 2.5 s "why it ended" note. Video: the other person full screen (avatar and a note while their camera is off), my own picture while calling, then a mirrored self view in the corner; camera on/off and flip buttons. `CallPermissions` (mic, + camera for video) is shared with the chat screen. Reads `Session.calls` (core [CallEngine](../../../../../../../../core/src/main/kotlin/com/linkwell/core/calls/CallEngine.kt)) and `CallController.speaker`. Topic: [calls](../../../../../../../../_context/calls.md).
### [chat/ChatScreen.kt](./chat/ChatScreen.kt) (the conversation)
- Does: wires one chat: top bar (`chatHead`), calls, pickers, permissions, sheets. Everything goes through:
  - [ConversationModel](./chat/ConversationModel.kt): ViewModel per chat. [ChatWindow](../data/db/ChatWindow.kt) → `Rows` (newest first, off the main thread), arriving (first unread, catch-up sync, mark read), `goTo` jumps, in-chat search over the whole stored chat, voice recording, reactions shown before the hub confirms, unlocking.
  - [MessageList](./chat/MessageList.kt): `MessageList` (stateless) and `Conversation` (first place, jumps, following, load older). [MessageBubble](./chat/MessageBubble.kt): one row, swipe to reply, long press. [ChatItems](./chat/ChatItems.kt): day, unread and message rows, `messageWords`, `quoteOf`; pure.
  - [ChatDraft](./chat/ChatDraft.kt): text, reply and edit of one chat, per process (`Drafts`), text saved to `chat_prefs.draft`. [Composer](./chat/Composer.kt), [MessageActions](./chat/MessageActions.kt) (`messageCan`), [UnlockSheet](./chat/UnlockSheet.kt), [ChatMenu](./chat/ChatMenu.kt) (at most six items).
  - [SendPreviewScreen](./chat/SendPreviewScreen.kt): picked photos or a file before sending; its caption is the chat's draft. [MediaContent](./chat/MediaContent.kt), [MediaPlayback](./chat/MediaPlayback.kt) (`VoicePlayer`, `VoiceRecorder`), [FileActions](./chat/FileActions.kt): see [files](../../../../../../../../_context/files.md).
  - [ChatPreviews](./chat/ChatPreviews.kt): render these after any change here.
- Used by: `Navigation.kt`; [common/Presence.kt](./common/Presence.kt) and `ChatItems.kt` also by home and Chat info.
- Careful: the list is `reverseLayout`, index 0 is the newest. It is transparent until `model.placed`. `atBottom` changes only by the person's scrolling, never by a message arriving; follow depends on that.
- Careful: child clickables (photo, link) swallow long clicks, so `Modifier.longPress` listens itself. Do not replace it with `onLongClick` of the bubble.
- Careful: write a draft only through `ChatDraft` while a chat is open. Other text found in the database counts as shared from elsewhere and is merged in, so a save must never be cancelled halfway.
- Careful: `ACTION_IMAGE_CAPTURE` throws without the CAMERA permission, because the manifest declares it. Ask first.
### [chat/](./chat/ControlCards.kt) (the rest)
- Does: `ControlCards.kt` (cards for script messages: reply with Copy/Show more/Load more, confirm with countdown, menu, form, job with progress/Stop/View log; chips for what the phone sent), `ControlBar.kt` (command buttons above the composer from the script's `hello`, `/` autocomplete, All-commands sheet, `collapseJobCards`, `answeredCards`, `parseSlash`), `ScriptSetupScreen.kt` (after "My computer or script": server, pairing code, chat key, phone device id, each with a sensitive Copy), `ChatKeyScreen.kt` (Chat info > encryption row: show/copy key (sensitive clip), enter a key, change the key; old keys kept), `ChatInfoScreen.kt` (rename for me, group name for everyone, pin, invite QR, encryption, members (owner taps a member: read only / allow to send / remove), delete group for everyone (owner) or leave (member) or remove from this phone (gone chats), starred, export as .txt via the system file picker, clear history, archive, leave), `StarredScreen.kt` (one chat or all), `ChatExport.kt` (`exportText`, tested; `rememberChatExporter`), `Wallpapers.kt` + `WallpaperScreen.kt`, `MediaFilesScreen.kt`, `PhotoViewerScreen.kt`.
### [qr/](./qr/CodeScreens.kt)
- Does: `Qr.kt` (`QrCode` drawing, `scanQr` Google code scanner), `CodeScanner.kt` (`rememberCodeScanner`: the one way to scan; recognises chat, phone and AI codes and routes them), `CodeScreens.kt` (`MyCodeScreen`, `ChatCodeScreen`, `PhoneCodeScreen`, stubs), `JoinChatScreen.kt` (stub).
- Careful: a code's text holds secrets: screen memory only, never a navigation key, saved state, log, clipboard or share.
### Stubs of the redesign
- [StartScreen](./auth/StartScreen.kt), [SignUpScreen](./auth/SignUpScreen.kt), [SignInAgain](./auth/SignInAgain.kt), [AccountGate](./auth/AccountGate.kt), [NewGroupScreen](./chats/NewGroupScreen.kt), [ChatPrivacyScreen](./chat/ChatPrivacyScreen.kt) and in settings/ `YouScreen`, `AddPhoneScreen`, `PhonesScreen`, `LookScreen`, `PrivacyScreen`, `AdvancedScreen`, `HelpScreen`, `SignOutScreen`, `ComputerSetupScreen`. Signatures are final (Navigation.kt calls them); bodies are placeholders or show the old screen.
### [settings/SettingsScreen.kt](./settings/SettingsScreen.kt)
- Does: profile header with photo (pick, upload to `PUT /devices/me/avatar`, remove), Add a device, wallpaper, message text size, auto-download, Starred and Storage links, Theme, Enter sends, App lock (+ lock delay), Screen privacy, "Signed-in phones" (app sessions; sign another phone out; shown only with an app token), security/server/info rows, sign out. `UpdateScreen.kt`: current version, check for updates, what's new (`common/Markdown.kt`), download and install. `StorageScreen.kt`: database size, per-chat size estimate and message count, clear per chat.
### [lock/AppLock.kt](./lock/AppLock.kt)
- Does: `AppLock` (locked at start and after `lockAfter` in background, via ProcessLifecycleOwner) and `LockGate` (lock screen; platform `BiometricPrompt` with biometrics or screen lock; Android 8 uses the keyguard confirm screen). `confirmWithDeviceLock(context, title, subtitle, onResult)`: the same prompt for risky actions (dangerous script commands): true when confirmed or when the phone has no lock to ask; false if cancelled or the prompt cannot start.
- Careful: needs a secure lock screen; if the phone loses it, the gate unlocks instead of trapping the user. No androidx.biometric dependency on purpose.
### [share/](./share/ChatShortcuts.kt)
- Does: `ChatShortcuts` (top 4 chats as dynamic, long-lived shortcuts: launcher long-press and direct share; ids `chat:<id>`), `SharePickerScreen` (pick a chat for shared/forwarded text; it becomes the draft, never sent unseen).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError` (never shows exception text), `Runner`/`rememberRunner` (one job at a time; `tag` + `isBusy(tag)` for pages with several buttons, `onError` to show a failure in place), `Connection.line` (sync state → `ConnectionLine`), time formatting.

## Decisions
- 2026-12-23 A draft lives in one `ChatDraft` per chat and process, shared by composer and send preview, because a caption or half-typed text must survive rotation, leaving and going back.
- 2026-12-23 A tap on a text bubble opens its actions, because long press may not be the only way.
- 2026-12-23 A chat code of another chat scanned in Unlock goes to the join question, because joining it silently would surprise.

## Lessons
- 2026-12-23 Day headers need unique keys: phones with different clocks can bring the same day twice, and equal LazyColumn keys crash.

## Open items
- The redesign has only been rendered as previews, never run on a device.
- Until package A builds it, the signed-out-by-server dialog (`SignInAgainGate`) can only lead to the sign-out page.
- Ideas not built: typing indicators (need WebSocket), multi-select, widget, two-pane layout, video playback.
- In-chat search covers every message stored on this phone, not older ones still on the hub (`500+` when there are more hits).
- Conversation: file upload shows a spinner only, no progress or cancel (core has neither). Voice recording held after leaving still says "Recording" (`RecordingBar` has one label). Forward takes text only.
