# app/.../data
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Secrets on the phone.
Connects to: [app package](../_CONTEXT.md), [db](./db/_CONTEXT.md), [accounts topic](../../../../../../../../_context/accounts-and-devices.md).
Verified: 2026-12-17

## Files
### [SecureStore.kt](./SecureStore.kt)
- Does: SharedPreferences "secure" whose values are AES-GCM encrypted with an Android Keystore key (`linkwell_secure_store`).
- Careful: values cannot be read after an uninstall or on another phone; backups are off for this reason.
### [SecureRepos.kt](./SecureRepos.kt)
- Does: `IdentityRepository` (load/save `Identity`), `SecureChatKeys` (core `ChatKeys`, entries `chatkey:<chatId>`).
