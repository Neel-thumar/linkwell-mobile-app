# Live connection and push
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How the app uses the hub features of 2026-12-23: one WebSocket while the app is on screen, Firebase push (FCM) while it is not. Every part is feature-detected, so the app also runs on today's production.
Verified: 2026-12-24 (live part checked against the hub's code and the app's; for push see Status)

## What the user gets
- Messages, ticks, online dots and typing at once while the app is open.
- A "New message" notification and a real incoming-call screen while it is closed. Mute per chat.

## Message pushes need `notify`
The hub pushes `chat.message` by itself, but every chat this app creates is a JSON channel (`json.message`). Since 2026-12-24 (R-13, feature `push-notify`, live on production) the sender adds `notify: true` to publish for real messages. The hub cannot read encrypted messages, so only the sender knows a text from a reaction. Phones with 1.4.0 or older do not send it: their messages arrive without a notification.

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

## Careful
- Live: a peer's new photo or name, or a peer who joins another of my chats, sends no frame. The app sees it at the next full check (start, reconnect, pull to refresh) or when an unknown device comes online.
- Firebase lists only `com.linkwell.app`, but LinkWell Dev (`.debug`) gets a token and pushes all the same (tried 2026-12-24).
- Never open or copy `service-account.json` in the hub's folder: the server's secret.
- Force-stopped apps get no push; an app swiped away on the OPPO still gets them (tried 2026-12-24); after hours of idle: not tried.
- OPPO hides every banner, calls included, while its game mode counts a game as open (Chess in the background was enough). Sound, notification list and the lock-screen page still work. Android's own reason: `adb shell dumpsys activity service com.android.systemui/.SystemUIService NotifInterruptLog`.
- The owner's old rule "no background work until the hub has push" is met by this: nothing runs in the background, Google wakes the app.

## Status
- 2026-12-24 Hub: WebSocket, push, push-calls and push-notify are on in production.
- 2026-12-24 Part A (live) merged into `live-push`. Checked against the real hub code on the laptop ([LiveHubTest](../core/src/test/kotlin/com/linkwell/core/LiveHubTest.kt), `live connection ...`): missed messages, five quick ones in order without doubles, reaction, read tick, typing, ring and its end, goodbye, coming back, device switched off (4401). Not tried: the app's own loop on a phone, network changes, hub restart.
- 2026-12-24 Part B (push) merged, JVM-tested: [app/push](../app/src/main/kotlin/com/linkwell/app/push/_CONTEXT.md), [app/calls](../app/src/main/kotlin/com/linkwell/app/calls/_CONTEXT.md). Texts and files send `notify: true`; edits, deletes, reactions, renames and computer commands leave it out (JSON chats then push nothing).
- 2026-12-24 Tried on the owner's OPPO (Android 17, LinkWell Dev, local hub with push), all good: message with the process gone (1.4 to 5 s) and tap opening the chat; edit, reaction and delete silent; mute silent while calls still ring; call with the process gone, answered and declined from the notification; call with the screen off shows its page over the lock, and the lock stays after it; message while the hub was out of reach arrives on return. Audio of a pushed call needs two real phones: not tried. Also open: a real network change.
- 2026-12-24 evening, OPPO plus emulator (Android 17), local hub with invites on: invite made, shown again, sent, taken back, limit reached; own link while signed in uses nothing up; sign-up from the link while signed out, and the used invite leaves the list; signing out another linked phone ends its session and device token at once (401); swiped away: message in 3.6 s, call rings, missed call reported; answering over a PIN lock without microphone permission: PIN, Android's question, then the call goes on. The call between the two stayed at "Connecting…" and ended with "Couldn't connect": the emulator was behind the phone's own hotspot, so probably no direct path (unverified).

## Related
- [connection for agents](./connection-for-agents.md) (programs on a computer), [sync](./sync.md), [core/live](../core/src/main/kotlin/com/linkwell/core/live/_CONTEXT.md), [app sync](../app/src/main/kotlin/com/linkwell/app/sync/_CONTEXT.md), [calls](./calls.md), [accounts and devices](./accounts-and-devices.md), [local chat features](./local-chat-features.md), hub spec: `/home/neel/commut/mobile-bridge/HUB-UPDATES.md` entry 2026-12-23 "WebSocket for everything while open"
