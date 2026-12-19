# app/.../com/linkwell/app
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: App entry points and wiring.
Connects to: [app note](../../../../../../_CONTEXT.md), [accounts topic](../../../../../../../_context/accounts-and-devices.md).
Verified: 2026-12-19

## Files
### [LinkWellApp.kt](./LinkWellApp.kt)
- Does: Application; creates `AppContainer`, installs `ForegroundSync`, the [update manager](./update/_CONTEXT.md) (`app.updates`) and the app lock ([AppLock](./ui/lock/AppLock.kt)). `Context.app` helper.
### [AppContainer.kt](./AppContainer.kt)
- Does: owns `SecureStore`, Room db, `RoomChatStore`, `SecureChatKeys`, and the signed-in `session` (`Session` = live `identity` + live `caps` + `OkHttpHub` + `ChatEngine` + `AccountFlows`). `signIn`/`signUp`/`pair` read `/capabilities` first; `refreshHub` (called by sync on each start) updates caps and upgrades a stored password to an app token; `signOut` (device sign-out, logout, then wipes keys, identity, db). `openChatId`, `signedOutByHub` (device token or app session 401), `prefs` ([AppPrefs](./data/AppPrefs.kt)), `pendingShare`/`pendingOpenChat` (set by MainActivity from intents), `clearHistory(chatId)` (local only), `agents` (core `AgentRooms`), `pendingAgentLink`, `freshAgentInvite`, `agentHub()`, `avatars` ([AvatarCache](./data/AvatarCache.kt)), `media` ([AppMediaStore](./data/AppMediaStore.kt)), `autoFetch` policy, `deleteChatLocally`. Session builds ChatEngine with media + transfer (OkHttpHub) + autoFetch. Sign-out also removes chat shortcuts.
- Careful: `Session.identity`/`caps` are `@Volatile var`s read through lambdas by hub, engine and flows; never capture them by value. See [accounts topic](../../../../../../../_context/accounts-and-devices.md).
- Used by: every screen via `LocalContext.current.app.container`; [ForegroundSync](./sync/ForegroundSync.kt).
### [Navigation.kt](./Navigation.kt)
- Does: Navigation 3 keys (`ChatsKey`, `ChatKey(chatId, focus)`, `ChatInfoKey`, `StarredKey`, `ArchivedKey`, `StorageKey`, `ShareKey`, `QrKey`, `SettingsKey`, `AgentRoomsKey`, `AgentRoomKey`, `AgentJoinKey`, `MediaKey` (photo viewer), `WallpaperKey`, `MediaFilesKey`, `UpdateKey`; `agentEntries` and `GuestAgentNavigation` for signed-out use) and `AppNavigation` (sign-in when no session; signed-out dialog; back stack per identity; routes `pendingShare`/`pendingOpenChat` to a chat or the share picker).
- Careful: to add a screen add a `@Serializable` key and an `entry<>` here.
### [MainActivity.kt](./MainActivity.kt)
- Does: edge-to-edge Compose host: theme from `AppPrefs.theme`, FLAG_SECURE + no Recents screenshot when "Screen privacy" is on, `IntroGate { LockGate { AppNavigation } }`. `handle(intent)`: shared text, direct-share shortcut id, launcher shortcut extra, agent-room links (then clears `intent.data`, a one-time secret).
