# Live connection and push
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Plan (2026-12-24) for the hub features of 2026-12-23: one WebSocket while the app is on screen, Firebase push (FCM) while it is not. Hub side is local only until the hub project releases it; every part is feature-detected, so the app also runs on today's production.
Verified: 2026-12-24 (live part checked against the hub's code and the app's; for push see Status)

## What the user gets
- Messages, ticks, online dots and typing at once while the app is open.
- A "New message" notification and a real incoming-call screen while it is closed. Mute per chat.

## Blocker found
The hub pushes only `chat.message` (`packages/application/src/push.ts`, `messagePublished`). Every chat this app creates is a JSON channel (`json.message`), so without a flag normal LinkWell messages send NO push. Solved by R-13, live in production since 2026-12-24: an optional `notify: true` on publish (feature `push-notify`). The hub cannot read encrypted messages, so only the sender knows a text from a reaction. Call pushes are not affected.

## How it works: live (app on screen)
1. `HubCapabilities.liveUpdates` = `liveWebSocket` + feature `live-events`. Else the long-poll stays, as in [sync](./sync.md).
2. [ForegroundSync](../app/src/main/kotlin/com/linkwell/app/sync/ForegroundSync.kt) picks: live loop, changes loop, or old polling. Never socket and long-poll together: the poll is what keeps the hub's database awake.
3. Connect order ([LiveSync](../core/src/main/kotlin/com/linkwell/core/live/LiveSync.kt)): `hello` → `watch` (reads, presence, calls, typing, channels) → `subscribe` every chat WITHOUT `after` → one `catchUp()` over REST. Subscribed first, so nothing falls between; catch-up brings missed messages, reads and a ringing call in one go and keeps the late-commit protection. More than 25 chats: in steps of 25, a catch-up after each.
4. A `message` frame is stored directly (no REST) only when its chat was caught up on THIS connection; otherwise it triggers `ChatEngine.sync(chat)`. Storing moves `syncCursor`, so storing early could hide a gap for good. A message behind a newer one (late commit) or from a device without a known name also syncs.
5. No periodic full check while the socket is healthy (it would wake the database every 5 min). Full check on: connect, reconnect, `refreshNow()`.
6. Read: `read {channelId, cursor}` frame for the open chat instead of the REST read. Sending stays on REST: its retry and "not sent" rules are hard-won.
7. Limits: 50 subscriptions (newest chats first; the opened chat takes the quietest one's place; the rest are checked every 5 min), 30 frames then 10/s (pace the subscribes), 5 connections per token.
8. Ends: background = close 1000 at once. 4401 or 401 = one REST catch-up decides (signed out, or just a new token). 1001 or network loss = reconnect with backoff (from 1.5 s); a new network = at once. 404/403 on connect = long-poll for 30 min, 3 failures in a row = for 5 min; coming back on screen or a new network tries the socket again ([LiveFallback](../core/src/main/kotlin/com/linkwell/core/live/LiveFallback.kt)).
9. Typing: [Typing.kt](../core/src/main/kotlin/com/linkwell/core/live/Typing.kt); shown in the chat's second line and in the chat list as "Typing…", in groups "Priya is typing…" (`typingText` in [Presence.kt](../app/src/main/kotlin/com/linkwell/app/ui/common/Presence.kt)). No live region, so TalkBack does not announce it.

## How it works: push (app not on screen)
1. Firebase without the Google services plugin: the build reads `.local/google-services.json` (git-ignored) into BuildConfig fields and the app calls `FirebaseApp.initializeApp` with `FirebaseOptions`. File missing = push is off and the build still works (same pattern as the release key). The repo is public.
2. Token: `PUT /devices/me/push` after sign-in, in `onNewToken`, and on start if it changed or `GET` says `registered: false`. Sign-out: the hub's device sign-out ends it there, and the token is deleted at Google (later, if offline).
3. `message`: one notification for all chats, "New message" or "New messages in N chats" (owner's rule: no sender, no content). No fetching in the background; opening the app catches up. Skip when that chat is on screen or the cursor is already read. Tap opens the chat, behind the app lock.
4. `call`: CallStyle notification with full-screen intent, on its own ringing channel, ends at `expiresAt`. Answer opens the call page (5), then the microphone service starts (it may not start from the background). Go by call id: push and socket can both report a call. `call.ended` stops the ringing.
5. The page shown over the phone's lock screen is its own activity with only the call on it. `MainActivity` must never show over the lock screen: it would open the chats.
6. Asking for the notification permission: after sign-in with one plain sentence why, never at first launch. Settings: state, test button (`POST /devices/me/push/test`), way to Android's settings for full-screen calls and battery.
7. Caller: "Ringing" until the hub ends the call (`missed`), up to `calls.pushedRingSeconds`, not a fixed 30 s.

## Work split
| Part | Files | Needs |
|---|---|---|
| Shared: capability flags | `core/hub/HubCapabilities`, `HubDtos` | done first |
| A. Live: socket client, engine, sync loop, typing line | `core/live` (new), `core/chat`, `app/sync`, chat screen's title line | shared |
| B. Push: Firebase, token, notifications, call by push, mute, settings | `app/push` (new), `app/calls`, `core/hub` (push calls), settings, chat menu | shared |
| C. Review and local-hub test of both, merged | | A, B |
| D. Phone test, then release after the hub is live | | owner's phone, R-13, hub release |

## Careful
- Live: a peer's new photo or name, or a peer who joins another of my chats, sends no frame. The app sees it at the next full check (start, reconnect, pull to refresh) or when an unknown device comes online.
- Firebase knows only `com.linkwell.app`. LinkWell Dev (`.debug`) may be refused a token (unverified); then the owner adds that package in the Firebase console.
- Never open or copy `service-account.json` in the hub's folder: the server's secret.
- Force-stopped apps get no push; OPPO's battery rules can do the same to swiped-away apps (unverified).
- The owner's old rule "no background work until the hub has push" is met by this: nothing runs in the background, Google wakes the app.

## Status
- 2026-12-24 part B built (JVM-tested, not yet on a phone): [app/push](../app/src/main/kotlin/com/linkwell/app/push/_CONTEXT.md), [app/calls](../app/src/main/kotlin/com/linkwell/app/calls/_CONTEXT.md). Texts and files send `notify: true`; edits, deletes, reactions, renames and computer commands leave it out (JSON chats then push nothing).
- 2026-12-24 Part A (live) built and tested on the JVM only; not yet tried against a real hub or on a phone.
- 2026-12-24 R-13 (`push-notify`) is live in production.

## Related
- [sync](./sync.md), [core/live](../core/src/main/kotlin/com/linkwell/core/live/_CONTEXT.md), [app sync](../app/src/main/kotlin/com/linkwell/app/sync/_CONTEXT.md), [calls](./calls.md), [accounts and devices](./accounts-and-devices.md), [local chat features](./local-chat-features.md), hub spec: `/home/neel/commut/mobile-bridge/HUB-UPDATES.md` entry 2026-12-23 "WebSocket for everything while open"
