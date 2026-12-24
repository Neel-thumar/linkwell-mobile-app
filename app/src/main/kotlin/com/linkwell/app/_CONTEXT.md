# app/.../com/linkwell/app
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: App entry points and wiring.
Connects to: [app note](../../../../../../_CONTEXT.md), [accounts topic](../../../../../../../_context/accounts-and-devices.md).
Verified: 2026-12-24

## Files
### [LinkWellApp.kt](./LinkWellApp.kt)
- Does: Application; creates `AppContainer`, installs `ForegroundSync`, the [update manager](./update/_CONTEXT.md) (`app.updates`) and the app lock ([AppLock](./ui/lock/AppLock.kt)). `Context.app` helper.
- Also `app.push` ([push](./push/_CONTEXT.md)) and `app.screen`. The sync is attached to `screen`, not through `ForegroundSync.install()`.
### [AppScreen.kt](./AppScreen.kt)
- Does: "the app is on screen" without counting the call page over the lock screen. Drives [ForegroundSync](./sync/ForegroundSync.kt) and [AppLock](./ui/lock/AppLock.kt): a long call must neither renew the unlocked time nor mark an open chat as read.
### [AppContainer.kt](./AppContainer.kt)
- Does: owns `SecureStore`, Room db, `RoomChatStore`, `SecureChatKeys`, and the signed-in `session` (`Session` = live `identity` + live `caps` + `OkHttpHub` + `ChatEngine` + `AccountFlows`). `signIn`/`signUp`/`pair` read `/capabilities` first; `refreshHub` (called by sync on each start) updates caps and upgrades a stored password to an app token; `signOut` (device sign-out, logout, then wipes keys, identity, db). `openChatId`, `signedOutByHub` (device token or app session 401), `prefs` ([AppPrefs](./data/AppPrefs.kt)), `pendingShare`/`pendingOpenChat` (set by MainActivity from intents), `clearHistory(chatId)` (local only), `agents` (core `AgentRooms`), `pendingAgentLink`, `pendingSignUp` (a sign-up link, memory only), `newGooglePerson` (Google knows them, only the username is missing; memory only), `googleAt`/`signInWithGoogle`/`signUpWithGoogle`/`addGoogle`, `freshAgentInvite`, `agentHub()`, `avatars` ([AvatarCache](./data/AvatarCache.kt)), `media` ([AppMediaStore](./data/AppMediaStore.kt)), `autoFetch` policy, `deleteChatLocally`. Session builds ChatEngine with media + transfer (OkHttpHub) + autoFetch. Sign-out also removes chat shortcuts.
- For the redesigned screens: `signInAgain`, `addPassword`, `joinChat`, `hasKey`, `unlockFromPhone`, `directCode`, `chatCode`, `previewChatCode`, `pendingChatCode`, `enterChat`/`leaveChat`, `chatRole`/`chatExit`, `localCounts`, `saveAllChats`: see [redesign core API](../../../../../../../_context/redesign-core-api.md). Also `images`, `network`, `signIns`, `agentDrafts` ([AgentDrafts](./data/AgentDrafts.kt)). `pendingChatCode` is kept over the end of the app by [HeldChatCode](./data/HeldChatCode.kt) and restored before `session` can be read.
- `linkSoon` links the app session to the device in the background after every new session and at each start; see [accounts topic](../../../../../../../_context/accounts-and-devices.md).
- Careful: the first read of `session` may wait for loading; from a coroutine started at app start read it on Dispatchers.IO. Fields used by `buildSession` must stand above `restored`.
- `unreadableSignIn`: chats are here but the identity cannot be read (or is lost). `signIn` then keeps the device (`reclaim`: the hub proves it with `PATCH /devices/:id`), `signUp`/`pair` refuse. For data older than the owner note the device id comes from my own stored messages (`ChatDao.myDeviceId`).
- Careful: `Session.identity`/`caps` are `@Volatile var`s read through lambdas by hub, engine and flows; never capture them by value. See [accounts topic](../../../../../../../_context/accounts-and-devices.md).
- Used by: every screen via `LocalContext.current.app.container`; [ForegroundSync](./sync/ForegroundSync.kt).
### [NavKeys.kt](./NavKeys.kt)
- Does: every destination, plus `Handoff` (memory-only content behind a ticket: `shareKey`, `sendPreviewKey`) and `ArrivalNote` (one sentence for the next time a chat opens).
- Careful: Android may save the back stack, so a key holds ids and choices only. Checked by [NavKeysTest](../../../../../test/kotlin/com/linkwell/app/NavKeysTest.kt).
### [Navigation.kt](./Navigation.kt)
- Does: `AppContent`: `LockGate` around `AppNavigation` (or `UnreadableSignInScreen`) and `CallOverlay`, with the store of all view models above the lock. `AppNavigation`: one back stack per identity and one for signed out (`StartKey`); all screens and what back and "done" do (`Navigator`: open, back, replace, home, chat); `FromOutside` opens the questions for `pendingChatCode` and `pendingAgentLink`, the sign-up page for `pendingSignUp` (or says that it is for someone new), and routes `pendingShare` / `pendingOpenChat` (finishes first, clears after, because clearing its own key cancels it); `SignInAgainGate` over the app when `signedOutByHub`.
- How: a screen whose memory-only content is gone after process death goes back by itself (`Gone`). A held chat code survives signing in, so its question returns.
- Careful: screens never navigate by editing the stack; a screen gets lambdas. `leave(key)` acts only while that screen is on top, so a double tap goes back once. `messageKey` carries a `visit` number: the same message can be opened again. Entries have their own ViewModel store and saved state.
- Used by: [MainActivity](./MainActivity.kt); screens: [ui note](./ui/_CONTEXT.md), what they show: [redesign screens](../../../../../../../_context/redesign-screens.md)
### [MainActivity.kt](./MainActivity.kt)
- Does: edge-to-edge Compose host: theme from `AppPrefs.theme`, FLAG_SECURE + no Recents screenshot when "Screen privacy" is on, `IntroGate { AppContent }`. `handle(intent)`: shared text, direct-share shortcut id, launcher shortcut extra, agent-room links, sign-up links (then clears `intent.data`, a one-time secret).

## Decisions
- 2026-12-23 Chats without a readable sign-in are never merged into a new sign-in and never deleted by themselves: only `signOut` erases them. Reason: a bad moment of the Keystore would otherwise end in a second device on top of the history, or in a stranger's account holding it.
- 2026-12-23 `signOut` stays the only call that deletes data; a session ended by the hub is repaired with `signInAgain`, because the phone holds the only copy of the history.
- 2026-12-23 `signOut`, `finish`, `signInAgain` and the token upgrade share one lock (`renewing`), and the session is closed before the wipe, because a page on its way or a late save could otherwise land after it.
