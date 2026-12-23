# Redesign: screens and who builds them
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Layout, states and files of every screen, split into six packages that share no file. [Behaviour](./redesign-behaviour.md) decides what happens and the words, [design system](./design-system.md) how it looks, [core API](./redesign-core-api.md) which calls to use, [performance](./performance.md) how to keep it fast.
Verified: 2026-12-23 (files, signatures and stubs exist; screens marked "to build")

## How to work
1. Paths are under `app/src/main/kotlin/com/linkwell/app/ui/`. Edit only your package's files. New files: in your folders, named in your package.
2. Never edit `theme/`, `components/`, `Navigation.kt`, `NavKeys.kt`, `common/ImageTools.kt`, `data/`, `sync/`, `core/`. Something missing? Write a private composable in your file and tell the coordinator.
3. Signatures of screens called by `Navigation.kt` and of the shared helpers below are final. Bodies are yours.
4. `open(key)` goes somewhere; `back()` leaves. Never touch the back stack. An event that ends a screen has its own lambda (`joined`, `created`, `sent`).
5. Each screen: a stateless `XxxContent(state, events)` under the screen function, with previews in light, dark and `fontScale = 2f` at 360 dp. Render and look at them.
6. Run Gradle through the shared lock and update [ui/_CONTEXT.md](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md) only in your own entries (one agent at a time: re-read just before editing).

Defaults for every screen, unless its table says otherwise:
- **Loading** local data: draw the frame, nothing else, for the first moment; skeletons only for the first sync. Network work: `busy` on the button that started it, `SlowNote(busy)` near it.
- **Error**: in the field (`LwField.error`) or on the page when the person can fix it there, else snackbar with `friendlyError`. Input is never lost.
- **Offline**: everything local works; an action needing the network fails with the network sentence and stays ready to repeat.
- **Motion**: only the screen change from `Navigation.kt`, `Motion.expand/collapse` for lines that appear, `animateItem` in lists when not `Motion.reduced`.

## Shared helpers (use, don't copy)
| Helper | File | Owner | Used by |
|---|---|---|---|
| `friendlyError`, `Runner`, `rememberRunner`, `Connection.line`, times | `common/Ui.kt` | A | all |
| `rememberAccountGate(snackbar)`: wraps New chat, New group, Show code, Add phone, My phones, key change, computer | `auth/AccountGate.kt` | A | B C D E |
| `rememberCodeScanner(snackbar, onPhone, onChat)`: the only scanner | `qr/CodeScanner.kt` | B | A C E |
| `QrCode` | `qr/Qr.kt` | B | B |
| online, last seen | `common/Presence.kt` | C | B D |
| message preview words, day and time grouping | `chat/ChatItems.kt` | C | B D |
| `ChatExport` (one chat as text) | `chat/ChatExport.kt` | D | D |
| `rememberSaveAllChats(snackbar): () -> Unit` (to create: picks a file, `container.saveAllChats`) | `settings/SaveChats.kt` | E | E |
| `Markdown` | `common/Markdown.kt` | E | A E |
| `ControlCards`, `ControlBar` | `chat/` | E | C (calls them as today) |
| `Wallpapers.kt` (drawing) | `chat/` | D | C |
| `confirmWithDeviceLock` | `lock/AppLock.kt` | A | E |
| cached images | `common/ImageTools.kt` | nobody (core agent's) | C D |

Work that touches a helper: the owner may improve the body, not the signature.

## Package A: getting in, lock, AI chats
Files: `auth/*`, `intro/*`, `lock/*`, `agent/*`, `common/Ui.kt`, `../MainActivity.kt`.

**Start** `StartScreen(open)`: no top bar. `LinkWellMark` → `headlineLarge` "Private chats with people you know." → space → `ButtonStack`: Primary "I'm new" (SignUpKey), Secondary "I already use LinkWell" (SignInKey) → Text buttons "I have a code to scan" (scanner), "Talk to an AI agent without an account" (AgentRoomsKey). Buttons in the bottom third. Replaces `WelcomeScreen.kt` and its stage in `IntroGate` (delete; keep `LaunchAnimation`, skip it when `Motion.reduced`).

**Sign up** `SignUpScreen(open, back)`: two steps in one screen, back goes to step 1 first. Step 1: `PageIntro`, `LwField` "Sign-up link" with Paste; the link is read for its server. Step 2: username, password (`password = true`), notice "Write your password down…", Primary "Create account". Errors in the field they belong to.

**Sign in** `SignInScreen(open, back)`: block 1 Primary "Scan from my other phone" + "Best: your chats open right away" (`onPhone` → `container.pair`, then `WorkingPane("Opening your chats")`). Block 2 under a hairline "Use my password": two fields, the locked-chats warning **above** the button, Secondary "Sign in". "Advanced" row reveals the server address. Unauthorized → "That username or password isn't right." under the password.

**Sign in again** `SignInAgainGate(useAnotherAccount, hidden)`: `LwDialog(dismissable = false)`: "Please sign in again" / "Your chats are safe on this phone." / password / Primary "Sign in" / Text "Use another account". `container.signInAgain`; `DifferentAccountException` → say whose chats these are.

**Password once** `AccountGate.kt`: `LwSheet` with one password field; after `container.addPassword` the action that was tapped runs.

**Lock** `LockGate`: mark, "LinkWell is locked", Primary "Unlock"; asks by itself once. Words from the spec.

**AI chats** `AgentRoomsScreen`: rows `LwRow` with `Avatar(kind = Agent)`, status and "Ends …"; ⋮ on each row (Remove); bottom Primary "Start an AI chat"; row "Join with a code or link". Start: optional topic → `NumberedSteps` with "Copy invitation" → waiting. **AI chat** `AgentRoomScreen`: `ChatTopBar` (squared avatar), always visible line "The server can read AI chats · Ends tomorrow at 14:05" with "Keep longer", bubbles and composer from the components, ⋮: invite, end, remove. **Join** `AgentJoinScreen(link, back, joined)`: `closes`, preview, name, Primary "Join".

| State | |
|---|---|
| Empty (AI chats) | `EmptyState` with "Start an AI chat" |
| Offline | Start and Join fail in place; stored AI chats stay readable |
| Ended | `ComposerPanel("This AI chat has ended.")` instead of the composer |

## Package B: home, new chat, codes
Files: `chats/*`, `qr/*`, `share/*`.

**Home** `ChatListScreen(open, archived, back)`, top to bottom: `HomeTopBar("Chats")` with my photo → YouKey; `SearchField`; `ConnectionLine(connection.line, refreshNow)`; at most one `Notice` (update, or "Open LinkWell to get messages" after the first chat); `FilterToggle`s Unread and Groups from 10 chats; rows "AI chats · 1 active" and "Archived" when not empty; `ChatListRow`s; `FloatingAction("New chat")`. Pull to refresh → `sync.refreshAndWait()`, then "Checked just now". Reference: `SamplePreviewsKt.HomeLight`.
- Waiting row: title "New chat", `waiting = true`, tap → `ChatCodeKey(chatId)`. Draft shows even without messages.
- Long-press: `LwSheet` titled with the name: pin, mark unread, rename for me, archive, chat info.
- New chat sheet: three `SheetRow`s with details, hairline, "Connect something else" which swaps the sheet to "AI agent" (AgentRoomsKey) and "Computer" (ComputerSetupKey). My code and New group go through the account gate; scanning does so on Start chat.
- Search results: `SectionTitle` "People and groups", then "Messages"; tap → `ChatKey(id, focus)`.
- Archived: `LwTopBar("Archived")`, the same list, no floating button.

**Join question** `JoinChatScreen(link, open, back, joined)`: `closes`; signed in: avatar, "Chat with Priya?" or "Join Goa trip?", Primary "Start chat" (through the account gate). Signed out: "Priya wants to chat with you. First, set up your account." with the two ways in. Already a member: `joined` at once. Own code, used, approval needed, other server: `PageIntro` with the sentence and one button.

**Codes** `MyCodeScreen`, `ChatCodeScreen`, `PhoneCodeScreen`: `closes`; `PageIntro` → `CodeFrame` (spinner inside until ready) → what to tell the other person → live line. Brightness up while visible. Person: `directCode()` + `watchJoins`, on join haptic, "Priya joined", then `joined`. Group: count with Primary "Done" → `openChat`. A direct chat's `ChatCodeScreen` behaves like Person. Phone: countdown, then "Make a new code". Offline: the frame holds the network sentence and "Try again".

**New group** `NewGroupScreen(back, created)`: one field, Primary "Create group".

**Share picker** `SharePickerScreen(content, back, picked)`: quote of the text, search, `LwRow`s; when `content.forward`, a last row "Another app". The text becomes the draft; nothing is sent.

| State | |
|---|---|
| First sync | `SkeletonRows`, never the empty state |
| Empty home | `EmptyState` "No chats yet": Primary "Show my code", Secondary "Scan a code"; no floating button |
| No search hits | the sentence of 4.7 |
| Locked chat in the list | preview "This phone can't open this chat yet" with a lock icon |

## Package C: conversation
Files: `chat/ChatScreen.kt`, `ChatMenu.kt`, `ChatItems.kt`, `MessageBubble.kt`, `MediaContent.kt`, `MediaPlayback.kt`, `FileActions.kt`, `SendPreviewScreen.kt`, `common/Presence.kt`. New: `chat/Composer.kt`, `chat/MessageActions.kt`, `chat/UnlockSheet.kt`.

**Chat** `ChatScreen(chatId, focus, open, back)`: `ChatTopBar` (tap → ChatInfoKey; video, call, ⋮) → messages on the wallpaper → floating composer. Reference: `SamplePreviewsKt.ChatLight`.
- Use `ChatWindow`, `enterChat`/`leaveChat`; open at `UnreadStart` with `UnreadDivider`. Split the 800-line file: list, composer, actions and calls apart.
- Bubble: `Bubble { BubbleText(richText, mine, above = { SenderName; BubbleQuote }) { BubbleMeta } }`. With a photo: `Bubble(flush = true)`, `MediaFrame`, then `BubbleText(modifier = Modifier.fillMaxWidth())` so the time sits right. `BubbleNote` for "Will send when connected" and "Not sent. Tap to try again".
- Composer: `ComposerButton(Add)` → plain sheet (photos, file); `ComposerField` with the camera in it while empty; right button is mic, or send when there is text. Voice: `RecordingBar`. Reply and edit: `ComposerContext`. Script chats: E's `ControlBar` above.
- ⋮: Search, Photos and files, Add people (group, ChatCodeKey), Wallpaper, Chat info, Leave (never for an owner). Search swaps the top bar for `FindBar`.
- Long-press: `ReactionPicker`, then rows reply, star, copy, forward (`shareKey(text, forward = true)`), edit, delete. Delete → `DeleteMessageDialog`; "only for me" → `deleteWithUndo` + `offerUndo`.
- Swipe right to reply, `Motion.settle()` back, haptic at the threshold.

**Unlock sheet**: `ComposerPanel("This phone can't open this chat yet.", action = "Unlock")` → three choices of 4.9: `rememberCodeScanner(onChat = joinChat)`, `rememberCodeScanner(onPhone = unlockFromPhone)`, "Type a chat key" → `ChatPrivacyKey(chatId, enterKey = true)`. Re-check through `hasKey(chatId)`.

**Send preview** `SendPreviewScreen(chatId, content, back, sent)`: `closes`; photos in `Removable`, or `FileTile`; caption field; Primary "Send". Opened with `sendPreviewKey(chatId, SendContent(...))`. Prepare in `AppScope`, then `sent()`.

| State | |
|---|---|
| Empty | `ChatNote` with the privacy sentence, Secondary "Say hi 👋" |
| Locked | panel above; readable messages stay |
| Can read, can't write · no longer in chat | `ComposerPanel` with the sentence |
| Not encrypted | "Not private" in the subtitle |
| Offline | composer works; call button shows the sentence of 4.5 with "Send a message" |

## Package D: chat info, key, media, calls
Files: `chat/ChatInfoScreen.kt`, `ChatPrivacyScreen.kt`, `InfoPreviews.kt`, `WallpaperScreen.kt`, `Wallpapers.kt`, `MediaFilesScreen.kt`, `PhotoViewerScreen.kt`, `StarredScreen.kt`, `ChatExport.kt`, `calls/*`.

**Chat info** `ChatInfoScreen(chatId, open, back, closeChat)`: hero avatar and name (rename), presence → "Show code" (every chat I may invite to) → Photos and files, Starred, Wallpaper → people (group; ⋮ on a row: remove) → Privacy (one plain sentence, ChatPrivacyKey) → Save a copy, Delete messages from this phone → exactly one of Leave, Delete for everyone, Remove from this phone by `chatExit` (none while null). After it: `closeChat`.
**Privacy** `ChatPrivacyScreen(chatId, enterKey, open, back)`: what is private and what the server sees; "Advanced" reveals show, copy (sensitive clipboard), enter (`mono` field), key history, "Make a new chat key" → `ChatCodeKey(chatId, justMade = true)`; on servers with `key-id` only for the chat's owner while connected, because a key others cannot recognise as current locks people out. The key hides again when leaving.
**Photos and files**: `FilterToggle`s Photos, Files; grid with 2 dp gaps, plain rows. **Viewer**: black, pinch, save, share. **Starred**: messages with chat name and date; tap → `ChatKey(id, focus)`. **Wallpaper**: preview strip with two bubbles, plain swatches; new defaults fit paper and leaf, stored names must still load.
**Call** `CallOverlay`: `CallColors.background`; `CallHeader`; `CallControls` (Mute, Camera, Speaker); End alone, bottom centre; incoming: Decline and Answer. One line of why before the first microphone request. Unreachable: "Send a message". Refused camera: go on with voice.

| State | |
|---|---|
| Empty | Photos: "No photos or files yet". Starred: "Nothing starred yet" and how to star |
| Offline | info shows what is stored; network actions fail in place |
| Locked | Privacy says so and offers "Type a chat key" |

## Package E: You, settings, computer
Files: `settings/*`, `common/Markdown.kt`, `chat/ScriptSetupScreen.kt` (delete when replaced), `chat/ControlCards.kt`, `chat/ControlBar.kt`.

**You** `YouScreen`: `LwTopBar("You")`, photo and name (tap: change, remove) → `SettingSection`s: Add another phone, My phones, Starred messages, AI chats · Look and text size, Privacy and lock, Photos and storage · Help, Advanced, About and updates · Sign out (danger, opens). Replaces `SettingsScreen.kt` (delete).
**Add another phone**: three `NumberedSteps`, what comes over, Primary "Show code" (account gate) → PhoneCodeKey. **My phones**: `flows.devices()` and app sessions; computers get their own icon; "Sign out this phone" says exactly what stops (core API, Lost phone); needs the account gate.
**Look**: `ChoiceDialog` for theme and text size with a live bubble sample, wallpaper, Enter key sends. **Privacy and lock**: lock, delay, hide in screenshots, what LinkWell can see. **Storage**: auto-download, total, chats sorted by size, delete per chat with scope, "Save my chats". **Advanced**: server address, connect a computer, encryption facts. **About and updates** `UpdateScreen(back)`.
**Help** `HelpScreen(topic, back)`: five questions that open in place; `topic` starts open.
**Sign out** `SignOutScreen`: counts from `localCounts()`, unsent messages named, Secondary "Add another phone first" and "Save my chats", then Danger "Sign out and delete"; the offline sentence.
**Connect a computer** `ComputerSetupScreen(back, openChat)`: name → `NumberedSteps` with address, one-time code and its countdown, chat key, phone id, each with a sensitive Copy → "Open chat". Result stays in a ViewModel, never saved state.

| State | |
|---|---|
| My phones loading, offline | `SkeletonRows(2)`; then the sentence with "Try again" |
| Storage empty | "No photos or files on this phone" |

## Package F: joining the parts (after A to E)
Files: `components/Legacy.kt`, `theme/Legacy.kt`, `components/NotBuilt.kt` (delete when unused), previews, notes. Compile without deprecation warnings from our own names, walk section 9 of the behaviour spec, check that no two packages solved one thing twice.

## Decisions
- 2026-12-23 AI chats are with A, because they also work signed out and share its screens' state. Computer cards are with E, next to computer setup, so C gets a smaller chat screen.
- 2026-12-23 Code screens make their own codes instead of receiving them, so no code passes through navigation.
- 2026-12-23 Undo uses a normal short snackbar (about 4 s, longer with accessibility settings) instead of exactly 5 s; the core window is 6 s.

## Related
- [root](../_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [app notes](../app/src/main/kotlin/com/linkwell/app/_CONTEXT.md), [design system](./design-system.md), [behaviour](./redesign-behaviour.md), [core API](./redesign-core-api.md), [performance](./performance.md)
