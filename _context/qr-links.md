# QR codes and links
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Everything that joins people or devices goes through a QR code. Our codes use the `linkwell://` scheme and carry secrets (invite token, chat keys) that only the scanning app reads, never a server.
Verified: 2026-12-24

## How it works
1. Formats, built and parsed by [QrLinks.kt](../core/src/main/kotlin/com/linkwell/core/links/QrLinks.kt):
   - Join a chat: `linkwell://join?v=1&s=<server>&t=<invite token>&k=<enc1 key>&d=1` (`d=1` = direct chat).
   - Add a device: `linkwell://pair?v=1&s=<server>&c=<pairing code>&u=<username>&keys=<chatId>:<key>,...`
   - Also accepted: the hub's web links `https://host/join#<token>` (no key) and `https://host/linkwell-chat#pair=CODE`.
   - Make an account: `https://host/signup#hubi_<token>` (the hub's own link, so any camera can open it). Read by `readSignUpLink`/`isSignUpLink` in [AuthForms.kt](../app/src/main/kotlin/com/linkwell/app/ui/auth/AuthForms.kt), see [inviting](./accounts-and-devices.md#inviting-a-new-person-capsuserinvites-app-session).
2. Join flow: owner taps Invite, [AccountFlows.inviteQr](../core/src/main/kotlin/com/linkwell/core/account/AccountFlows.kt) creates a hub invite (direct: 1 use; group: unlimited; 7 days; history "all"). The other phone scans, previews (`POST /invites/preview`), accepts with its account, saves the key, assigns its device.
3. Pair flow: [AccountFlows.addDeviceQr](../core/src/main/kotlin/com/linkwell/core/account/AccountFlows.kt) creates a hub device, assigns it all the account's chats, gets a pairing code (10 min, one use). A code that is replaced or runs out unused has its device switched off (`phoneCode`, `tidy`). The new phone redeems it (`POST /pair`) and becomes that device, without a password.
4. Scanning uses Google's code scanner (Play services, no camera permission): `rememberCodeScanner` in [CodeScanner.kt](../app/src/main/kotlin/com/linkwell/app/ui/qr/CodeScanner.kt) routes each kind of code; [JoinChatScreen.kt](../app/src/main/kotlin/com/linkwell/app/ui/qr/JoinChatScreen.kt) answers chat codes.

## Why it is this way
- QR in person = the key exchange happens face to face, so the server never holds chat keys.
- `v=1` lets a future format change keep old codes readable.

## Careful
- A pairing QR with many chat keys gets dense. The code screen keeps the newest chats' keys that fit in 2300 bytes (`fitPhoneCode` in [CodeText.kt](../app/src/main/kotlin/com/linkwell/app/ui/qr/CodeText.kt)) and says how many chats stay locked. Future: send keys over an encrypted channel instead.
- A phone added by pairing has no password, so it cannot create chats or invites (`Identity.canManage`) until its owner enters the password once (`AppContainer.addPassword`).
- QR text is never offered as a share or copy action, because it holds secrets. One exception: a sign-up link is made to be sent (it opens no chat). It is still never logged, saved unencrypted or put in a navigation key.
- Scanning a chat I am already in is useful: `AppContainer.joinChat` saves the key and opens stored messages. A code that waits for its answer (`AppContainer.pendingChatCode`, also from before sign-in) is kept encrypted by [HeldChatCode](../app/src/main/kotlin/com/linkwell/app/data/HeldChatCode.kt) until it is used, declined, 7 days old, or the user signs out.
- A new chat key is made only with `AppContainer.makeNewKey` (owner, hub told first); see [redesign core API](./redesign-core-api.md).

## Related
- [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [redesign core API](./redesign-core-api.md), [message protocol](./message-protocol.md), [accounts and devices](./accounts-and-devices.md)
