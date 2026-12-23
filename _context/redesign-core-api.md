# redesign core API
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: What the redesigned screens call for the [core] items of the [redesign spec](./redesign-behaviour.md). Signatures are the contract; semantics say what the UI may rely on.
Status: all of it is built and covered by JVM tests where it is logic; none of it was tried on a phone or against a running hub. Not built: upload progress and cancelling an upload (spec 4.6).
Verified: 2026-12-23

`container` = `context.app.container`, `sync` = `context.app.sync`, `engine` = `container.session.value!!.engine`, `flows` = `...session.value!!.flows`.
All `suspend` functions are safe to call from the main thread. Failures are thrown as `HubException` unless stated.

## 1. Sign in again, keeping everything
`suspend fun AppContainer.signInAgain(password: String, username: String? = null)`
- For the "signed out by the server" case. Logs in, proves this phone's device belongs to that account, turns the device back on and gives it a new token. **The device id stays the same**, so messages, "mine", edits, read positions, chats, files, keys, drafts and stars are untouched and the navigation stack survives.
- `username`: leave null to use the stored one. Pass it only when `Unauthorized` came back for a phone paired from a web link (its stored name may be the phone's name).
- Throws `HubException.Unauthorized` = wrong username or password; `DifferentAccountException` = a valid login of someone else (nothing merged, their new session is ended); others as usual. After any failure nothing on the phone has changed.
- On success `container.signedOutByHub` becomes false and sync restarts by itself.
- Never call `signOut()` for this. `signOut()` still deletes everything.

## 2. Joining, scanning and keys
`suspend fun AppContainer.joinChat(link: QrLink.Join): JoinedChat`
- `JoinedChat(chatId, alreadyMember, stillLocked)`. Joins (or recognises a chat I am in; the code is then not used up), saves the key, opens stored messages, refreshes the chat list. Just open `chatId` afterwards. `stillLocked` > 0: "Some older messages can't be opened on this phone."
- Use it instead of `flows.join`. Throws `OtherServerException` when the code is for another server, `ApprovalNeededException` when a group owner must approve first (no chat row is made).
- An old code never replaces a newer key: it is kept for reading only (needs hub feature `key-id`; without it the scanned key becomes current, as before). When the chat visibly went on with the scanned key, it becomes current even if the hub names another.

`fun AppContainer.hasKey(chatId: String): Flow<Boolean>`: live key state; collect it instead of reading `keys.key()` once.
`suspend fun ChatEngine.changeKey(chatId, key): Int`: typed, pasted or new key; returns how many messages stay locked.

`suspend fun AppContainer.unlockFromPhone(link: QrLink.Pair): PhoneUnlock`
- "My other phone has this chat": scan the code of *Add another phone*. Adds only keys this phone lacks and unlocks. `PhoneUnlock(newKeys, stillLocked)`.
- Uses up the code and at once switches off the device that code made, so it takes no device slot. A switched-off entry remains in the hub's own device list; the hub cannot delete devices.
- Throws `DifferentAccountException` (other account), `OtherServerException`, `NeedsAccountException` (this hub or phone cannot switch that device off again, so it is refused instead of leaving an active one), `HubException.BadRequest`/`NotFound` (code used or expired).

**Making a new key** (Privacy › Advanced)
- `suspend fun AppContainer.canMakeKey(chatId: String): Boolean`: offer "Make a new key" only when true. On hubs with `key-id` only the owner can; false also while my role is unknown (offline). On hubs without the feature: always true.
- `suspend fun AppContainer.makeNewKey(chatId: String): Int`: the whole sequence in one call; returns how many stored messages stay locked. Do **not** generate a key, call `publishKeyId`, read the id back or restore anything around it. Then open the chat's code.
- Throws when the old key stays in force: `NeedsAccountException` (not the owner, or this phone may not manage chats), `HubException` (could not reach the hub). After a lost answer or a kill, the next sync settles by what the hub names which key is current, so the new key can still take effect a little later. Calling it again reuses that key.
- Typing a key by hand stays open to every member, in script chats too: `engine.changeKey`. Old: `flows.publishKeyId` (hides failures).

## 3. Password once on a phone added by QR
`suspend fun AppContainer.addPassword(password: String, username: String? = null)`
- When `session.identity.canManage` is false. Same proof and same errors as `signInAgain`; adds account access to the existing identity. The device token and all data stay. Afterwards `canManage` is true and the original action can continue without leaving the page.
- `Session.identity` is a plain property: re-read it after the call.

## 4. Sending while offline
- `engine.send`, `engine.sendFile` and `engine.retry` return a message with `queued = true` (`state` is `SENDING`) when the request surely never left: no internet, or no connection could be made. They do not throw then. Show the clock and "Will send when connected".
- Queued messages go out in order, per chat, when the connection is back; later messages wait behind them. They survive an app restart.
- When the connection breaks during a send, the engine looks into the chat once and sends again only if the message is missing. Allow a few seconds before `SENT`.
- Anything unclear after that (timeout, 5xx) becomes `FAILED` and throws, as before. The hub has no idempotency key for chat messages. `retry` first fetches the chat: if the message did arrive, it becomes `SENT` and is not sent again. Ordinary sync also corrects such a message.
- After an app kill nothing stays in `SENDING`: unclear ones become `FAILED`, queued ones stay queued.
- An error page of the hosting (hub down or deploying) keeps messages queued; it is not "no access".
- Photos and files can be sent offline after a cold start too: the hub's abilities are remembered (`session.caps`).
- A photo or file that waited so long that the relay dropped its upload is uploaded again.
- Leaving the screen no longer cancels a send.
- Not queued on purpose: commands to a computer (`sendControl`), edits, reactions, delete for everyone. A late command could surprise.
- Chat list: `ChatRow.lastQueued`; `lastState` is `SENDING` for it.

## 5. Connection
`sync.connection: StateFlow<Connection>`

| `Connection` | Meaning | Home line (spec 4.10) |
|---|---|---|
| `CONNECTED` | last check worked | nothing |
| `QUIET` | trying for under 3 s, or not started | nothing |
| `CONNECTING` | 3-10 s | "Connecting…" |
| `WAKING` | over 10 s | "LinkWell is waking up…" |
| `CANT_CONNECT` | over 75 s, or refused | "Can't connect right now…" + Try now |
| `NO_INTERNET` | the phone has no network | "No internet…" |

- `sync.lastChecked: StateFlow<Long?>`: epoch ms of the last successful check in this process, null before the first.
- `sync.refreshNow()`: check now; also ends a retry pause. It never shortens a wait the hub asked for (429).
- `suspend fun ForegroundSync.refreshAndWait(): Boolean`: for pull to refresh; true when a check finished, false after 20 s or on failure.
- `sync.status` (old) still works.

## 6. Code screen
`suspend fun AppContainer.directCode(): ChatCode`: *Show my code*. Reuses the unused waiting chat if there is one, else creates one.
`suspend fun AppContainer.chatCode(chatId: String, fresh: Boolean = false): ChatCode`: code for an existing chat or group. `fresh = true` for "Make a new code".
- `ChatCode(chatId, qr, expiresAt)`; `expiresAt` in epoch ms. A code that is still valid is shown again instead of making another (the hub allows 20 live invites per chat). `qr` holds secrets: draw it, never log, copy or share it.

`fun ChatEngine.watchJoins(chatId: String): Flow<JoinWatch>`
- `JoinWatch(joined: List<String>, newest: String?)`: other members' names, oldest first; `newest` is set only in the emission where someone new appeared while watching. For a direct chat, `joined` not empty means "they are here: open the chat".
- Asks every 5 s (slower when the hub says so) only while collected; collect with the screen's lifecycle. Network trouble does not end the flow.

`engine.waitingForOther(chat)`: a "Waiting for your friend" row. For rows of the list: `row.direct && row.hubTitle == identity.username`.

## 7. Delete only for me, with undo
`suspend fun ChatEngine.deleteWithUndo(localId: String, windowMs: Long = 6_000)`: gone from every list at once.
`suspend fun ChatEngine.undoDelete(localId: String): Boolean`: false when too late.
- The engine erases text and file itself after the window; the UI only shows the 5 s snackbar. A kill inside the window finishes the delete at the next start. An empty hidden row with the hub id stays so the message can never come back.
- `engine.deleteForMe(message)` deletes at once, without undo.
- A deleted "not sent" message that did arrive after all stays deleted here.
- `container.clearHistory(chatId)` and `container.deleteChatLocally(chatId)` do not wait for a running request. The second also deletes the chat's own wallpaper pictures, unless another chat or the default uses the file.

## 8. First unread
`suspend fun AppContainer.enterChat(chatId: String): UnreadStart?` and `fun AppContainer.leaveChat(chatId: String)`
- Call `enterChat` once when the chat opens, **instead of** setting `openChatId`: it reads the position first and only then lets the chat be marked read. `UnreadStart(localId, count)` is the first unread message; null = nothing unread. Keep it in `rememberSaveable`; a second call finds nothing unread. A message that reached the hub late, below others already read, counts as unread and can be the first one.
- `leaveChat` when the screen goes. It ignores a chat that is no longer the open one.

## 9. Call lines
Written automatically into the chat on this phone only, as `Content.SYSTEM` rows, so they show even without special drawing. `body` is the text.
`val ChatMessage.call: CallLine?`: `CallLine(outgoing, video, result: CallResult, seconds)`, null for other rows. `CallResult`: `ANSWERED, NO_ANSWER, DECLINED, CANCELLED, MISSED, OFFLINE, BUSY, FAILED`.
They do not count as unread.

## 10. Sign-out page and saving chats
`suspend fun AppContainer.localCounts(): LocalCounts`: `LocalCounts(messages, chats, unsent)`.
`suspend fun AppContainer.saveAllChats(out: OutputStream, onChat: (done: Int, total: Int) -> Unit = {_, _ -> })`
- `container.signOut()` also deletes every wallpaper picture; a default wallpaper that was a picture goes back to the LinkWell one.
- One zip with a text file per chat. Use `CreateDocument("application/zip")` and `allChatsFileName()`. Does not close `out`. Say that the copy is not protected. Photos and files are named, not included; chat keys are never included.

## 11. Chat code before sign-in
`container.pendingChatCode: MutableStateFlow<QrLink.Join?>`: memory only. Never put it in a navigation key or saved state.
`suspend fun AppContainer.previewChatCode(link: QrLink.Join): InvitePreview`: works signed out. `NotFound` = used or expired.
After sign-in, if the flow holds a link, ask and call `joinChat`, then set it to null. `signOut()` clears it.

## 12. Leave, delete or remove
`suspend fun AppContainer.chatExit(chatId: String): ChatExit?`
- `LEAVE` (`flows.leave`), `DELETE_FOR_EVERYONE` (`flows.deleteForEveryone`), `REMOVE_FROM_PHONE` (chat is gone: `container.deleteChatLocally`). Null = role unknown (offline and not asked before): show none of them yet.
- `ChatRole` (`OWNER, MEMBER, READ_ONLY`) from `suspend fun AppContainer.chatRole(chatId): ChatRole?`.

## Lost phone
The hub already has what is needed, for the account session: `GET /api/v1/devices` and `POST /api/v1/devices/:id/disable` (read in the hub source, not tried against a running hub).
- `suspend fun AccountFlows.devices(): List<DeviceDto>` (`status` is `active` or `disabled`) and `suspend fun AccountFlows.disableDevice(deviceId)`: that phone's token stops working at once; its owner can turn it on again by signing in there with the password.
- This does **not** end that phone's account session. For a lost phone do both: `disableDevice` and `revokeAppSession`. The hub does not link the two, so the UI can only match them by name (both use the phone's name).
- Hub wish: link a session to its device so one request signs a phone out fully. Not needed to ship.
- Computers are devices too: the list includes scripts.

## Old calls
Still there, but do not use them in new screens: `flows.join` (→ `joinChat`), `flows.inviteQr` (→ `chatCode`), setting `openChatId` (→ `enterChat`/`leaveChat`), `dao.messagesFlow` (→ `ChatWindow`). `engine.recoverFiles` is `recover`.

## Performance helpers
`ChatWindow`, `container.images` and the drawing rules are in [performance](./performance.md).

## Related
- [root](../_CONTEXT.md), [redesign spec](./redesign-behaviour.md), [redesign screens](./redesign-screens.md), [sync](./sync.md), [accounts and devices](./accounts-and-devices.md), [QR links](./qr-links.md), [files](./files.md), [calls](./calls.md)
