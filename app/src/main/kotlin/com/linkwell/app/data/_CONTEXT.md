# app/.../data
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Secrets and app settings on the phone.
Connects to: [app package](../_CONTEXT.md), [db](./db/_CONTEXT.md), [accounts topic](../../../../../../../../_context/accounts-and-devices.md).
Verified: 2026-12-20

## Files
### [SecureStore.kt](./SecureStore.kt)
- Does: SharedPreferences "secure" whose values are AES-GCM encrypted with an Android Keystore key (`linkwell_secure_store`).
- Careful: values cannot be read after an uninstall or on another phone; backups are off for this reason.
### [SecureRepos.kt](./SecureRepos.kt)
- Does: `IdentityRepository` (load/save `Identity`: server, deviceId, deviceName, token, username, appToken, password), `SecureChatKeys` (core `ChatKeys`, entries `chatkey:<chatId>` = newest key, `chatkeyold:<chatId>` = older keys joined by commas, so past messages stay readable after a key change).
- Careful: saving an identity with an app token writes `password` as null, which deletes a stored password.
### [AvatarCache.kt](./AvatarCache.kt)
- Does: profile photos by `<deviceId>-<avatarVersion>` in the cache dir + memory LRU; fetched via the session's DeviceApi. Used by `PeerAvatar`.
### [AppMediaStore.kt](./AppMediaStore.kt)
- Does: core `MediaStore`: decrypted chat files in `files/media/<chatId>/<localId>` (atomic write via `.part`), sizes, delete per chat/all. Refuses paths outside its folder. See [files](../../../../../../../../_context/files.md).
- Also `SecureAgentTokens` (core `AgentTokens`, entries `agenttoken:<roomKey>`).
### [AppPrefs.kt](./AppPrefs.kt)
- Does: plain SharedPreferences `app_prefs` as StateFlows: `theme`, `appLock`, `lockAfter`, `secureScreen`, `enterSends`, `autoDownload`, `defaultWallpaper`, `textScale`, `myAvatarVersion` (cleared on sign-out).
- Used by: [MainActivity](../MainActivity.kt), [AppLock](../ui/lock/AppLock.kt), [SettingsScreen](../ui/settings/SettingsScreen.kt), [ChatScreen](../ui/chat/ChatScreen.kt).
- Careful: kept on sign-out on purpose (phone settings, not account data). Not secret; never put tokens here.
