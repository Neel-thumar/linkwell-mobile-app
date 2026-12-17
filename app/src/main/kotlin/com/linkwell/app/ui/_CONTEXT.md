# app/.../ui
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Compose screens. Each subfolder is one screen; shared helpers in `common`.
Connects to: [app package](../_CONTEXT.md).
Verified: 2026-12-17

## Files
### [auth/SignInScreen.kt](./auth/SignInScreen.kt)
- Does: sign in, sign up with invite link, "Scan QR from my other phone" (pairing), server field (hidden by default).
### [chats/ChatListScreen.kt](./chats/ChatListScreen.kt)
- Does: chat list (Room `chatRows`), sync status in the top bar, + sheet: New chat, New group, Scan QR (join with preview), Add a device.
- Careful: `showInvite` is a suspend function called inside `runner.run`; a nested `run` would be dropped by the busy guard.
### [chat/ChatScreen.kt](./chat/ChatScreen.kt)
- Does: messages (reverse list), bubbles with reply quote, edited, ticks (🕓, ✓, ✓✓, failed/retry), reactions; long press: react, reply, copy, edit, delete for everyone, delete for me; menu: invite QR, members, leave. Sets `openChatId` while visible; loads older at the top.
### [qr/Qr.kt](./qr/Qr.kt), [qr/QrScreen.kt](./qr/QrScreen.kt)
- Does: `QrCode` composable (ZXing), `scanQr` (Google code scanner), full-screen QR with hint and Done/Open chat.
### [settings/SettingsScreen.kt](./settings/SettingsScreen.kt)
- Does: account/device/server info, Add a device, Sign out (wipes the phone).
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope` (work that outlives a screen), `friendlyError`, `Runner`/`rememberRunner`, time formatting.
### [theme/](./theme/Theme.kt)
- Does: Material 3 theme from the template (`LinkWellTheme`).
