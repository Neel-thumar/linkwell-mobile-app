# app/push
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Firebase push while the app is closed: the token's life, message notifications, muted chats. Calls are handed to [app/calls](../calls/_CONTEXT.md).
Connects to: [app package](../_CONTEXT.md), [hub client](../../../../../../../../core/src/main/kotlin/com/linkwell/core/hub/_CONTEXT.md) (`PushApi`), topics [live and push](../../../../../../../../_context/live-and-push.md), [calls](../../../../../../../../_context/calls.md).
Verified: 2026-12-24

## Files
### [PushRules.kt](./PushRules.kt)
- Does: every decision, without Android: reading a push (`pushEventOf`), `worthShowing`, `ringMs`, the shared notification (`Waiting`), mutes, which home note (`alertsNoteFor`). Tested by [PushRulesTest](../../../../../../test/kotlin/com/linkwell/app/push/PushRulesTest.kt).
### [PushTokens.kt](./PushTokens.kt)
- Does: `settle` (register, or remove when Android blocks notifications), `end` + `finishDrop` (sign-in over). Rule: a token never rings the phone for an account that left it. Tested by [PushTokensTest](../../../../../../test/kotlin/com/linkwell/app/push/PushTokensTest.kt).
- Careful: `PushMemory` (prefs `push`) survives sign-out on purpose: a deletion that failed offline is done first next time.
- `belongsTo`: `PushCenter.received` drops a push while an old token's deletion is pending or the token was registered by another sign-in, so nothing alerts for the account before.
### [PushSource.kt](./PushSource.kt)
- Does: starts Firebase from BuildConfig values (from `.local/google-services.json`, see [build script](../../../../../../../build.gradle.kts)); `start` returns null without them = no push. `SavedPushMemory`.
### [PushCenter.kt](./PushCenter.kt)
- Does: `app.push`. Settles the token on: session, `signIns`, `signedOutByHub`, `capsRead`, app on screen, new token (at most every 6 h when nothing changed). `received` for each push. `available`, `allowed`, `mutes`, `mute`/`unmute`, `test`, `read` for the screens.
- Careful: an unreadable sign-in is not a sign-out: its token stays.
- Used by: [LinkWellApp](../LinkWellApp.kt), [NotificationsScreen](../ui/settings/NotificationsScreen.kt), [HomeModel](../ui/chats/HomeModel.kt), [HomeSheets](../ui/chats/HomeSheets.kt), [ChatInfoScreen](../ui/chat/ChatInfoScreen.kt)
### [PushService.kt](./PushService.kt)
- Does: Firebase's entry point; waits for the work (9 s), because the process may end afterwards.
### [MessageNotices.kt](./MessageNotices.kt)
- Does: the "New message" notification (id 4201), "Missed call" (4202, tag = chat), the test (4203). The waiting chats live in the notification's extras.
### [SavedMutes.kt](./SavedMutes.kt)
- Does: the hub's mutes, kept for the next start; timed ones end by themselves.

## Decisions
- 2026-12-24 `getToken`/`deleteToken` although deprecated since firebase-messaging 25.1 (installation ids replace them): `deleteToken` makes the next token new, an installation id is reused, which would let an old account's record ring the phone. Legacy tokens end no earlier than 2027-09-29; move then, together with the hub (`message.token` in its `fcm.ts`). Never mix both.
- 2026-12-24 One notification for all chats: they may only say "New message" (owner), and equal lines cannot be told apart. One chat: tap opens it. Several: "New messages in N chats", tap opens the list. The same chat sounds at most once a minute.
- 2026-12-24 Notifications off in Android = the token is taken off the hub, so callers hear "can't be reached" and Google sees no pushes that show nothing.
- 2026-12-24 The permission is asked for from a note above the chat list, once; afterwards only under You, Notifications.

## Lessons
- 2026-12-24 Android 17 silently blocks sound from an app without a visible page: only the notification's own channel sound can ring.
- 2026-12-24 `FirebaseInitProvider` is removed in the manifest; it wants resources that only the Google services plugin makes. Auto-init is off, so no token exists before sign-in.

## Open items
- Nothing here ran on a phone yet: token for `com.linkwell.app.debug` (Firebase knows only `com.linkwell.app`), delivery, notification look.
