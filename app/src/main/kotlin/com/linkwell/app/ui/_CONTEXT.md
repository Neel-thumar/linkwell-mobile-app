# app/.../ui
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Compose screens and the LinkWell design system. Each screen folder is one screen; shared pieces live in `theme` and `components`.
Connects to: [app package](../_CONTEXT.md), [design topic](../../../../../../../../_context/design-system.md).
Verified: 2026-12-18

## Files
### [theme/](./theme/Theme.kt)
- Does: `Color.kt` palette (Iris brand, neutrals, `BrandGradient`, `HeroGradient`, avatar and sender colours), `Type.kt` (Inter variable font, `res/font/inter.ttf`), `Theme.kt` (`LinkWellTheme`, light/dark schemes, shapes, extra colours via `LinkWellTheme.colors`).
- Careful: no dynamic colour on purpose (brand look). Every colour comes from here.
### [components/](./components/Components.kt)
- Does: `Icons.kt` (`LwIcons`, Material Symbols Rounded vectors `res/drawable/ic_*.xml`), `Components.kt` (`Avatar`, `LinkWellMark`, `GradientButton`, `TonalButton`, `LwTextField`, `StatusPill`, `EmptyState`, `BubbleArt`, `ActionTile`, `SectionCard`, `SettingRow`).
- Careful: add icons with `tools/fetch_icons.py <name>`; do not add material-icons-extended (heavy build).
### [intro/](./intro/_CONTEXT.md)
- Does: launch animation and first-open welcome pages (`IntroGate` wraps the app in MainActivity).
### [auth/SignInScreen.kt](./auth/SignInScreen.kt)
- Does: gradient hero + card: Sign in / Join with invite tabs, password toggle, "Scan from my other phone" (pairing), editable server row.
### [chats/ChatListScreen.kt](./chats/ChatListScreen.kt)
- Does: large title, scan + settings actions, sync status pill, search, rows (gradient avatar, lock, ticks, unread badge), extended "New" FAB, 2x2 action sheet, empty state, group-name and join dialogs.
- Careful: `showInvite` is a suspend function called inside `runner.run`; a nested `run` would be dropped by the busy guard.
### [chat/](./chat/ChatScreen.kt)
- Does: `ChatScreen.kt` (top bar with avatar and members, list, jump-to-latest, composer with reply/edit banner, long-press sheet with reactions, members sheet, leave), `MessageBubble.kt` (`MessageRow`: grouped bubble shapes, gradient own bubbles, reply quote, ticks, reactions, swipe-right-to-reply with haptics; `DayChip`, `EncryptedNotice`), `ChatItems.kt` (`buildChatItems`: day headers and sender runs, pure and unit tested).
- Careful: the list is `reverseLayout`; items are built oldest-first then reversed. Auto-scroll only when already at the bottom or when I sent.
### [qr/Qr.kt](./qr/Qr.kt), [qr/QrScreen.kt](./qr/QrScreen.kt)
- Does: `QrCode` (ZXing), `scanQr` (Google code scanner); QR screen on the hero gradient, white card with avatar, max screen brightness while shown.
### [settings/SettingsScreen.kt](./settings/SettingsScreen.kt)
- Does: profile header, Add a device, "Signed-in phones" (app sessions; sign another phone out; shown only with an app token), security/server/info rows, sign out.
### [common/Ui.kt](./common/Ui.kt)
- Does: `AppScope`, `friendlyError`, `Runner`/`rememberRunner`, time formatting.

## Open items
- Light theme and the sign-in screen redesign are not yet checked on a device (the owner's phone uses dark mode).
- Ideas not built: typing indicators (need WebSocket), message search inside a chat, media.
