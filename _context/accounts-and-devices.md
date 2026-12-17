# Accounts, devices and sessions
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How this phone gets and keeps its identity on the hub. Long-lived device token for messages; short account session only for managing chats.
Verified: 2026-12-17

## How it works
1. Sign in ([AccountFlows.signIn](../core/src/main/kotlin/com/linkwell/core/account/AccountFlows.kt)): `POST /auth/login` (cookie + CSRF), `POST /devices` (name "LinkWell · <maker> <model>"), `POST /credentials` (365-day token, scopes device:read/write, channel:read/publish), then assign the device to every chat the account is in.
2. The [Identity](../core/src/main/kotlin/com/linkwell/core/account/Identity.kt) (server, deviceId, token, username, password) is stored encrypted by [SecureStore](../app/src/main/kotlin/com/linkwell/app/data/SecureStore.kt) (Android Keystore AES-GCM).
3. Messages use only the bearer token ([OkHttpHub](../core/src/main/kotlin/com/linkwell/core/hub/OkHttpHub.kt) `DeviceApi`).
4. Managing (create chat, invite, join, add device, leave) opens the account session on demand with the stored password and re-logs in once on 401 (`AccountFlows.withSession`).
5. A 401 on the device token sets `AppContainer.signedOutByHub`; the UI asks the user to sign in again.
6. Sign out deletes identity, chat keys and the whole local database.

## Why it is this way
- Hub account sessions last 8 hours (`sessionCookieMaxAgeSeconds` in `commut/apps/api/src/http/context.ts`), device tokens up to 365 days. Using the token for messages keeps the app working without re-login.
- The password is kept (encrypted) so chat management needs no re-typing. Trade-off accepted for v1; replace when the hub offers refresh tokens or long app sessions.
- A new hub device is created on every sign-in; old ones remain in the account's device list (cap: 50 devices per account by default).

## Careful
- Admin accounts cannot own devices or chats on the hub: sign in with a `user` account.
- Members (not only owners) may assign their own devices to a channel; the hub checks the device owner is a member.
- `PUT /devices/{id}/channels/{channelId}` must be sent without a body (an empty JSON body is a 400).

## Related
- [QR links](./qr-links.md), [sync](./sync.md), [core/account notes](../core/src/main/kotlin/com/linkwell/core/account/_CONTEXT.md)
