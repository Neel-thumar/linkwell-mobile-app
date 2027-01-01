# app/.../ui
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Compose screens and the LinkWell design system. Each screen folder is one screen; shared pieces live in `theme` and `components`.
Connects to: [app package](../_CONTEXT.md), [design topic](../../../../../../../../_context/design-system.md), [local chat features](../../../../../../../../_context/local-chat-features.md), [redesign screens](../../../../../../../../_context/redesign-screens.md) (what each screen shows).
Verified: 2026-12-23

## Files
### [theme/](./theme/_CONTEXT.md)
- Does: colour roles, type, sizes, motion.
### [components/](./components/_CONTEXT.md)
- Does: the shared parts of all screens.
### [preview/](./preview/ComponentPreviews.kt)
- Does: `ComponentPreviews` (every component, light beside dark, and 200% text), `BrandPreviews` (mark against launcher icon). Drawn without a phone, see [design system](../../../../../../../../_context/design-system.md#check-before-calling-a-screen-done).
### [intro/](./intro/_CONTEXT.md)
- Does: launch animation (`IntroGate` wraps the app in MainActivity).
### [auth/](./auth/StartScreen.kt)
- Does: getting in. `StartScreen` ("I'm new" / "I already use LinkWell"), `SignUpScreen` (1. link, 2. name and password), `SignInScreen` (scan from my other phone first, password second, server address behind Advanced), `SignInAgain.kt` (`SignInAgainGate`, over the app after the hub signed this phone out), `AccountGate.kt` (`rememberAccountGate`: asks for the password once on a phone added by QR, then runs the tapped action), `UnreadableSignIn.kt` (stands in for the start page while the stored sign-in cannot be read; leads to `SignOutScreen`), `AuthForms.kt` (ViewModels, link reading, which error belongs to which field; tested), `PasswordForm.kt` (shared by the three that ask for the password; tested), `GoogleSignIn.kt` (the "Continue with Google" button, Google's dialog, its errors, `proofFor`; tested), `GoogleNameScreen.kt` (username for a new person after Google; tested), `AuthPreviews.kt`. Google: [accounts topic](../../../../../../../../_context/accounts-and-devices.md#google-sign-in-google-app-login).
- How: success needs no navigation: a new `container.session` switches the stack ([Navigation](../Navigation.kt)). A chat code scanned before stays in `container.pendingChatCode`; its question returns after signing in. Sign-up reads the server from the link; when an earlier try broke off and the hub now says "taken" or "link used", it signs in with the same name and password, because the account was probably made.
- Careful: passwords and sign-up links live in ViewModels or `remember`, never `rememberSaveable`. `SignInAgainGate` must never call `container.signOut`: that erases the messages. The hub answers 400 for every sign-up mistake; `signUpProblems` looks at its English words to find the field (never shows them). A scanned friend's code never changes the server the password goes to.
### [agent/](./agent/AgentRoomsScreen.kt)
- Does: AI chats (code name: agent rooms). `AgentRoomsScreen` (list, ⋮ Remove, start and join sheets), `AgentJoinScreen` (preview, name, join; ViewModel, since the link works once), `AgentRoomScreen` (messages, always visible "Not private" and end line with Keep longer; drafts in `container.agentDrafts`, invitation steps while waiting, ⋮: invite, copy all, end, remove), `AgentUi.kt` (words, sheets' insides, `InviteSteps`; tested), `AgentPreviews.kt`. See [agent rooms](../../../../../../../../_context/agent-rooms.md).
- Careful: titles go through `aiChatTitle`; the `title` of core and AgentDb says "Agent room".
### [chats/ChatListScreen.kt](./chats/ChatListScreen.kt)
- Does: home and Archived. Top bar with "You" and my photo, search (people and groups, then messages), connection line, one `HomeNote` (update, else "Turn on notifications" or, on hubs without push, "Open LinkWell to get messages", else "Your chats are only on this phone" when `HomeModel.isMyOnlyPhone`; closed for good in `HomeNotes`), `homeLine` (trouble, else freshness after a longer absence), Unread and Groups filters from 10 chats, row "AI chats" (only active or unread), chats, "Archived", "New chat" (its icon alone while scrolling down). Pull to check. Stateless parts: `HomeContent`, `ArchivedContent`; pictures in [HomePreviews.kt](./chats/HomePreviews.kt).
- How: [HomeModel.kt](./chats/HomeModel.kt) works out `HomeState` (list of `ChatLine`) off the main thread and keeps the last value, so coming back keeps list and scroll place. [ChatLines.kt](./chats/ChatLines.kt) is the pure part (words of a row, status, filters, search hits), tested by [ChatLinesTest](../../../../../../test/kotlin/com/linkwell/app/ui/chats/ChatLinesTest.kt). [HomeSheets.kt](./chats/HomeSheets.kt): New chat sheet, long-press sheet, rename, remove. [NewGroupScreen.kt](./chats/NewGroupScreen.kt): name, then the group's code.
- Used by: [share/](./share/SharePickerScreen.kt) uses `HomeModel`, `ChatLine`, `FaceAvatar`; [HomeModel.shortcuts](./chats/HomeModel.kt) feeds `ChatShortcuts`.
- Careful: online and photo live in `faces`, the connection in `ConnectionSlot`: never put them into `ChatLine` or `HomeState`, every row would be drawn again. A waiting chat (`hubTitle` = my name) with a message or draft is an ordinary row, else its text could not be reached. A computer's chat is known by its stored `hello` (`latestHello`, asked once per group).
### [terminal/](./terminal/_CONTEXT.md)
- Does: the real terminal of a paired computer (hub feature `terminal`).
### [calls/](./calls/CallOverlay.kt)
- Does: `CallOverlay`, drawn above the app in `MainActivity` (inside the lock gate), and alone in `CallActivity` (`OwnCallPage`): reads `Session.calls` (core [CallEngine](../../../../../../../../core/src/main/kotlin/com/linkwell/core/calls/CallEngine.kt)) and `CallController.sound`, and gives them to the stateless `CallContent` (previews in [CallPreviews](./calls/CallPreviews.kt)). `CallPermissions` (mic, + camera for video) is shared with the chat screen. Words and times are plain functions (CallWordsTest). Topic: [calls](../../../../../../../../_context/calls.md).
- How: the engine's "why it ended" note lasts 2.5 s; when my call reached nobody (offline, no answer) the overlay itself keeps the note until "Send a message" or "Close" (`unanswered`, `closed`), without touching the engine. "Send a message" puts `TRIED_TO_CALL` into an empty composer (`suggestDraft`), never sends it. Before the first permission question the ring screen says why (`askText`).
- `SoundButton`: Speaker on/off; with a headset connected a menu of all places, the button shows the current one.
- `CallWindow`: inside the app the page is a full-screen `Dialog`, because dialogs, sheets and menus are windows above the app's own and would hide it (the phone rang behind "Rename" with no way to answer). It also keeps the screen on in a video call.
- With a computer: [ScreenView](./calls/ScreenView.kt) shows its whole screen (`ScreenZoom`: two fingers, double tap, tap hides the buttons), no Camera or Flip button, own words in `endText`. A TextureView, because a SurfaceView does not follow the zoomed layer. [ChatScreen](./chat/ChatScreen.kt) shows the call buttons also in a computer's chat (`computerOnly`) and does not ask for the camera there.
- Careful: a camera permission granted during a call does not help (the capturer is made with the link), so the hint speaks of the next call. Back is swallowed during a call, otherwise it would walk through the screens underneath.
### [chat/ChatInfoScreen.kt](./chat/ChatInfoScreen.kt), [ChatPrivacyScreen.kt](./chat/ChatPrivacyScreen.kt)
- Does: info: name (for me, or for all in a group), Show code or Add people, media, starred, wallpaper, people of a group (owner: ⋮ on a person), privacy sentence, pin, archive, save a copy, delete messages, and one way out by `container.chatExit`. Privacy: plain facts, then "Advanced": show, sensitive copy, type, history of ids, new key → `ChatCodeKey(justMade = true)`.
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
  - [ChatDraft](./chat/ChatDraft.kt): text, reply and edit of one chat, per process (`Drafts`), text saved to `chat_prefs.draft` 0.3 s after typing; at the first read after a start a draft equal to my newest message is dropped (`wasSent`). [Composer](./chat/Composer.kt), [MessageActions](./chat/MessageActions.kt) (`messageCan`), [UnlockSheet](./chat/UnlockSheet.kt), [ChatMenu](./chat/ChatMenu.kt) (at most six items).
  - Typing: `ConversationModel.type` tells the others (new text only, not edits); `typingText` in [Presence](./common/Presence.kt) is the line shown here and in the chat list (`Face.typing`).
  - Uploads: `rememberSending` in [MediaContent](./chat/MediaContent.kt) follows one file of `engine.uploads`, so a percent redraws one bubble. `VoiceRecorder.finish` gives a file, read off the main thread when sent.
  - [SendPreviewScreen](./chat/SendPreviewScreen.kt): picked photos or a file before sending; its caption is the chat's draft. [MediaContent](./chat/MediaContent.kt), [MediaPlayback](./chat/MediaPlayback.kt) (`VoicePlayer`, `VoiceRecorder`), [FileActions](./chat/FileActions.kt): see [files](../../../../../../../../_context/files.md).
  - [ChatPreviews](./chat/ChatPreviews.kt): render these after any change here.
- How: a finger on the mic starts recording at once (`pressMic`); lifted before 0.4 s it goes on (tap), later it stops (`letGoOfMic`). The composer is gone by then, so the Box around both bars listens (`allFingersUp`).
- How: every command goes through `guarded` (also Try again, which sends a new one by `sendControlAgain`): the lock question for dangerous ones, and for all while the computer's `hello` is unknown. What waits for the answer is in the model. Text starting with "/" is held while the computer has not said hello.
- Used by: `Navigation.kt`; [common/Presence.kt](./common/Presence.kt) and `ChatItems.kt` also by home and Chat info.
- Careful: the list is `reverseLayout`, index 0 is the newest. It is transparent until `model.placed`. `atBottom` changes only by the person's scrolling, never by a message arriving; follow depends on that.
- Careful: child clickables (photo, link) swallow long clicks, so `Modifier.longPress` listens itself. Do not replace it with `onLongClick` of the bubble.
- Careful: write a draft only through `ChatDraft` while a chat is open. Other text found in the database counts as shared from elsewhere and is merged in, so a save must never be cancelled halfway.
- Careful: `ACTION_IMAGE_CAPTURE` throws without the CAMERA permission, because the manifest declares it. Ask first.
### [qr/](./qr/CodeScreens.kt)
- Does: [CodeScanner.kt](./qr/CodeScanner.kt) `rememberCodeScanner`, the one way to scan (`recognise` tells the kinds of code apart); [JoinChatScreen.kt](./qr/JoinChatScreen.kt) the question after scanning a chat code and the answers for used, own, other server, approval; [CodeScreens.kt](./qr/CodeScreens.kt) `MyCodeScreen`, `ChatCodeScreen` (WAITING, PAIR, GROUP), `PhoneCodeScreen`; [CodeText.kt](./qr/CodeText.kt) their words and small decisions; [Qr.kt](./qr/Qr.kt) `QrCode`, `scanQr`; [InviteScreen.kt](./qr/InviteScreen.kt) sign-up links for new people (make, show, send, take back), `rememberCanInvite`, `NotForYouDialog`; previews in [QrPreviews.kt](./qr/QrPreviews.kt). Tests: `ui/qr/RecogniseTest`, `CodeTextTest`, `InviteWordsTest`.
- How: codes are made in `CodeModel` (ViewModel memory, work in `AppScope` so no half-made chat stays). `BrightScreen` raises brightness only while the code is visible; `WatchJoins` asks only while the screen is started.
- Careful: a code's text holds secrets: memory only, never a navigation key, saved state, log, clipboard or share. Only a sign-up link may be sent (`CodePage(send =)`). Every join goes through `container.joinChat`, also for a chat I am in: only that makes a newer scanned key the current one. A two-person chat whose friend was in before the screen opened (PAIR) must not close by itself: members scan it again to unlock. A joined code is forgotten inside the runner block, not in `onDone`, which does not run once the screen is gone. The scan runs in `AppScope`, because the app lock can take the screen away meanwhile.
### [voice/VoiceScreen.kt](./voice/VoiceScreen.kt), [VoiceModel.kt](./voice/VoiceModel.kt), [VoiceSettingsScreen.kt](./voice/VoiceSettingsScreen.kt), [VoiceScenes.kt](./voice/VoiceScenes.kt), [VoiceButton.kt](./voice/VoiceButton.kt)
- Does: voice mode: `VoiceContent` (one circle, my words, the answer, in the chosen [look](../../../../../../../../_context/voice-mode.md#looks), drawn by `VoiceScenes`), the button on the Chats page, the turn-taking (`VoiceModel`), choosing and downloading voices. Previews: [VoicePreviews](./voice/VoicePreviews.kt). Spec: [voice mode](../../../../../../../../_context/voice-mode.md).
- Used by: `Navigation.kt`; opened from [ChatMenu](./chat/ChatMenu.kt) or the second icon.
- Careful: with voice mode, adding people and leaving all possible, the ⋮ menu drops Wallpaper to stay at six items.
### [chat/AgentCards.kt](./chat/AgentCards.kt)
- Does: draws an agent's card inside `ControlRow` (one composable per block), confirm question, form, "sent"/"too late" states (`stateOf`, `waitingWords`, `actsOf`, tested). Previews in [ControlPreviews](./chat/ControlPreviews.kt).
- Used by: [ControlCards](./chat/ControlCards.kt); [ChatScreen](./chat/ChatScreen.kt) `sendAct` asks for the lock. Spec: [agent cards](../../../../../../../../_context/agent-cards.md).
### [chat/ControlCards.kt](./chat/ControlCards.kt), [chat/ControlBar.kt](./chat/ControlBar.kt)
- Does: `ControlRow` draws a computer's messages as cards (reply with Copy/Show more/Load more, confirm with countdown, menu, form, job with progress/Stop/View log) and what this phone sent as chips. `CommandBar` (buttons above the composer from the computer's `hello`, suggestions while typing `/`), `CommandSheet` ("All actions"), pure and tested: `collapseJobCards`, `answeredCards`, `parseSlash`, `suggestions`, `dangerousCommands` (the yes to a question about one looks dangerous).
- Used by: [ChatScreen](./chat/ChatScreen.kt), which does the phone-lock check (`guarded`); the bar only passes the name on. Spec: [device control](../../../../../../../../_context/device-control-protocol.md).
- `ArgFields` (fields plus button) serves both the computer's form card and `CommandSheet`: an action with required input asks for it in the sheet, before anything is sent. "Load more" of a long log shows only when all loaded lines are open.
- Careful: names come from the computer, may repeat: no list keys from them.
### [settings/YouScreen.kt](./settings/YouScreen.kt)
- Does: photo, username, 12 rows (the most allowed) to every settings page; Sign out last. Small pages beside it: `LookScreen`, `PrivacyScreen`, `AdvancedScreen`, `HelpScreen` (answers must be true for the app as built; two of them depend on `push.available`), `AddPhoneScreen` (leads to `PhoneCodeScreen`). Previews of the folder: `SettingsPreviews.kt`; shared bits: `SettingsParts.kt` (`ResultLine`).
### [settings/NotificationsScreen.kt](./settings/NotificationsScreen.kt)
- Does: on or off as Android sees it, test, ways to Android's pages (notifications, calls on the locked screen, battery). Also `MuteDialog` (chat info, long-press sheet) and `rememberTurnOnNotifications` (home note too). Needs [app/push](../push/_CONTEXT.md).
### [settings/PhonesScreen.kt](./settings/PhonesScreen.kt)
- Does: all phones and computers of the account (`PhoneList.kt`: `myPhones`, tested) and signing one out with `flows.signOutPhone`: the device, then unlinked sign-ins with that name.
- Careful: a sign-in linked to its device (`AppSessionDto.deviceId`) ends with it. Unlinked ones (older app) match only by name, so a phone with the same name may be asked for its password too, and sign-ins without a device get their own line. `signOutWords` and `signedOutLine` say what stops, never more ("signed out" only when no sign-in is in doubt); keep it in step with "Lost phone" in the core notes.
### [settings/SignOutScreen.kt](./settings/SignOutScreen.kt)
- Does: what will be lost (counts), safer ways (add a phone, save the chats), then the one button that deletes. Disabled until counted and while saving.
- Needs: `SaveChats.kt`: `ChatSaver` (state of the one running save, for the whole process), `rememberSaveAllChats`, `SaveChatsButton`; also used by `StorageScreen`.
- Careful: `ChatSaver` is not in the page on purpose: `LockGate` drops the page when the app locks behind the file picker. A failed save deletes its half file and says so. AI chats are not in the file; the page says that.
### [settings/StorageScreen.kt](./settings/StorageScreen.kt)
- Does: auto-download, space used, save all chats, chats by size with a menu (Chat info, delete messages from this phone).
### [settings/UpdateScreen.kt](./settings/UpdateScreen.kt)
- Does: version, check, what's new (`common/Markdown.kt`), download, permission, install, through [UpdateManager](../update/UpdateManager.kt) (all checks live there). `Failed.message` is always a plain sentence and is shown as it is.
### [settings/ComputerSetupScreen.kt](./settings/ComputerSetupScreen.kt)
- Does: name, then numbered steps with server, one-time code (counted down to `setup.expiresAt`), chat key and this phone's id; notices when the computer says hello after the code was made. With a `chatId` (Chat info, "Set up the computer again") it first asks, because a new code switches the computer on again.
- Careful: code and key live in the ViewModel only, copied as sensitive. "Make a new code" keeps chat and key; the hub allows three unused codes (`codeProblem`).
### [lock/AppLock.kt](./lock/AppLock.kt)
- Does: `AppLock` (locked at start and after `lockAfter` in background, via ProcessLifecycleOwner) and `LockGate` (asks by itself once per locking; platform `BiometricPrompt` with biometrics or screen lock; Android 8 and 9 use the keyguard confirm screen). `rememberLockQuestion`: the same for risky actions; answers Yes, No or CannotAsk. `LockedCall`: End or Decline on the lock screen, without a name.
- How: the app under the lock leaves composition (its dialogs would draw above the lock), a `SaveableStateHolder` keeps its saved state and `AppContent` in [Navigation](../Navigation.kt) keeps the view models. Plain `remember` is lost: an open dialog or sheet closes.
- Careful: never trap the person. Phone without a secure lock → unlock; prompt cannot start, or ends with trouble that is not a cancel or timeout (`needsScreenLockCheck`, tested) → keyguard screen; unlock only when the phone has no such screen (`lockAnswerOf`), any other failure stays locked with the Unlock button. No androidx.biometric dependency on purpose.
### [share/](./share/ChatShortcuts.kt)
- Does: `ChatShortcuts` (top 4 chats as dynamic, long-lived shortcuts: launcher long-press and direct share; ids `chat:<id>`; waiting chats are left out by [HomeModel](./chats/HomeModel.kt)), [SharePickerScreen](./share/SharePickerScreen.kt) (pick a chat for shared or forwarded text; it is saved as the draft before the chat opens, never sent unseen; only chats I can write in; "Another app" when forwarding).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError` (never shows exception text, looks inside wrappers; tested), `Runner`/`rememberRunner` (one job at a time; `tag` + `isBusy(tag)` for pages with several buttons, `onError` to show a failure in place), `WorkModel` (ViewModel base for input and work that must survive rotation but not reach saved state), `rememberPaste`, `Connection.line` (sync state → `ConnectionLine`); `openOr` (a picker on a phone without one gives a sentence), `TAP_YOU`, `plural`, `sizeText`, `clipOf`.
### [common/KnownFaces.kt](./common/KnownFaces.kt)
- Does: remembers the last known photo (device id and version) of each chat of two, so a start without connection shows photos, not letters. Written by [HomeModel](./chats/HomeModel.kt) `faces`, read there, in the chat's top bar and in Chat info while the hub has said nothing.
- Careful: its file lies in the folder of [AvatarCache](../data/AvatarCache.kt), so signing out clears it; a missing file empties the memory too.
### [common/Times.kt](./common/Times.kt)
- Does: every way to write a time or a length of time, with one cache of formatters.
### [common/Markdown.kt](./common/Markdown.kt)
- Does: `MarkdownText`: headings, bullets, code, bold, links to tap (only http and https). Used by the update page and AI chats. Tested.
- Careful: a Runner's `onDone` is skipped once the screen is left; what must happen in any case goes in `block`.

## Decisions
- 2026-12-23 No launcher shortcuts while the app lock or "Hide my chats" is on, because holding the icon showed four chat names; the lock screen hides even a caller's name. Back on home they return once both are off.
- 2026-12-23 Locked messages in a row (one day, any sender, not across the "new messages" line) are one line, `ChatItem.Locked`, because a locked chat was a wall of equal bubbles. Its key is its newest message, so loading older pages and unlocking keep the place; `Rows.index` knows every message in it. A tap unlocks; the message actions (long press) are not offered on it.
- 2026-12-23 After `MAX_FRUITLESS` pages that bring no rows, older ones load only on a tap (`Older.Paused`), because a long locked chat never fills the screen and would be fetched whole.
- 2026-12-23 A sent draft is recognised at the next start (`wasSent`) instead of being cleared before sending, because a kill in between would lose the text. Price: a draft that repeats my last message word for word is not restored.
- 2026-12-23 "Go to the newest message" jumps to `GLIDE_ROWS` rows from the end and glides the rest (`goToNewest`), because gliding over 350 rows took seconds.
- 2026-12-23 A voice message that waits can be heard before sending (`hearRecording`, `VoicePlayer` id `HEARD`).
- 2026-12-23 A draft lives in one `ChatDraft` per chat and process, shared by composer and send preview, because a caption or half-typed text must survive rotation, leaving and going back.
- 2026-12-23 A tap on a text bubble opens its actions, because long press may not be the only way.
- 2026-12-23 A chat code of another chat scanned in Unlock goes to the join question, because joining it silently would surprise.
- 2026-12-23 The empty home has a third, quiet button "New group", straight to the name page (replaces 2026-12-23 "New group or something else"); AI chats and the computer are under You.
- 2026-12-23 Home search also finds archived chats; Archived has no search of its own.
- 2026-12-23 A phone code holds at most 2300 bytes (`fitPhoneCode`): keys of the newest chats first, and the page says how many were left out. More could not be scanned, and above 2953 bytes the QR library fails.

- 2026-12-23 The snackbar has its own line above the composer (`ChatFrame`, AI chats too), because the 8 s Undo bar covered the newest message.
- 2026-12-23 The top bar says "No internet" or "Can't connect. Trying again…" (`noLink`) instead of who is online, because inside a chat nothing told why messages were stuck.
- 2026-12-23 Alone with a computer the app says "Online" or "Seen …", never "1 online", and its page is "Computer info", because the group words confused.
- 2026-12-23 No "New chat" button while searching: it covered the results.

## Lessons
- 2026-12-23 Judge scrolling only in a build that is not debuggable: on the phone 42% slow frames in the debug build, 0.4% otherwise.
- 2026-12-23 `rememberViewModelStoreNavEntryDecorator()` without an argument clears every screen's ViewModel when `NavDisplay` leaves composition, which the app lock does. Hence the store above the lock.
- 2026-12-23 Two entries of the same chat on screen during a screen change leave `openChatId` empty (the old one leaves after the new one entered). `Navigator.chat` therefore keeps the chat that is in front.
- 2026-12-23 Day headers need unique keys: phones with different clocks can bring the same day twice, and equal LazyColumn keys crash.

## Open items
- A used sign-up link is refused only after step 2; checking it at step 1 needs to know what the server offers (unverified).
- `JumpToLatest` covers the end of long incoming messages (tester, 2026-12-23).
- Not run on a phone yet: see the [results table](../../../../../../../../_context/redesign-test-plan.md#results-of-2026-12-23).
- Signing another phone out was read in the hub's source, never tried against a hub.
- Ideas not built: multi-select, widget, two-pane layout, video playback.
- In-chat search covers every message stored on this phone, not older ones still on the hub (`500+` when there are more hits).
- Conversation: forward takes text only.
