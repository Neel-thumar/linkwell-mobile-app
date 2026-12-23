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
### [chat/](./chat/ChatScreen.kt)
- Does: `ChatScreen.kt` (video and voice call buttons in the top bar of direct chats on hubs with `video-calls`/`calls`, asks microphone (+ camera) first; in a chat whose script sent a `hello`: command bar, `/commands`, dangerous or needsAuth commands ask for the phone lock first via `confirmWithDeviceLock`; top bar → Chat info; in-chat search bar with "n of m" and up/down; `focus` jumps to and flashes a message; per-chat draft saved to `chat_prefs`; list with SYSTEM notes; composer (Enter sends optional); long-press sheet: reactions, reply, star, copy, forward (→ `shareKey`), share (Android sheet), edit, delete), `ControlCards.kt` and `ControlBar.kt` (see the entry below), `ChatKeyScreen.kt` (Chat info > encryption row: show/copy key (sensitive clip), enter a key, change the key; old keys kept), `ChatInfoScreen.kt` (rename for me, group name for everyone, pin, invite QR, encryption, members (owner taps a member: read only / allow to send / remove), delete group for everyone (owner) or leave (member) or remove from this phone (gone chats), starred, export as .txt via the system file picker, clear history, archive, leave), `StarredScreen.kt` (one chat or all), `ChatExport.kt` (`exportText`, tested; `rememberChatExporter`), `ChatMenu.kt` (⋮ dropdown), `Wallpapers.kt` + `WallpaperScreen.kt`, `MediaFilesScreen.kt`, `PhotoViewerScreen.kt`, files UI `MediaContent.kt`/`MediaPlayback.kt` (VoicePlayer, VoiceRecorder)/`FileActions.kt` (see [files](../../../../../../../../_context/files.md)), presence line in the header (`common/Presence.kt`, tested), `MessageBubble.kt` (`MessageRow`: grouped bubble shapes, gradient own bubbles, reply quote, ticks, reactions, swipe-right-to-reply with haptics; `DayChip`, `EncryptedNotice`), `ChatItems.kt` (`buildChatItems`: day headers and sender runs, pure and unit tested).
- Careful: the list is `reverseLayout`; items are built oldest-first then reversed. Auto-scroll only when already at the bottom or when I sent.
### [qr/](./qr/CodeScreens.kt)
- Does: `Qr.kt` (`QrCode` drawing, `scanQr` Google code scanner), `CodeScanner.kt` (`rememberCodeScanner`: the one way to scan; recognises chat, phone and AI codes and routes them), `CodeScreens.kt` (`MyCodeScreen`, `ChatCodeScreen`, `PhoneCodeScreen`, stubs), `JoinChatScreen.kt` (stub).
- Careful: a code's text holds secrets: screen memory only, never a navigation key, saved state, log, clipboard or share.
### Stubs of the redesign
- [StartScreen](./auth/StartScreen.kt), [SignUpScreen](./auth/SignUpScreen.kt), [SignInAgain](./auth/SignInAgain.kt), [AccountGate](./auth/AccountGate.kt), [NewGroupScreen](./chats/NewGroupScreen.kt), [SendPreviewScreen](./chat/SendPreviewScreen.kt), [ChatPrivacyScreen](./chat/ChatPrivacyScreen.kt). Signatures are final (Navigation.kt calls them); bodies are placeholders or show the old screen.
### [chat/ControlCards.kt](./chat/ControlCards.kt), [chat/ControlBar.kt](./chat/ControlBar.kt)
- Does: `ControlRow` draws a computer's messages as cards (reply with Copy/Show more/Load more, confirm with countdown, menu, form, job with progress/Stop/View log) and what this phone sent as chips. `CommandBar` (buttons above the composer from the computer's `hello`, suggestions while typing `/`), `CommandSheet` ("All actions"), pure and tested: `collapseJobCards`, `answeredCards`, `parseSlash`, `suggestions`.
- Used by: [ChatScreen](./chat/ChatScreen.kt), which does the phone-lock check (`runCommand`, `cap.gated`); the bar only passes the `Cap` on. Spec: [device control](../../../../../../../../_context/device-control-protocol.md).
- Careful: names come from the computer, may repeat: no list keys from them. Cards replace `sunken` with `theirsInset` for their content, because in the dark `sunken` is almost the card's colour and buttons vanish.
### [settings/YouScreen.kt](./settings/YouScreen.kt)
- Does: photo, username, 11 rows to every settings page; Sign out last. Small pages beside it: `LookScreen`, `PrivacyScreen`, `AdvancedScreen`, `HelpScreen` (answers must be true for the app as built: no alerts while closed), `AddPhoneScreen` (leads to `PhoneCodeScreen`). Previews of the folder: `SettingsPreviews.kt`; shared bits: `SettingsParts.kt` (`ResultLine`, `sensitiveClip`).
### [settings/PhonesScreen.kt](./settings/PhonesScreen.kt)
- Does: all phones and computers of the account (`PhoneList.kt`: `myPhones`, tested) and signing one out: first `disableDevice` (stops getting and sending), then `revokeAppSession` for every sign-in with that name.
- Careful: the hub does not link a sign-in to a device; the name is the only match, so a phone with the same name may be asked for its password too, and sign-ins without a device get their own line. `signOutText` says what stops; keep it in step with "Lost phone" in the core notes.
### [settings/SignOutScreen.kt](./settings/SignOutScreen.kt)
- Does: what will be lost (counts), safer ways (add a phone, save the chats), then the one button that deletes. Disabled until counted and while saving.
- Needs: `SaveChats.kt`: `ChatSaver` (state of the one running save, for the whole process), `rememberSaveAllChats`, `SaveChatsButton`; also used by `StorageScreen`.
- Careful: `ChatSaver` is not in the page on purpose: `LockGate` drops the page when the app locks behind the file picker. A failed save deletes its half file and says so. AI chats are not in the file; the page says that.
### [settings/StorageScreen.kt](./settings/StorageScreen.kt)
- Does: auto-download, space used, save all chats, chats by size with a menu (Chat info, delete messages from this phone).
### [settings/UpdateScreen.kt](./settings/UpdateScreen.kt)
- Does: version, check, what's new (`common/Markdown.kt`), download, permission, install, through [UpdateManager](../update/UpdateManager.kt) (all checks live there). `updateProblem` shows only the manager's own sentences, because `Failed.message` can hold exception text.
### [settings/ComputerSetupScreen.kt](./settings/ComputerSetupScreen.kt)
- Does: name, then numbered steps with server, one-time code (10 minutes, counted down), chat key and this phone's id; notices when the computer says hello.
- Careful: code and key live in the ViewModel only, copied as sensitive. An old code cannot be renewed: "Start again" makes a new chat and leaves the old one.
### [lock/AppLock.kt](./lock/AppLock.kt)
- Does: `AppLock` (locked at start and after `lockAfter` in background, via ProcessLifecycleOwner) and `LockGate` (lock screen; platform `BiometricPrompt` with biometrics or screen lock; Android 8 uses the keyguard confirm screen). `confirmWithDeviceLock(context, title, subtitle, onResult)`: the same prompt for risky actions (dangerous script commands): true when confirmed or when the phone has no lock to ask; false if cancelled or the prompt cannot start.
- Careful: needs a secure lock screen; if the phone loses it, the gate unlocks instead of trapping the user. No androidx.biometric dependency on purpose.
### [share/](./share/ChatShortcuts.kt)
- Does: `ChatShortcuts` (top 4 chats as dynamic, long-lived shortcuts: launcher long-press and direct share; ids `chat:<id>`), `SharePickerScreen` (pick a chat for shared/forwarded text; it becomes the draft, never sent unseen).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError` (never shows exception text), `Runner`/`rememberRunner` (one job at a time; `tag` + `isBusy(tag)` for pages with several buttons, `onError` to show a failure in place), `Connection.line` (sync state → `ConnectionLine`), time formatting.

## Open items
- The redesign has only been rendered as previews, never run on a device.
- Signing another phone out was read in the hub's source, never tried against a hub.
- No way to get a new one-time code for an existing computer chat; core would need one.
- Until package A builds it, the signed-out-by-server dialog (`SignInAgainGate`) can only lead to the sign-out page.
- Ideas not built: typing indicators (need WebSocket), multi-select, widget, two-pane layout, video playback.
- In-chat search scans only messages loaded on this phone (all local history), not older hub pages not yet fetched.
