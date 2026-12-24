# Redesign test plan
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: What testing must prove on real phones about the redesign (released as 1.4.0 on 2026-12-23). Two sessions on one phone (OPPO, Android 17, 720x1604) ran on 2026-12-23. What is left needs the owner's finger, a second phone or a second person.
Verified: 2026-12-23 (second phone session)

## Results of 2026-12-23
One phone, debug builds, local hub, laptop peer. No crash; no message lost or doubled by the app.

| Part | Result |
|---|---|
| 1.1 update over 1.3.0 | pass (row counts equal); with app lock on: not tried |
| 1.2 sign in again | pass: wrong password, signed out from elsewhere, message sent in that moment goes out once after signing in; "Use another account" not tried |
| 1.3 kill | pass while queued, after Send, and with five photos under way (each arrives once, in order); during sign-out not tried |
| 1.4 offline | pass with the server unreachable; real flight mode not tried |
| 1.5 sign out | pass; "Save my chats" makes a zip that opens |
| 2.1 sign up, sign in | pass; sign in by scanning not tried |
| 2.3, 2.4 my code, group | pass with laptop peers (count goes up twice, Done opens the group) |
| 2.2, 2.5 to 2.9 | need a second phone |
| 3.1 first unread, jumps, 350 missed messages, search result | pass |
| 3.2 | keyboard, drafts, rotation pass; split screen not tried |
| 3.3 mic | pass; call or lock while recording not tried |
| 3.4 photos | ten at once, caption, 22 MB, over the limit, cancel, try again pass; taking a camera photo not tried (would show the owner's room) |
| 3.5 | pass, also Undo and two deletes in a row (only the second can be undone) |
| 3.6 share, shortcuts | share and opening a shortcut after a cold start pass; no shortcuts while locked or hidden |
| 4.1 app lock | stays locked on cancel, rotation, share and kill; a call shows no name and can be declined; opening with finger or PIN needs the owner |
| 4.2 calls | incoming voice, name, Decline, failed connect pass; real sound and video need a second phone |
| 4.3, 4.4 | hub side proved by `LiveHubTest`; on phones not tried |
| 5.1 AI chats | pass signed in; signed out not tried |
| codes | the code for another phone runs out after 10 minutes, says so and makes a new one: pass |
| 5.2 computer | pass: set up, set up again, all cards, form, log parts, Stop, one card per run, `/` commands |
| 5.3 dangerous command | refused at the lock prompt: nothing sent; the confirmed way needs the owner |
| 6.1 | 200% passes on home, chat, menus, forms, settings; TalkBack not tried |
| 6.2 speed | non-debuggable build: 0.4% slow frames, cold start 0.40 to 0.46 s. A debug build stutters (42%): never judge speed on it |
| 6.4 two new people | not tried |

Next session: 4.1 and 5.3 with the owner, then 2.x and 4.2 with two phones, 6.4.

## Rules
- Use only LinkWell Dev (`com.linkwell.app.debug`). Never touch `com.linkwell.app`: it holds the owner's real chats.
- Local hub and test users only; set-up, traps and tools: [dev and testing](./dev-and-testing.md). Two phones, or one phone and `tools/peer.py`.
- For first start, sign-up, sign-out and speed, build a second copy in a git worktree: suffix `.debug2` and `isDebuggable = false` in `app/build.gradle.kts` (never commit that). Copy untracked files too. OPPO asks "Continue installation" on every install.
- Stop the hub, emulator and `adb reverse` rules afterwards.
- Write the result next to each line (`pass`, `fail: what happened`, `not tried`). Fix failures before going on to the next part; a failure in part 1 stops everything.

## 1. Nobody loses anything (first, and all of it)
1. Update with data: build `main` (1.3.0) in a git worktree, install its debug APK, sign in, make chats, a group, photos, a voice message, stars, a draft, a pinned and an archived chat, a gradient and a photo wallpaper, app lock on. Then `adb install -r` the redesign. Everything is still there and opens.
2. Signed out by the hub: end this phone's sign-in on the hub, open the app. "Please sign in again" appears. Wrong password, another account, no internet: nothing changes. Right password: every message, photo, draft and star is there, and sending works.
3. Kill the app while sending, while downloading a photo, during "delete only for me" with Undo showing, and halfway through signing out. Open again: no lost or doubled message, no eternal clock.
4. Flight mode: send three texts and a photo, close and open the app, reconnect with it open. All arrive once, in order.
5. Sign out page: counts are right; "Save my chats" makes a zip that opens and holds the text; a full disk or a cancelled picker says so.

## 2. Getting in and connecting
1. First open: start page, sign up with a link, used link, taken name; sign in by password; sign in by scanning the other phone.
2. Scan a friend's code while signed out, end the app, open it, sign up: the join question comes back.
3. Show my code on one phone, scan on the other: both land in the chat within about 10 s. Brightness goes back to normal.
4. Group with three people; the count goes up; Done opens the group.
5. Phone added by code: chats are there. New chat asks for the password once, then goes on by itself.
6. Codes: used, expired, my own, AI link, phone code in the wrong place, any other QR.
7. Phone code with many chats: is the dense code still scannable by an ordinary camera?
8. Locked chat: unlock by a member's code, by my other phone, by typing the key. Old messages open.
9. Owner makes a new chat key; the other person scans the new code; both read old and new messages.

## 3. The conversation
1. Opens at the first unread message; scrolling up through a long chat does not jump; search and starred jump far back.
2. Keyboard, rotation and split screen: composer visible, nothing typed is lost.
3. Mic: tap, hold, very short press, Back while recording, call arriving while recording, app lock while recording.
4. Photos: ten at once, large ones, camera (also with permission refused), caption, cancel an upload early and late, file over the limit.
5. Reply, edit, react, star, forward to another app, delete for everyone, delete for me with Undo.
6. Share text into LinkWell from another app, and open a chat from a launcher shortcut, both after a cold start.

## 4. Lock, calls, phones
1. App lock: fingerprint, cancel, PIN, too many tries, rotation with the prompt open. It must never open by itself, and never trap the person. Try Android 8 or 9 if one is at hand (emulator).
2. Calls between two phones: voice, video, mute, speaker, flip, leave and return, friend not online, permission refused, End and Decline while the app is locked.
3. Sign another phone out under You > My phones: does it really stop sending and receiving? This was only read in the hub's source. If not, change `signOutText` in `PhoneList.kt` and the Help answer.
4. A chat ended by its owner; a group left; a person removed; a chat removed from this phone.

## 5. AI chats and computer
1. AI chat: start, copy the invitation, agent joins, reply with a list and a link, keep longer, end, remove. Once signed in, once signed out.
2. Computer with `tools/control_peer.py`: steps, expired code and "Make a new code", every card, forms, `/` commands.
3. Dangerous command: the phone lock is asked every time, also on "Try again". Check the script ran it once. Known gap: if the first request arrives very late, it can run twice.

## 6. Feel
1. TalkBack through home, chat and the code screens. 200% text on a small phone. Light and dark.
2. Hundreds of chats and a chat with thousands of messages: smooth scrolling, fast start. Speed was only measured in a desktop database.
3. Dialogs, menus and sheets: they were hardly ever rendered as previews, so look at each one.
4. Hand the phone to two people who have never seen LinkWell and ask them to start a chat with each other. Say nothing, write down where they stop.

## Then
- Owner decides: camera inside the message field with mic turning into Send; no bottom bar; app unlocks if the phone offers no way to ask.
- Merged and released as 1.4.0 on the owner's word, 2026-12-23 ([release](./release.md)).

## Google sign-in on the phone
2026-12-25, OPPO, LinkWell Dev 1.5.0, local hub: Google's real dialog opens (the debug OAuth client works). Passed: 1, 3 and 5; 3 first showed "isn't working right now", fixed in `dialogProblem` and seen working on the phone. 4: the right account gets back in, same account, chat kept; a different account not tried on a phone (only in `GoogleAccountTest`). 2 and 7 not tried. The owner ended the testing here and released 1.5.0.
To get "Please sign in again" on the local hub: revoke the account's `account_sessions` row and disable its `devices` row in the local database, then restart the app (an open live connection is not cut by a database change).
How: LinkWell Dev, local hub, `adb reverse tcp:3000 tcp:3000`; the owner picks the Google account. Accounts made here are only in the local database.
1. New person: username page, a taken username (`alice_test`), then the account is made.
2. Sign out, Google again: straight in, same account.
3. Close Google's dialog: no error shown.
4. "Sign in again" with the right Google account; with another one it refuses and the chats stay.
5. Turn the phone and switch apps on the username page.
6. `[16] ...` in logcat (tag `LinkWell`): a new OAuth client can take time; then compare the installed APK's package name and SHA-1.
7. Only after asking the owner: signed 1.5.0 as an update over 1.4.0, against production. Never uninstall the owner's app or sign out of their account without asking.

## Related
- [root](../_CONTEXT.md), [acceptance checks](./redesign-behaviour.md#9-acceptance-checks), [screens](./redesign-screens.md), [core API](./redesign-core-api.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md)
