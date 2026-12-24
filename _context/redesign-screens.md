# Redesign: the screens
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: What every screen shows, its states and its files. [Behaviour](./redesign-behaviour.md) says what happens and the words, [design system](./design-system.md) how it looks, [core API](./redesign-core-api.md) which calls are behind it, [performance](./performance.md) how it stays fast, [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md) how the files work.
Verified: 2026-12-23 (against the code and the previews; not run on a phone)

## For every screen
Paths are under `app/src/main/kotlin/com/linkwell/app/ui/`. A screen is a function that gets lambdas from `Navigation.kt` (`open(key)` goes somewhere, `back()` leaves, an event that ends it has its own name) over a stateless `XxxContent(state, events)`, which has previews in light, dark and 200% text.

Unless its table says otherwise:
- **Loading** local data: draw the frame, nothing else, for the first moment; skeletons only for the first sync. Network work: `busy` on the button that started it, `SlowNote(busy)` near it.
- **Error**: in the field (`LwField.error`) or on the page when the person can fix it there, else snackbar with `friendlyError`. Input is never lost.
- **Offline**: everything local works; an action needing the network fails with the network sentence and stays ready to repeat.
- **Motion**: only the screen change from `Navigation.kt`, `Motion.expand/collapse` for lines that appear, `animateItem` in lists when not `Motion.reduced`.

## Shared helpers (use, don't copy)
| Need | Use |
|---|---|
| Errors, work with a busy button, counts, sizes, clipboard | `common/Ui.kt`: `friendlyError`, `Runner`, `WorkModel`, `plural`, `sizeText`, `clipOf(secret =)` |
| Any time or length of time | `common/Times.kt`: `shortTime`, `clockTime`, `dayAndTime`, `dateFormat`, `clock` |
| Online, last seen | `common/Presence.kt` |
| Password asked once, then the tapped action | `rememberAccountGate` (`auth/AccountGate.kt`) |
| Scan | `rememberCodeScanner(snackbar, onPhone, onChat)` (`qr/CodeScanner.kt`), the only scanner |
| Words of a message | `messageWords`, `DELETED_WORDS`, `LOCKED_WORDS`, `TOO_NEW_WORDS` (`chat/ChatItems.kt`) |
| Questions about clearing, leaving, removing, my own name | `clearWords`, `exitWords`, `RenameForMeDialog` (`chat/ChatInfoScreen.kt`) |
| Copies | one chat: `rememberChatExporter` (`chat/ChatExport.kt`); all: `rememberSaveAllChats` (`settings/SaveChats.kt`) |
| Markdown, also in a bubble | `MarkdownText` (`common/Markdown.kt`) |
| One sentence for the next opened chat | `ArrivalNote` (`../NavKeys.kt`) |
| Pictures | `common/ImageTools.kt` |

## Getting in, lock, AI chats
Files: `auth/*`, `intro/*`, `lock/*`, `agent/*`, `common/Ui.kt`, `../MainActivity.kt`.

**Start** `StartScreen(open)`: no top bar. `LinkWellMark` → `headlineLarge` "Private chats with people you know." → space → `ButtonStack`: Primary "I'm new" (SignUpKey), Secondary "I already use LinkWell" (SignInKey) → Text button "Scan a code"; below a hairline the small `LwLink` "Use an AI chat only" (AgentRoomsKey). Buttons in the bottom third. The launch animation is skipped when `Motion.reduced`.

**Sign up** `SignUpScreen(open, back)`: two steps in one screen, back goes to step 1 first. Step 1: `PageIntro`, `LwField` "Sign-up link" with Paste; the link is read for its server. Step 2: username, password (`password = true`), notice "Write your password down…", Primary "Create account" (never disabled: an empty field is marked). Errors in the field they belong to.

**Sign in** `SignInScreen(open, back)`: block 1 Primary "Scan from my other phone" + "Best: your chats open right away" (`onPhone` → `container.pair`, then `WorkingPane("Opening your chats")`). Block 2 under a hairline "Use my password": two fields, the locked-chats warning **above** the button, Secondary "Sign in". "Advanced" row reveals the server address. Unauthorized → "That username or password isn't right." under the password.

**Sign in again** `SignInAgainGate(useAnotherAccount, hidden)`: `LwDialog(dismissable = false)`: "Please sign in again" / "Your chats are safe on this phone." / password / Primary "Sign in" / Text "Use another account". `container.signInAgain`; `DifferentAccountException` → say whose chats these are.

**Password once** `AccountGate.kt`: `LwSheet` with one password field; after `container.addPassword` the action that was tapped runs.

**Sign-in cannot be read** `UnreadableSignInScreen`: in place of the start page while `container.unreadableSignIn` is set: "Your chats are still on this phone", "Try again", password and "Sign in" (only when `canSignIn`), last and quiet "Use another account" → the sign-out page. No sign-up, no phone scan.

**Lock** `LockGate`: mark, "LinkWell is locked", Primary "Unlock"; asks by itself once. Words from the spec.

**AI chats** `AgentRoomsScreen`: rows `LwRow` with `Avatar(kind = Agent)`, status and "Ends …"; ⋮ on each row (Remove); bottom Primary "Start an AI chat"; row "Join with a code or link". Start: optional topic → `NumberedSteps` with "Copy invitation" → waiting. **AI chat** `AgentRoomScreen`: `ChatTopBar` (squared avatar), always visible two lines "Not private: LinkWell can read AI chats." and "Ends tomorrow at 14:05" with "Keep longer" at the right (large text: one short line, Keep longer is in ⋮), bubbles (longer answers of the AI laid out by `MarkdownText`) and composer from the components, ⋮: invite, end, remove. **Join** `AgentJoinScreen(link, back, joined)`: `closes`, preview, name, Primary "Join".

| State | |
|---|---|
| Empty (AI chats) | `EmptyState` with "Start an AI chat" |
| Offline | Start and Join fail in place; stored AI chats stay readable |
| Ended | `ComposerPanel("This AI chat has ended.")` instead of the composer |

## Home, new chat, codes
Files: `chats/*`, `qr/*`, `share/*`.

**Home** `ChatListScreen(open, archived, back)`, top to bottom: `HomeTopBar("Chats")` with "You" and my photo → YouKey; `SearchField`; `ConnectionLine(connection.line, refreshNow)`; at most one `Notice` (update, "Open LinkWell to get messages" after the first chat, or "Your chats are only on this phone" from three chats); `FilterToggle`s Unread and Groups from 10 chats; row "AI chats · 1 active" only while one is active or unread; `ChatListRow`s; "Archived" after the last one; `FloatingAction("New chat")`, only its icon while scrolling down. Pull to refresh → `sync.refreshAndWait()`, then "Checked just now". Pictures: `HomePreviews.kt`.
- Waiting row: title "New chat", `waiting = true`, tap → `ChatCodeKey(chatId)`. Draft shows even without messages.
- Long-press: `LwSheet` titled with the name: pin, mark unread, rename for me, archive, chat info.
- New chat sheet: three `SheetRow`s with details, with `caps.userInvites` a fourth "Invite someone new" (InviteKey), hairline, "Connect something else" which swaps the sheet to "AI agent" (AgentRoomsKey) and "Computer" (ComputerSetupKey). My code and New group go through the account gate; scanning does so on Start chat.
- Search results: `SectionTitle` "People and groups", then "Messages"; tap → `ChatKey(id, focus)`.
- Archived: `LwTopBar("Archived")`, the same list, no floating button.

**Invite someone new** `InviteScreen(back)` (hidden without `caps.userInvites`): what a link does, how many are left, "Not used yet" with Take back, Primary "Make an invite" → the code of the link with Primary "Send the link". Also reached by a link under my code and a group's code.

**Join question** `JoinChatScreen(link, open, back, joined)`: `closes`; signed in: avatar, "Chat with Priya?" or "Join Goa trip?", Primary "Start chat" (through the account gate). Signed out: "Priya wants to chat with you" and `accountFirst` with the two ways in. Already a member: `joined` at once. Own code, used, approval needed, other server: `PageIntro` with the sentence and one button.

**Codes** `MyCodeScreen`, `ChatCodeScreen`, `PhoneCodeScreen`: `closes`; `PageIntro` → `CodeFrame` (spinner inside until ready) → what to tell the other person → live line. Brightness up while visible. Person: `directCode()` + `watchJoins`, on join haptic, "Priya joined", then `joined`. Group: count with Primary "Done" → `openChat`. A direct chat's `ChatCodeScreen` behaves like Person. Phone: countdown to `PhoneCode.expiresAt`, then "Make a new code". Offline: the frame holds the network sentence and "Try again".

**New group** `NewGroupScreen(back, created)`: one field, Primary "Create group".

**Share picker** `SharePickerScreen(content, back, picked)`: quote of the text, search, `LwRow`s; when `content.forward`, a last row "Another app". The text becomes the draft; nothing is sent.

| State | |
|---|---|
| First sync | `SkeletonRows`, never the empty state |
| Empty home | `EmptyState` "No chats yet": Primary "Show my code", Secondary "Scan a code"; no floating button |
| No search hits | the sentence of 4.7 |
| Locked chat in the list | preview "This phone can't open this chat yet" with a lock icon |

## Conversation
Files: `chat/ChatScreen.kt`, `ChatMenu.kt`, `ChatItems.kt`, `MessageBubble.kt`, `MediaContent.kt`, `MediaPlayback.kt`, `FileActions.kt`, `SendPreviewScreen.kt`, `common/Presence.kt`. `chat/Composer.kt`, `chat/MessageActions.kt`, `chat/UnlockSheet.kt`, `chat/ConversationModel.kt`, `chat/MessageList.kt`, `chat/ChatDraft.kt`.

**Chat** `ChatScreen(chatId, focus, open, back)`: `ChatTopBar` (tap → ChatInfoKey; video, call, ⋮) → messages on the wallpaper → floating composer. Pictures: `ChatPreviews.kt`.
- Use `ChatWindow`, `enterChat`/`leaveChat`; open at `UnreadStart` with `UnreadDivider`.
- Locked messages: one `ChatNote` with a lock per run of them (`ChatItem.Locked`), a tap opens the Unlock sheet.
- Bubble: `Bubble { BubbleText(richText, mine, above = { SenderName; BubbleQuote }) { BubbleMeta } }`. With a photo: `Bubble(flush = true)`, `MediaFrame`, then `BubbleText(modifier = Modifier.fillMaxWidth())` so the time sits right. `BubbleNote` for "Not sent yet. Keep LinkWell open to send it." and "Not sent. Tap to try again".
- A photo, file or voice message on its way: percent ring and X (`engine.uploads`, `cancelUpload`); one that waits has only the X. Too late: "Already sent".
- Composer: `ComposerButton(Add)` → plain sheet (photos, file); `ComposerField` with the camera in it while empty; right button is mic, or send when there is text. Voice: `RecordingBar`; hold the mic (letting go stops) or tap it. Back with a recording asks "Delete recording?". Reply and edit: `ComposerContext`. Computer chats: `CommandBar` above.
- ⋮: Search, Photos and files, Add people (group, ChatCodeKey), Wallpaper, Chat info, Leave (never for an owner). Search swaps the top bar for `FindBar`.
- Long-press: `ReactionPicker`, then rows reply, star, copy, forward (`shareKey(text, forward = true)`), edit, delete. Delete → `DeleteMessageDialog`; "only for me" → `deleteWithUndo` + `offerUndo`.
- Swipe right to reply, `Motion.settle()` back, haptic at the threshold.

**Unlock sheet**: `ComposerPanel("This phone can't open this chat yet.", action = "Unlock")` → three choices of 4.9: `rememberCodeScanner(onChat = joinChat)`, `rememberCodeScanner(onPhone = unlockFromPhone)`, link "Type a chat key" → `ChatPrivacyKey(chatId, enterKey = true)`. Re-check through `hasKey(chatId)`.

**Send preview** `SendPreviewScreen(chatId, content, back, sent)`: `closes`; photos in `Removable`, or `FileTile`; caption field; Primary "Send". Opened with `sendPreviewKey(chatId, SendContent(...))`. Prepare in `AppScope`, then `sent()`.

| State | |
|---|---|
| Empty | `ChatNote` with the privacy sentence, Secondary "Say hi 👋" |
| Locked | panel above; readable messages stay |
| Can read, can't write · no longer in chat | `ComposerPanel` with the sentence |
| Not encrypted | "Not private" in the subtitle |
| Offline | composer works; call button shows the sentence of 4.5 with "Send a message" |

## Chat info, key, media, calls
Files: `chat/ChatInfoScreen.kt`, `ChatPrivacyScreen.kt`, `InfoPreviews.kt`, `WallpaperScreen.kt`, `Wallpapers.kt`, `MediaFilesScreen.kt`, `PhotoViewerScreen.kt`, `StarredScreen.kt`, `ChatExport.kt`, `calls/*`.

**Chat info** `ChatInfoScreen(chatId, open, back, closeChat)`: hero avatar and name (rename), presence → "Show code", in a group "Add people" (every chat I may invite to) → Photos and files, Starred, Wallpaper → people (group; ⋮ on a row: remove) → "Set up the computer again" when `flows.computerOf` finds one → Privacy (one plain sentence, ChatPrivacyKey) → Save a copy, Delete messages from this phone → exactly one of Leave, End this chat, Remove from this phone by `chatExit` (none while null). After it: `closeChat`.
**Privacy** `ChatPrivacyScreen(chatId, enterKey, open, back)`: what is private and what the server sees; "Advanced" reveals show, copy (sensitive clipboard), enter (`mono` field), key history, "Make a new chat key" → `ChatCodeKey(chatId, justMade = true)`; on servers with `key-id` only for the chat's owner while connected, because a key others cannot recognise as current locks people out. The key hides again when leaving.
**Photos and files**: `FilterToggle`s Photos, Files; grid with 2 dp gaps, plain rows. **Viewer**: black, pinch, save, share. **Starred**: messages with chat name and date; tap → `ChatKey(id, focus)`. **Wallpaper**: preview strip with two bubbles, plain swatches; new defaults fit paper and leaf, stored names must still load.
**Call** `CallOverlay`: `CallColors.background`; `CallHeader`; `CallControls` (Mute, Camera, Speaker); End alone, bottom centre; incoming: Decline and Answer. One line of why before the first microphone request. Unreachable: "Send a message" (puts "I tried to call you" into an empty composer). Refused camera: go on with voice.

| State | |
|---|---|
| Empty | Photos: "No photos or files yet". Starred: "Nothing starred yet" and how to star |
| Offline | info shows what is stored; network actions fail in place |
| Locked | Privacy says so and offers "Type a chat key" |

## You, settings, computer
Files: `settings/*`, `common/Markdown.kt`, `chat/ControlCards.kt`, `chat/ControlBar.kt`.

**You** `YouScreen`: `LwTopBar("You")`, photo and name (tap: change, remove) → `SettingSection`s: Add another phone, My phones, Starred messages, AI chats · Look and text size, Privacy and lock, Photos and storage · Help, Advanced, About and updates · Sign out (danger, opens).
**Add another phone**: three `NumberedSteps`, what comes over, Primary "Show code" (account gate) → PhoneCodeKey. **My phones**: `flows.devices()` and app sessions; computers get their own icon; "Sign out this phone" says in two lines what stops, the rest under "More" (core API, Lost phone); needs the account gate.
**Look**: `ChoiceDialog` for theme and text size with a live bubble sample, wallpaper, Enter key sends. **Privacy and lock**: lock, delay, hide in screenshots, what LinkWell can see. **Storage**: auto-download, total, chats sorted by size, delete per chat with scope, "Save my chats". **Advanced**: server address, connect a computer, encryption facts. **About and updates** `UpdateScreen(back)`.
**Help** `HelpScreen(topic, back)`: five questions that open in place; `topic` starts open.
**Sign out** `SignOutScreen`: counts from `localCounts()`, unsent messages named, Secondary "Add another phone first" and "Save my chats", then Danger "Sign out and delete"; the offline sentence.
**Connect a computer** `ComputerSetupScreen(chatId, back, openChat)`: name → `NumberedSteps` with address, one-time code counting down to `setup.expiresAt` ("Make a new code" when it ran out, same chat), chat key, phone id, each with a sensitive Copy → "Open chat". With a `chatId` it sets up the computer of that chat again. The result stays in a ViewModel, never saved state.

| State | |
|---|---|
| My phones loading, offline | `SkeletonRows(2)`; then the sentence with "Try again" |
| Storage empty | "No photos or files on this phone" |

## Decisions
- 2026-12-23 Code screens make their own codes instead of receiving them, so no code passes through navigation.
- 2026-12-23 The page for an unreadable sign-in is not a destination: it stands in place of the whole signed-out stack, so no code or link can open a sign-up behind it.
- 2026-12-23 Undo of "delete only for me" shows for 8 s (longer with accessibility settings), in step with the core window (replaces 2026-12-23 about 4 s: too short for the tester). Star and archive keep the usual short bar.

## Related
- [root](../_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [app notes](../app/src/main/kotlin/com/linkwell/app/_CONTEXT.md), [design system](./design-system.md), [behaviour](./redesign-behaviour.md), [core API](./redesign-core-api.md), [performance](./performance.md)
