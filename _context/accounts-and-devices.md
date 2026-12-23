# Accounts, devices and sessions
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How this phone gets and keeps its identity on the hub. Long-lived device token for messages; an app session token (new hubs) or a short cookie session (old hubs) for managing chats.
Verified: 2026-12-23

## How it works
1. Capabilities first: [AppContainer](../app/src/main/kotlin/com/linkwell/app/AppContainer.kt) reads `GET /capabilities` (no auth) into [HubCapabilities](../core/src/main/kotlin/com/linkwell/core/hub/HubCapabilities.kt). 404 = old hub (all new flags off); unreachable = old flow for now, retried later.
2. Sign in ([AccountFlows.signIn](../core/src/main/kotlin/com/linkwell/core/account/AccountFlows.kt)):
   - `caps.appSessions` (feature `app-sessions`): `POST /auth/app-login {username,password,label}` → `hubs_` token. Every account route then gets `Authorization: Bearer hubs_...`, no cookie, no CSRF ([OkHttpHub](../core/src/main/kotlin/com/linkwell/core/hub/OkHttpHub.kt) `account()`). The password is NOT stored.
   - old hub: `POST /auth/login` (cookie + CSRF), password kept to reopen the 8-hour session.
   - Then `POST /devices`, `POST /credentials` (365-day device token, device:read/write, channel:read/publish), assign the device to every chat of the account. If this fails after app-login, the app session is logged out again.
   - Sign-up: `auth/signup` (cookie), then on new hubs logout + app-login.
3. [Identity](../core/src/main/kotlin/com/linkwell/core/account/Identity.kt) (server, deviceId, device token, username, appToken or password) is stored by [SecureStore](../app/src/main/kotlin/com/linkwell/app/data/SecureStore.kt) (Android Keystore AES-GCM). `canManage` = has appToken or password.
4. Messages use only the device token (`DeviceApi`).
5. Managing (create chat, invite, join, add device, leave, list/revoke app sessions) goes through `AccountFlows.withSession`:
   - app token: one call; a 401 calls `onAccountSignedOut` → `AppContainer.signedOutByHub` → [SignInAgainGate](../app/src/main/kotlin/com/linkwell/app/ui/auth/SignInAgain.kt) asks for the password in place and calls `signInAgain`. No re-login by itself.
   - old hub: logs in lazily with the stored password, once more after a 401.
6. Upgrade: on each app start `AppContainer.refreshHub` trades a stored password for an app token once the hub has `app-sessions` (`AccountFlows.upgradeToAppToken`), then forgets the password. A 401 there asks to sign in again.
7. Settings shows "Signed-in phones" (`GET /auth/app-sessions`) and can sign another phone out (`DELETE /auth/app-sessions/{id}`).
8. Sign out ([AppContainer.signOut](../app/src/main/kotlin/com/linkwell/app/AppContainer.kt) → `AccountFlows.signOut`): `POST /devices/me/sign-out` with the device token (feature `device-sign-out`; disables the device, frees its slot), then `POST /auth/logout` with the app token, then wipe identity, chat keys and the database. Hub steps are best effort.
9. A 401 on the device token also sets `signedOutByHub`.

## Why it is this way
- Owner's hub update 2026-12-18 (see `/home/neel/commut/mobile-bridge/HUB-UPDATES.md`): app tokens last 365 days (60 days idle; end on logout or password change), so no password needs to live on the phone.
- Production lacks the new features until the owner releases them: every new path is behind a `HubCapabilities` flag, old flow kept.
- A new hub device is still created on every sign-in; sign-out now disables it so it stops counting toward the 50-device cap (old hubs: old devices pile up).

## Careful
- Admin accounts cannot own devices or chats on the hub: sign in with a `user` account.
- App session `label` must be 1-60 chars (`AccountFlows.label`).
- The app token works only as a bearer; `appLogin` clears any cookie session so the hub never sees both.
- Members (not only owners) may assign their own devices to a channel; the hub checks the device owner is a member.
- `PUT /devices/{id}/channels/{channelId}` must be sent without a body (an empty JSON body is a 400).
- Sign-out while offline wipes the phone but leaves the device active on the hub.
- Session ended by the hub: `AppContainer.signInAgain` (same account, same device id, nothing lost). A phone added by QR gets account access with `addPassword`. See [redesign core API](./redesign-core-api.md).
- Lost phone: `flows.disableDevice` stops its device token; its account session is separate (`revokeAppSession`).
- Chats here but the sign-in unreadable: `AppContainer.unreadableSignIn`; signing in again as the same account keeps everything, another account is refused. See [redesign core API](./redesign-core-api.md).
- Every pairing code needs its own hub device. `AccountFlows.tidy` switches off those nobody used; without it they fill the 50-device limit.

## Related
- [redesign core API](./redesign-core-api.md), [QR links](./qr-links.md), [sync](./sync.md), [core/account notes](../core/src/main/kotlin/com/linkwell/core/account/_CONTEXT.md), [core/hub notes](../core/src/main/kotlin/com/linkwell/core/hub/_CONTEXT.md)
