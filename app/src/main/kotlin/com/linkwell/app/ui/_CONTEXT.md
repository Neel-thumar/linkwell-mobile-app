# app/.../ui
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Compose screens and the LinkWell design system. Each screen folder is one screen; shared pieces live in `theme` and `components`.
Connects to: [app package](../_CONTEXT.md), [design topic](../../../../../../../../_context/design-system.md), [local chat features](../../../../../../../../_context/local-chat-features.md).
Verified: 2026-12-20

## Files
### [theme/](./theme/Theme.kt)
- Does: `Color.kt` palette (Iris brand, neutrals, `BrandGradient`, `HeroGradient`, avatar and sender colours), `Type.kt` (Inter variable font, `res/font/inter.ttf`), `Theme.kt` (`LinkWellTheme`, light/dark schemes, shapes, extra colours via `LinkWellTheme.colors`).
- Careful: no dynamic colour on purpose (brand look). Every colour comes from here.
### [components/](./components/Components.kt)
- Does: `Icons.kt` (`LwIcons`, Material Symbols Rounded vectors `res/drawable/ic_*.xml`), `Components.kt` (`Avatar`, `LinkWellMark`, `GradientButton`, `TonalButton`, `LwTextField`, `StatusPill`, `EmptyState`, `BubbleArt`, `SectionCard`, `SettingRow`).
- Also `Common.kt`: `ScreenHeader`, `SheetAction`, `TextInputDialog`, `richText` (links + search highlight), `OnlineDot`, `ActionColors`, `ActionCircle` (round gradient action), `ActionRow`. `Components.kt` `PeerAvatar` (profile photo or initials). See [design system](../../../../../../../../_context/design-system.md) menu rules.
- Careful: add icons with `tools/fetch_icons.py <name>`; do not add material-icons-extended (heavy build).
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
- Does: `ChatScreen.kt` (video and voice call buttons in the top bar of direct chats on hubs with `video-calls`/`calls`, asks microphone (+ camera) first; in a chat whose script sent a `hello`: command bar, `/commands`, dangerous or needsAuth commands ask for the phone lock first via `confirmWithDeviceLock`; top bar → Chat info; in-chat search bar with "n of m" and up/down; `focus` jumps to and flashes a message; per-chat draft saved to `chat_prefs`; list with SYSTEM notes; composer (Enter sends optional); long-press sheet: reactions, reply, star, copy, forward (→ ShareKey), share (Android sheet), edit, delete), `ControlCards.kt` (cards for script messages: reply with Copy/Show more/Load more, confirm with countdown, menu, form, job with progress/Stop/View log; chips for what the phone sent), `ControlBar.kt` (command buttons above the composer from the script's `hello`, `/` autocomplete, All-commands sheet, `collapseJobCards`, `answeredCards`, `parseSlash`), `ScriptSetupScreen.kt` (after "My computer or script": server, pairing code, chat key, phone device id, each with a sensitive Copy), `ChatKeyScreen.kt` (Chat info > encryption row: show/copy key (sensitive clip), enter a key, change the key; old keys kept), `ChatInfoScreen.kt` (rename for me, group name for everyone, pin, invite QR, encryption, members (owner taps a member: read only / allow to send / remove), delete group for everyone (owner) or leave (member) or remove from this phone (gone chats), starred, export as .txt via the system file picker, clear history, archive, leave), `StarredScreen.kt` (one chat or all), `ChatExport.kt` (`exportText`, tested; `rememberChatExporter`), `ChatMenu.kt` (⋮ dropdown), `Wallpapers.kt` + `WallpaperScreen.kt`, `MediaFilesScreen.kt`, `PhotoViewerScreen.kt`, files UI `MediaContent.kt`/`MediaPlayback.kt` (VoicePlayer, VoiceRecorder)/`FileActions.kt` (see [files](../../../../../../../../_context/files.md)), presence line in the header (`common/Presence.kt`, tested), `MessageBubble.kt` (`MessageRow`: grouped bubble shapes, gradient own bubbles, reply quote, ticks, reactions, swipe-right-to-reply with haptics; `DayChip`, `EncryptedNotice`), `ChatItems.kt` (`buildChatItems`: day headers and sender runs, pure and unit tested).
- Careful: the list is `reverseLayout`; items are built oldest-first then reversed. Auto-scroll only when already at the bottom or when I sent.
### [qr/Qr.kt](./qr/Qr.kt), [qr/QrScreen.kt](./qr/QrScreen.kt)
- Does: `QrCode` (ZXing), `scanQr` (Google code scanner); QR screen on the hero gradient, white card with avatar, max screen brightness while shown.
### [settings/SettingsScreen.kt](./settings/SettingsScreen.kt)
- Does: profile header with photo (pick, upload to `PUT /devices/me/avatar`, remove), Add a device, wallpaper, message text size, auto-download, Starred and Storage links, Theme, Enter sends, App lock (+ lock delay), Screen privacy, "Signed-in phones" (app sessions; sign another phone out; shown only with an app token), security/server/info rows, sign out. `UpdateScreen.kt`: current version, check for updates, what's new (`common/Markdown.kt`), download and install. `StorageScreen.kt`: database size, per-chat size estimate and message count, clear per chat.
### [lock/AppLock.kt](./lock/AppLock.kt)
- Does: `AppLock` (locked at start and after `lockAfter` in background, via ProcessLifecycleOwner) and `LockGate` (lock screen; platform `BiometricPrompt` with biometrics or screen lock; Android 8 uses the keyguard confirm screen). `confirmWithDeviceLock(context, title, subtitle, onResult)`: the same prompt for risky actions (dangerous script commands): true when confirmed or when the phone has no lock to ask; false if cancelled or the prompt cannot start.
- Careful: needs a secure lock screen; if the phone loses it, the gate unlocks instead of trapping the user. No androidx.biometric dependency on purpose.
### [share/](./share/ChatShortcuts.kt)
- Does: `ChatShortcuts` (top 4 chats as dynamic, long-lived shortcuts: launcher long-press and direct share; ids `chat:<id>`), `SharePickerScreen` (pick a chat for shared/forwarded text; it becomes the draft, never sent unseen).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError`, `Runner`/`rememberRunner`, time formatting.

## Open items
- Light theme and the sign-in screen redesign are not yet checked on a device (the owner's phone uses dark mode).
- Ideas not built: typing indicators (need WebSocket), multi-select, widget, two-pane layout, video playback.
- In-chat search scans only messages loaded on this phone (all local history), not older hub pages not yet fetched.
