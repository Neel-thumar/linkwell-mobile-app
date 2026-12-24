# core/.../account
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Identity, sign-in/sign-up/pairing, and chat management that needs the account session.
Connects to: [core note](../../../../../../../_CONTEXT.md), topic: [accounts and devices](../../../../../../../../_context/accounts-and-devices.md), [QR links](../../../../../../../../_context/qr-links.md).
Verified: 2026-12-24

## Files
### [Identity.kt](./Identity.kt)
- Does: server, deviceId, deviceName, token (device), username, appToken (new hubs) or password (old hubs; neither when added by QR); `canManage`; `linked`: the hub knows that the `appToken` session runs on `deviceId` (false again with every new token).
### [AccountFlows.kt](./AccountFlows.kt)
- Does: companion `signIn`/`signUp` (app-login when `caps.appSessions`, else cookie login), `pair`; instance `createChat` (json, retention 1000, enc on, own device assigned), `inviteQr`, `join`, `addDeviceQr`, `createScriptChat` (encrypted chat + the script's own read/send-only device + a 10-minute pairing code; returns the secrets for the setup screen), `publishKeyId`, `canTryManage`, `leave`, `removeMember`, `setReadOnly`, `deleteForEveryone` (owner only; the hub refuses an owner leaving, so delete = disable the channel), `appSessions`, `revokeAppSession`, `signOut` (device sign-out, then logout), `upgradeToAppToken`.
- How: `withSession`: app token → one call, 401 calls `onAccountSignedOut` and rethrows; old hubs → logs in lazily with the stored password and once more after a 401. Caps are read live through a lambda.
- Careful: `managing()` runs leave/remove/role/delete with the account session if the phone has one, else with the DEVICE token when the hub has feature `channel-manage` (pairing codes from `addDeviceQr` then ask for scope `channel:manage`); a 403 becomes a clear `NeedsAccountException`. The script's token never gets `channel:manage`.
- Careful: createChat saves the key before turning encryption on. `NeedsAccountException` when a QR-added phone tries to manage.
- Google (feature `google-app-login`): `googleSignIn` (`GoogleResult`: signed in, or a new person with a ticket), `googleSignUp`, `signInAgainWithGoogle` (never makes an account). Tests: [GoogleAccountTest](../../../../../../test/kotlin/com/linkwell/core/GoogleAccountTest.kt); why: [accounts topic](../../../../../../../../_context/accounts-and-devices.md#google-sign-in-google-app-login).
- Also (2026-12-23): `signInAgain` (companion: new credentials for the same device id, or account access only), `accept` (join, or recognise a chat I am in; `ApprovalNeededException`), `inviteCode` + `InviteStore` (shows a code again while valid), `keysFromPhone`, `role`, `devices`, `disableDevice`. Tests: [AccountAgainTest](../../../../../../test/kotlin/com/linkwell/core/AccountAgainTest.kt). For the UI: [redesign core API](../../../../../../../../_context/redesign-core-api.md).
- Also: `phoneCode` (`addDeviceQr` with the end time), `newScriptCode`/`computerOf` (new code for an existing computer chat), `tidy` + `LeftoverStore` ([SavedLeftovers](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/PhoneOwner.kt)): devices whose code nobody used, and chats or devices of a set-up that failed, are switched off. `making` is held while something is made, so `tidy` never takes it for a leftover. Tests: [SetupFlowsTest](../../../../../../test/kotlin/com/linkwell/core/SetupFlowsTest.kt).
- Terminal: `connectComputer` (scanned `QrLink.Computer` → device with scope `terminal:host`, sealed answer sent with the device token, `PairedComputer`; a failure switches the new device off). See [terminal](../terminal/_CONTEXT.md).
- Careful: a chat stops being a leftover before this phone is put into it, and `tidy` never switches off a chat the hub lists for this phone. A kill must cost an unused chat at worst, never a used one.

- 2026-12-24: `linkDevice` (quiet, returns the identity to save), `signOutPhone` + `HalfSignedOut`, `signUpInvites`/`newSignUpInvite`/`takeBackSignUpInvite`. Tests: [SessionDeviceTest](../../../../../../test/kotlin/com/linkwell/core/SessionDeviceTest.kt), [SignUpInvitesTest](../../../../../../test/kotlin/com/linkwell/core/SignUpInvitesTest.kt).
- `newChat` and `accept` report the chat id to `onNewChat` (app: [NewChats](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/NewChats.kt)).
- Careful: the hub refuses (400) a second chat with the same name per account, disabled ones too. `createScriptChat` therefore tries "Name 2", "Name 3"… up to 20.
### [SignUpInvites.kt](./SignUpInvites.kt)
- Does: `SignUpInvite` (with its link, if this phone has it), `SignUpInvites` (open ones, limit, remaining), `SignUpTokens` (app: `SecureSignUpTokens` in [SecureRepos](../../../../../../../../app/src/main/kotlin/com/linkwell/app/data/SecureRepos.kt)).
- Careful: not data classes, so a link cannot reach a log through `toString`.

## Decisions
- 2026-12-24 Linking is separate from signing in and stored as `Identity.linked`, because a failed link must neither block nor undo a sign-in, and it is asked only once per session.
- 2026-12-23 "Nobody used this code" = the device has no credential (`GET /credentials?deviceId=`), because the hub reports nothing about a pairing code. Checked before a device is switched off.
- 2026-12-23 `createScriptChat` makes device and code before the chat, because an unused device is invisible to people and a chat is not.
- 2026-12-23 Signing in again keeps the device id: "mine", edits, read positions and memberships hang on it. `PATCH /devices/:id` with the new account session proves ownership (404 for someone else's device) and turns the device back on.
- 2026-12-23 `keysFromPhone` redeems the other phone's code and switches that new device off at once; it is refused when it cannot be switched off, so active devices never pile up. A disabled entry stays listed on the hub.
- 2026-12-23 `makeNewKey` stores the key as pending, tells the hub, then switches. Reason: a key the hub does not know is filed as old by everyone who scans it. `publishKeyId` hides failures; only old code calls it.
