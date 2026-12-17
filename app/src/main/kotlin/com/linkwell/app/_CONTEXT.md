# app/.../com/linkwell/app
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: App entry points and wiring.
Connects to: [app note](../../../../../../_CONTEXT.md), [accounts topic](../../../../../../../_context/accounts-and-devices.md).
Verified: 2026-12-17

## Files
### [LinkWellApp.kt](./LinkWellApp.kt)
- Does: Application; creates `AppContainer` and installs `ForegroundSync`. `Context.app` helper.
### [AppContainer.kt](./AppContainer.kt)
- Does: owns `SecureStore`, Room db, `RoomChatStore`, `SecureChatKeys`, and the signed-in `session` (`Session` = identity + `OkHttpHub` + `ChatEngine` + `AccountFlows`). `signIn`, `signUp`, `pair`, `signOut` (wipes keys, identity, db). `openChatId`, `signedOutByHub`.
- Used by: every screen via `LocalContext.current.app.container`; [ForegroundSync](./sync/ForegroundSync.kt).
### [Navigation.kt](./Navigation.kt)
- Does: Navigation 3 keys (`ChatsKey`, `ChatKey`, `QrKey`, `SettingsKey`) and `AppNavigation` (sign-in when no session; signed-out dialog; back stack per identity).
- Careful: to add a screen add a `@Serializable` key and an `entry<>` here.
### [MainActivity.kt](./MainActivity.kt)
- Does: edge-to-edge Compose host with `LinkWellTheme`.
