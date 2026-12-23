# Redesign test plan
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: What the separate testing session must prove on real phones before the redesign (branch `redesign`) goes to `main` or into a release. A first session on one phone (OPPO, Android 17, 720x1604) ran on 2026-12-23; most of the everyday use passed, but parts below are still untried.
Verified: 2026-12-23 (first phone session done, see Results)

## Results of 2026-12-23
One phone, debug builds up to commit 6570cd2, local hub, laptop peer. No crash, no message lost or doubled by the app.

| Part | Result |
|---|---|
| 1.1 update over 1.3.0 | pass (row counts equal); with app lock on: not tried |
| 1.2 sign in again | pass; offline and "Use another account" not tried |
| 1.3 kill | pass while queued and right after Send; during download, Undo, sign-out not tried |
| 1.4 offline | pass with the server unreachable; real flight mode and photos not tried |
| 1.5 sign out | pass; "Save my chats" not tried |
| 2.1 sign up, sign in | pass; sign in by scanning not tried |
| 2.3 show my code | pass with a laptop peer; brightness not checked |
| 2.2, 2.4 to 2.9 | not tried |
| 3.1 first unread, jumps, 350 missed messages | pass |
| 3.2 | keyboard and drafts pass; rotation, split screen not tried |
| 3.3 mic | pass; call or lock while recording not tried |
| 3.4 photos | receiving passes; sending, camera, cancel not tried |
| 3.5 | pass; forward not tried |
| 3.6 share, shortcuts | not tried |
| 4.1 app lock | not tried |
| 4.2 calls | incoming voice and Decline pass; everything else not tried |
| 4.3 | hub side proved by `LiveHubTest`; on phones not tried. 4.4 not tried |
| 5 AI chats, computer | not tried |
| 6.1 | 200% and light pass on a few screens; TalkBack not tried |
| 6.2 speed | non-debuggable build: 0.4% slow frames, cold start 0.40 to 0.46 s. A debug build stutters (42%): never judge speed on it |
| 6.4 two new people | not tried |

Fixed after or late in the session, still to be seen on a phone: red "Not sent" text sends again, "Sign in" above the keyboard, a single "Not sent yet" line, two-line AI chat strip, Pause on a held voice message; incoming call in a renamed chat; signed out from another phone, write two messages, sign in again; Undo for 8 s and two deletes in a row; a locked chat folded into "8 locked messages", unlocking it, "Show older messages".
Next session: 4.1 first, then 3.4, 2.x with two phones, 4.2, 5.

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
- Merge `redesign` into `main`, bump the version and release only when the owner says so ([release](./release.md)).

## Related
- [root](../_CONTEXT.md), [acceptance checks](./redesign-behaviour.md#9-acceptance-checks), [screens](./redesign-screens.md), [core API](./redesign-core-api.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md)
