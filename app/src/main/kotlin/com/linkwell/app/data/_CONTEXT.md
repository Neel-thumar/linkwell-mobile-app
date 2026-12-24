# app/.../data
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Secrets and app settings on the phone.
Connects to: [app package](../_CONTEXT.md), [db](./db/_CONTEXT.md), [accounts topic](../../../../../../../../_context/accounts-and-devices.md).
Verified: 2026-12-23

## Files
### [SecureStore.kt](./SecureStore.kt)
- Does: SharedPreferences "secure" whose values are AES-GCM encrypted with an Android Keystore key (`linkwell_secure_store`).
- Careful: chat keys here are the only copy. A master key that seems missing is never created again under its name while values need it (new values use `linkwell_secure_store_2` and start with `2:`); `putAll(keepUnreadable)` moves a value it cannot read to `kept:<name>:…`, and `SecureChatKeys` reads those again later. Tested in [SecureStoreTest](../../../../../../test/kotlin/com/linkwell/app/data/SecureStoreTest.kt).
- Careful: values cannot be read after an uninstall or on another phone; backups are off for this reason.
### [SecureRepos.kt](./SecureRepos.kt)
- Does: `IdentityRepository` (load/save `Identity`: server, deviceId, deviceName, token, username, appToken, linked, viaGoogle, password), `SecureChatKeys` (core `ChatKeys`, entries `chatkey:<chatId>` = newest key, `chatkeyold:<chatId>` = older keys joined by commas, so past messages stay readable after a key change).
- `SecureChatKeys` keeps keys in memory (`forget` on sign-out), `version` counts key changes, `saveOlder` adds a key for reading only. `SecureInvites` (core `InviteStore`): the last chat code per chat. `SecureSignUpTokens` (core `SignUpTokens`, entries `signup:<invite id>`): open sign-up links.
- Careful: saving an identity with an app token writes `password` as null, which deletes a stored password.
### [Computers.kt](./Computers.kt)
- Does: `Computers`: paired computers, encrypted in SecureStore (they hold the wake secret). `TerminalKey`: this phone's P-256 key in the Keystore. Both are erased at sign-out.
- Used by: [terminal screens](../ui/terminal/_CONTEXT.md), `AppContainer.computers`.

### [HeldChatCode.kt](./HeldChatCode.kt)
- Does: keeps `AppContainer.pendingChatCode` in the SecureStore (entry `heldcode`, with the scan time) for at most 7 days. `keep` saves every change; `load` at start. Used by [AppContainer](../AppContainer.kt); tested in [HeldThingsTest](../../../../../../test/kotlin/com/linkwell/app/data/HeldThingsTest.kt).
- Careful: an entry that cannot be decrypted now is left alone. Never log the link.
### [AgentDrafts.kt](./AgentDrafts.kt)
- Does: unsent text per AI chat (plain prefs `agentdrafts`, Compose state). Used by [AppContainer](../AppContainer.kt); [RoomAgentStore](./db/AgentDb.kt) removes a draft with its room; `clear` on sign-out. Same test file.
### [PhoneOwner.kt](./PhoneOwner.kt)
- Does: `PhoneOwner` (plain prefs `owner`: server, device id and name, username of whoever's data is here; also the "erasing" mark of a sign-out), `UnreadableSignIn`, `PhoneHasChatsException`, `SavedLeftovers` (core `LeftoverStore`, prefs `leftovers`). No secrets in either. Used by [AppContainer](../AppContainer.kt); tested in [PhoneOwnerTest](../../../../../../test/kotlin/com/linkwell/app/data/PhoneOwnerTest.kt).
- Careful: the mark is written before the first thing is erased and removed last, so a cut-off sign-out is finished at the next start instead of looking like an unreadable sign-in.
### [AvatarCache.kt](./AvatarCache.kt)
- Does: profile photos by `<deviceId>-<avatarVersion>` in the cache dir + memory LRU; fetched via the session's DeviceApi. Used by `PeerAvatar`; [KnownFaces](../ui/common/KnownFaces.kt) keeps `known.txt` in the same folder, so `clear` removes it too.
### [AppMediaStore.kt](./AppMediaStore.kt)
- Does: core `MediaStore`: decrypted chat files in `files/media/<chatId>/<localId>` (atomic write via `.part`), sizes, delete per chat/all. Refuses paths outside its folder. See [files](../../../../../../../../_context/files.md).
- Also `SecureAgentTokens` (core `AgentTokens`, entries `agenttoken:<roomKey>`).
### [AppPrefs.kt](./AppPrefs.kt)
- Does: plain SharedPreferences `app_prefs` as StateFlows: `theme`, `appLock`, `lockAfter`, `secureScreen`, `enterSends`, `autoDownload`, `defaultWallpaper`, `textScale`, `myAvatarVersion` (cleared on sign-out).
- Used by: [MainActivity](../MainActivity.kt), [AppLock](../ui/lock/AppLock.kt), [YouScreen](../ui/settings/YouScreen.kt), [ChatScreen](../ui/chat/ChatScreen.kt).
- Careful: kept on sign-out on purpose (phone settings, not account data). Not secret; never put tokens here.
### [ImageCache.kt](./ImageCache.kt)
- Does: decoded message pictures and previews in memory, by path and size. Used by [ImageTools](../ui/common/ImageTools.kt); emptied in the background and on sign-out. See [performance](../../../../../../../../_context/performance.md).
### [NetworkMonitor.kt](./NetworkMonitor.kt)
- Does: `online` and `changes` (another network took over); runs while [ForegroundSync](../sync/ForegroundSync.kt) runs. Needs ACCESS_NETWORK_STATE.
### [ChatArchive.kt](./ChatArchive.kt)
- Does: counts for the sign-out page; all chats as one zip of text files. Never writes keys. Tested in [ChatPageTest](../../../../../../test/kotlin/com/linkwell/app/data/ChatPageTest.kt).
### [NewChats.kt](./NewChats.kt)
- Does: when each chat was made or joined on this phone (plain prefs `new_chats`), so a chat without messages stands on top of home instead of at the bottom; `inOrder` is the pure sort, tested in [ChatLinesTest](../../../../../../test/kotlin/com/linkwell/app/ui/chats/ChatLinesTest.kt). Written through `AccountFlows.onNewChat`, read by [HomeModel](../ui/chats/HomeModel.kt); cleared on sign-out by [AppContainer](../AppContainer.kt).
### [HubMemory.kt](./HubMemory.kt)
- Does: the last `/capabilities` answer per server (prefs `hubs`), so a cold start offline still knows that files can be shared. Used by [AppContainer](../AppContainer.kt).
### [WallpaperFiles.kt](./WallpaperFiles.kt)
- Does: deletes the user's wallpaper pictures with their chat (unless still used elsewhere) and all of them on sign-out. Used by [AppContainer](../AppContainer.kt); pictures are written by [WallpaperScreen](../ui/chat/WallpaperScreen.kt).

## Decisions
- 2026-12-23 A waiting chat code is stored encrypted for up to 7 days, because a newcomer who leaves to fetch a sign-up link lost it when Android ended the app; it is the same kind of secret as the chat keys here (replaces 2026-12-23 memory only).
- 2026-12-23 AI chat drafts are plain preferences: the messages of those chats and the drafts of other chats are plain in the database too, and a table would need a migration.

## Lessons
- 2026-12-23 The Android Keystore can answer "no such key" in a bad moment; generating the key again then destroys everything encrypted with it.
