# core/.../account
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Identity, sign-in/sign-up/pairing, and chat management that needs the account session.
Connects to: [core note](../../../../../../../_CONTEXT.md), topic: [accounts and devices](../../../../../../../../_context/accounts-and-devices.md), [QR links](../../../../../../../../_context/qr-links.md).
Verified: 2026-12-17

## Files
### [Identity.kt](./Identity.kt)
- Does: server, deviceId, deviceName, token, username, password (null when added by QR); `canManage`.
### [AccountFlows.kt](./AccountFlows.kt)
- Does: companion `signIn`, `signUp`, `pair`; instance `createChat` (json, retention 1000, enc on, own device assigned), `inviteQr`, `join`, `addDeviceQr`, `leave`, `signOut`.
- How: `withSession` logs in lazily with the stored password and once more after a 401.
- Careful: createChat saves the key before turning encryption on. `NeedsAccountException` when a QR-added phone tries to manage.
