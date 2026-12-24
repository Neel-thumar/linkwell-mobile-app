# Accounts, devices and sessions
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How this phone gets and keeps its identity on the hub. Long-lived device token for messages; an app session token (new hubs) or a short cookie session (old hubs) for managing chats.
Verified: 2026-12-24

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
7. Linking (`caps.sessionDevice`): the hub does not know which device an app session runs as until the app says so. `AppContainer.linkSoon` → `AccountFlows.linkDevice` (`PUT /auth/app-sessions/current/device`) runs in the background after every new app session (sign-in, sign-up, sign in again, password once, upgrade) and at every start until `Identity.linked` is true. A new `appToken` always starts unlinked.
8. "My phones" ([PhoneList](../app/src/main/kotlin/com/linkwell/app/ui/settings/PhoneList.kt)) lists devices and `GET /auth/app-sessions`. Signing one out (`AccountFlows.signOutPhone`): disable the device; that ends a linked session too. Sessions with `deviceId` null (older app) are still matched by name and ended one by one (`DELETE /auth/app-sessions/{id}`).
9. Sign out ([AppContainer.signOut](../app/src/main/kotlin/com/linkwell/app/AppContainer.kt) → `AccountFlows.signOut`): `POST /devices/me/sign-out` with the device token (feature `device-sign-out`; disables the device, frees its slot), then `POST /auth/logout` with the app token, then wipe identity, chat keys and the database. Hub steps are best effort; for a linked session the logout answers 401, which is normal.
10. A 401 on the device token also sets `signedOutByHub`.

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
- Lost phone: always `flows.signOutPhone`. `disableDevice` alone leaves an unlinked account session alive, and that can turn the device on again.
- A failed link is silent, also a 401: nobody asked for it, so it must not bring up the password question at a start.
- Chats here but the sign-in unreadable: `AppContainer.unreadableSignIn`; signing in again as the same account keeps everything, another account is refused. See [redesign core API](./redesign-core-api.md).
- Every pairing code needs its own hub device. `AccountFlows.tidy` switches off those nobody used; without it they fill the 50-device limit.

## Inviting a new person (`caps.userInvites`, app session)
1. [InviteScreen](../app/src/main/kotlin/com/linkwell/app/ui/qr/InviteScreen.kt) → `AccountFlows.newSignUpInvite` (`POST /auth/invites`) → link `<server>/signup#hubi_…`: one use, 7 days. 403 = off or paused, 409 = none left. `signUpInvites` lists the open ones and how many are left, `takeBackSignUpInvite` ends one. The limit counts used and open invites.
2. The hub gives a token once. It is kept encrypted (`SecureSignUpTokens`, entries `signup:<id>`) so the link can be shown again, and dropped when the invite is used, ended or taken back. Invites from elsewhere can only be taken back.
3. The friend: with the app, a tapped link (App Link `/signup`, release app and production host only) or a scanned one goes to `AppContainer.pendingSignUp` → [SignUpScreen](../app/src/main/kotlin/com/linkwell/app/ui/auth/SignUpScreen.kt) step 2; pasting works too, also the whole message. Signed in already: `NotForYouDialog`, nothing is used up. Without the app the hub's web page makes the account, and the person then signs in to the app with that name and password.

## Google sign-in (`google-app-login`)
1. The hub names `google.serverClientId` and `google.signup` in `/capabilities` → `HubCapabilities.googleClientId`/`googleSignUp` → `AppContainer.googleAt` → `rememberGoogle` ([GoogleSignIn.kt](../app/src/main/kotlin/com/linkwell/app/ui/auth/GoogleSignIn.kt)). No feature, no Google Play services or another server = no button.
2. `askGoogle`: Credential Manager with `GetSignInWithGoogleOption` → ID token → `AppContainer.signInWithGoogle` → `POST /auth/google/app-login`. `signed_in` goes on like a password sign-in. `username_needed` gives a ticket (15 min, memory only) → `AppContainer.newGooglePerson` → [GoogleNameScreen](../app/src/main/kotlin/com/linkwell/app/ui/auth/GoogleNameScreen.kt) → `POST /auth/google/app-signup` (safe to repeat).
3. `Identity.viaGoogle`: such an account has no password, so "sign in again" asks Google first (`proofFor`: PASSWORD, GOOGLE or EITHER; a phone added by code does not know, so EITHER). `signInAgainWithGoogle` never makes an account: an unknown Google account is a `DifferentAccountException`.
- Why only LinkWell's own server (`DEFAULT_HUB_URL`): another server could name our client id, get a token made for our hub and sign in there as that person.
- Google cannot be linked to an existing password account: whoever has one and uses Google gets a second, empty account. The username page says so.
- Google Cloud (owner, project `linkwell-518715`, not the Firebase project): one OAuth client of type Android per build, package name + SHA-1 (values in the hub's HUB-UPDATES entry of 2026-12-24); both exist since 2026-12-24. When one is missing, wrong or too new, Google's dialog answers "cancelled" with a number (`[16] Account reauth failed.`). A person closing it gives a number too (`[16] Cancelled by user.`); `dialogProblem` tells them apart by the words; logcat tag `LinkWell` has the reason.
- Never log or store the ID token or the ticket.

## Related
- [redesign core API](./redesign-core-api.md), [QR links](./qr-links.md), [sync](./sync.md), [core/account notes](../core/src/main/kotlin/com/linkwell/core/account/_CONTEXT.md), [core/hub notes](../core/src/main/kotlin/com/linkwell/core/hub/_CONTEXT.md)
