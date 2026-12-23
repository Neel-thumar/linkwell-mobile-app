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
- Does: launch animation (`IntroGate` wraps the app in MainActivity).
### [auth/](./auth/StartScreen.kt)
- Does: getting in. `StartScreen` ("I'm new" / "I already use LinkWell"), `SignUpScreen` (1. link, 2. name and password), `SignInScreen` (scan from my other phone first, password second, server address behind Advanced), `SignInAgain.kt` (`SignInAgainGate`, over the app after the hub signed this phone out), `AccountGate.kt` (`rememberAccountGate`: asks for the password once on a phone added by QR, then runs the tapped action), `AuthForms.kt` (ViewModels, link reading, which error belongs to which field; tested), `PasswordForm.kt` (shared by the last two; tested), `AuthPreviews.kt`.
- How: success needs no navigation: a new `container.session` switches the stack ([Navigation](../Navigation.kt)). A chat code scanned before stays in `container.pendingChatCode`; its question returns after signing in. Sign-up reads the server from the link; when an earlier try broke off and the hub now says "taken" or "link used", it signs in with the same name and password, because the account was probably made.
- Careful: passwords and sign-up links live in ViewModels or `remember`, never `rememberSaveable`. `SignInAgainGate` must never call `container.signOut`: that erases the messages. The hub answers 400 for every sign-up mistake; `signUpProblems` looks at its English words to find the field (never shows them). A scanned friend's code never changes the server the password goes to.
### [agent/](./agent/AgentRoomsScreen.kt)
- Does: AI chats (code name: agent rooms). `AgentRoomsScreen` (list, ⋮ Remove, start and join sheets), `AgentJoinScreen` (preview, name, join; ViewModel, since the link works once), `AgentRoomScreen` (messages, always visible "server can read" and end line with Keep longer, invitation steps while waiting, ⋮: invite, copy all, end, remove), `AgentUi.kt` (words, sheets' insides, `InviteSteps`; tested), `AgentPreviews.kt`. See [agent rooms](../../../../../../../../_context/agent-rooms.md).
- Careful: titles go through `aiChatTitle`; the `title` of core and AgentDb says "Agent room".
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
- Careful: the shown key lives in plain `remember` and is hidden on pause. New keys only through `container.canMakeKey`/`makeNewKey`, which own the whole sequence.
### [chat/WallpaperScreen.kt](./chat/WallpaperScreen.kt), [Wallpapers.kt](./chat/Wallpapers.kt)
- Does: `Wallpapers.choices` (plain and people tints that follow light and dark), `retired` (the gradients from before the redesign: still drawn, offered only while in use), pictures as `image:<path>` in `files/wallpapers`; a replaced copy is deleted.
- Careful: ids are stored on phones: never remove or rename one. `rose` and `mint` are old gradients; the new ones are `tint-rose`, `tint-mint`.
### [chat/MediaFilesScreen.kt](./chat/MediaFilesScreen.kt), [PhotoViewerScreen.kt](./chat/PhotoViewerScreen.kt), [StarredScreen.kt](./chat/StarredScreen.kt), [ChatExport.kt](./chat/ChatExport.kt)
- Does: photo grid and file list; full-screen photo (zoom around the fingers, `boundPan` keeps it on screen, tap hides the bars, share, save); starred messages with Undo; one chat as text with the same lines as [ChatArchive](../data/ChatArchive.kt) (`rememberChatExporter` is also used by the chat screen). Previews of all of these: [InfoPreviews](./chat/InfoPreviews.kt).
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
### [qr/](./qr/CodeScreens.kt)
- Does: `Qr.kt` (`QrCode` drawing, `scanQr` Google code scanner), `CodeScanner.kt` (`rememberCodeScanner`: the one way to scan; recognises chat, phone and AI codes and routes them), `CodeScreens.kt` (`MyCodeScreen`, `ChatCodeScreen`, `PhoneCodeScreen`, stubs), `JoinChatScreen.kt` (stub).
- Careful: a code's text holds secrets: screen memory only, never a navigation key, saved state, log, clipboard or share.
### Stubs of the redesign
- [NewGroupScreen](./chats/NewGroupScreen.kt).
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
- Does: `AppLock` (locked at start and after `lockAfter` in background, via ProcessLifecycleOwner) and `LockGate` (asks by itself once per locking; platform `BiometricPrompt` with biometrics or screen lock; Android 8 uses the keyguard confirm screen). `confirmWithDeviceLock(context, title, subtitle, onResult)`: the same prompt for risky actions (dangerous computer commands): true when confirmed or when the phone has no lock to ask; false if cancelled or the prompt cannot start.
- How: the app under the lock leaves composition (its dialogs would draw above the lock), a `SaveableStateHolder` keeps its place.
- Careful: never trap the person. Phone without a secure lock → unlock; prompt cannot start, or ends with trouble that is not a cancel or timeout (`needsScreenLockCheck`, tested) → keyguard screen; that cannot start either → unlock. No androidx.biometric dependency on purpose.
### [share/](./share/ChatShortcuts.kt)
- Does: `ChatShortcuts` (top 4 chats as dynamic, long-lived shortcuts: launcher long-press and direct share; ids `chat:<id>`), `SharePickerScreen` (pick a chat for shared/forwarded text; it becomes the draft, never sent unseen).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError` (never shows exception text, looks inside wrappers; tested), `Runner`/`rememberRunner` (one job at a time; `tag` + `isBusy(tag)` for pages with several buttons, `onError` to show a failure in place), `WorkModel` (ViewModel base for input and work that must survive rotation but not reach saved state), `rememberPaste`, `Connection.line` (sync state → `ConnectionLine`), time formatting (`shortTime`, `clockTime`, `dayAndTime`).
- Careful: a Runner's `onDone` is skipped once the screen is left; what must happen in any case goes in `block`.

## Decisions
- 2026-12-23 A draft lives in one `ChatDraft` per chat and process, shared by composer and send preview, because a caption or half-typed text must survive rotation, leaving and going back.
- 2026-12-23 A tap on a text bubble opens its actions, because long press may not be the only way.
- 2026-12-23 A chat code of another chat scanned in Unlock goes to the join question, because joining it silently would surprise.

## Lessons
- 2026-12-23 Day headers need unique keys: phones with different clocks can bring the same day twice, and equal LazyColumn keys crash.

## Open items
- The redesign has only been rendered as previews, never run on a device.
- AI chats: the hub keeps a message whose answer got lost, sync stores it as a second row, and `retry` then breaks on the unique `serverId` and stays "Not sent" (read in the code, not tried). Fix in core [AgentRooms](../../../../../../../../core/src/main/kotlin/com/linkwell/core/agent/AgentRooms.kt) `sync`/`publish`.
- Signing another phone out was read in the hub's source, never tried against a hub.
- No way to get a new one-time code for an existing computer chat; core would need one.
- Ideas not built: typing indicators (need WebSocket), multi-select, widget, two-pane layout, video playback.
- In-chat search covers every message stored on this phone, not older ones still on the hub (`500+` when there are more hits).
- Conversation: file upload shows a spinner only, no progress or cancel (core has neither). Voice recording held after leaving still says "Recording" (`RecordingBar` has one label). Forward takes text only.
