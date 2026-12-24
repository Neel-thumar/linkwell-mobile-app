# Redesign: what the user experiences
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Working spec for the redesign. This note decides structure, steps, words and behaviour; the design agent decides looks; builders check their screen against section 9. Paths below are relative to `app/src/main/kotlin/com/linkwell/app/` unless they start with `core/`.
Verified: 2026-12-23 (today's behaviour read in code and hub source, nothing run on a device; targets are not built)

Marks: **[E]** evidence (tester, owner decision, code). **[A]** my assumption. **[core]** needs a change outside `ui/`.

## 1. Who and why

| Rank | Job | Who | Basis |
|---|---|---|---|
| 1 | Read new messages and answer | everyone | [A], the app's reason to exist |
| 2 | Connect with a person beside me | everyone, once per contact | [E] QR is the only way in |
| 3 | Send a photo, voice message or file | everyone | [E] owner asked for and tried these |
| 4 | Call someone | two-person chats | [E] owner tried it |
| 5 | Find something said earlier | everyone, weekly | [A] |
| 6 | Use my account on a second phone | some, once | [E] built; frequency [A] |
| 7 | Talk to an AI agent; control my computer | owner, testers | [E] |
| 8 | Inspect or change encryption keys | owner, script users | [E] tester asked |

- Evidence is thin: one tester with a laptop script, and the owner's "seems complex". The tester found chat creation confusing, could not leave or delete from a QR-added phone, and could not manage keys ([plan](./friend-feedback-plan.md)). No ordinary user has been observed.
- Design for a person who uses WhatsApp, may read English slowly, may be 60, and never heard of a hub or key [A]. Jobs 7 and 8 stay complete, one level down.

## 2. What hurts today, worst first

1. **"Sign in again" erases everything without saying so [E].** `Navigation.kt:95-101` says "Sign in again to keep chatting"; the button calls `AppContainer.signOut()`, which deletes messages, files and keys. The hub keeps at most 1000 messages per chat, so losses can be permanent.
2. **Signing in with a password gives locked chats [E].** Keys travel only by QR, so `SignInScreen.kt` leads a returning user to a list of unreadable chats. The better path, scanning from the old phone, sits below "or".
3. **"Key missing" is a dead end [E].** `ChatScreen.kt:505` says "Scan this chat's QR code to unlock it" with no button and no word on who has the code. Scanning saves the key but nothing calls `ChatEngine.unlock`, so old messages stay locked (`ChatListScreen.kt:386-393`), and `hasKey` is not re-read (`ChatScreen.kt:267`).
4. **On a QR-added phone the main button always fails [E].** `Identity.canManage` is false, so New chat, New group, joining by scan and Add a device end in an error; the + button still offers them all.
5. **A newcomer with a friend's QR is turned away [E].** `SignInScreen.kt:140` says "Sign in first". Accounts need a sign-up link from whoever runs the server, but the "Join with invite" tab sounds like the friend's QR.
6. **Long silences [E].** A request can take 90 s (`OkHttpHub.kt`). Scan, Join, New chat and New group show nothing meanwhile, and `Runner` drops repeat taps silently.
7. **Nobody learns the scan worked [E].** The QR screen never changes when the other person joins, and "Waiting for someone to scan your code" can remain until their first message (`ChatEngine.resolveDirectTitle`).
8. **Every "New chat" tap makes another empty chat [E]**, titled with the user's own name. The hub's default cap is 50 per account.
9. **Phones are not really signed out remotely [E].** "Signed-in phones" › "Sign out" ends only the account session; that phone's device token keeps receiving messages. QR-added phones are not listed at all. Dangerous for a lost phone.
10. **Unsafe or wrong actions [E].** Gallery photos send on picking, with no preview (`ChatScreen.kt:190-192`). Message deletion has no confirmation or undo (612, 620). ⋮ offers "Leave chat" to owners, which the hub refuses (`ChatMenu.kt:130`). "Your copy stays until you remove it" is false: the code deletes it (`ChatInfoScreen.kt:237`, `:324`).
11. **Failed messages wait for a tap [E].** Offline text becomes "Not sent" and is never retried. A text caught by an app kill shows the clock forever (`recoverFiles` covers files only).
12. **Too many equal choices [E].** The New sheet has 6 rows, ⋮ has 9, Settings about 20. Add a device has 2 entrances, scan 3, agent rooms 3, in-chat search 2, app version 2.
13. **Jargon [E]:** hub, key, key id, device, device id, pairing code, agent room, script, plain chat, direct chat, server, relay.
14. **No notifications, said only deep in Settings [E].** People will conclude messages are lost [A].

## 3. New structure

One home, no bottom bar. A tab bar spends permanent space on places used monthly; Chats is the only daily destination.

```
Chats (home)
 ├ top: "Chats", search field, "You" with my photo
 ├ rows that appear only when relevant: connection line, update note,
 │  "AI chats · 1 active", "Archived"
 ├ chat list → Chat → ⋮ dropdown · Chat info
 └ bottom right: "New chat" → sheet
You
 ├ my photo and name; Add another phone; My phones; Starred messages; AI chats
 ├ Look and text size · Privacy and lock · Photos and storage
 ├ Help · Advanced · About and updates
 └ Sign out
```

| Today | Decision | Reason |
|---|---|---|
| Header icons: agent, scan, settings | Replace with "You" and my photo | Unlabelled icons must be learned; labelled rows are recognised |
| New sheet, 6 equal rows | 3 rows, then "Connect something else" (AI agent, computer) | Fewer unlike options to compare. General "choice overload" evidence is mixed; the case here is that 3 of 6 rows serve experts |
| Agent rooms icon | "AI chats" in You and New; a home row only while one exists | Free for non-users, one tap for users. Still a separate list (owner decision 2026-12-19) |
| My computer or script | "Connect a computer": New › Connect something else, and You › Advanced. Own computer icon, not a group | Kept complete for owner and tester |
| Encryption key row in Chat info | "Privacy" row in plain words; key tools behind its "Advanced" | Same power, no fear |
| Filter chips | Unread and Groups only, from 10 chats up. Drop "Direct" and "All" (tap again to clear) | Chips over 4 chats are noise |
| Chat top bar | Call, video (if supported), ⋮. Search moves into ⋮ | Name needs the room; search was there twice |
| Chat ⋮, 9 items | Search · Photos and files · Add people (group) · Wallpaper · Chat info · Leave | Still a dropdown at the button (owner). Starred, export and clear move to Chat info |
| Long-press in list | Keep the plain list: pin, unread, rename, archive, info | Owner preference |
| Add a device in New | Remove; lives in You | Not a chat |
| 3 welcome pages | One screen with the first decision | Pages are skipped, not remembered [A] |
| Voice in attach menu, "Share" beside "Forward", second version line, "More options" | Remove | Duplicates. Forward's picker ends with "Another app" |
| Server address | Sign-in: under "Advanced". You › Advanced | Only self-hosters need it |
| "Enter key sends" | Look and text size | Rare preference |

Reach: primary actions (New chat, Send, Scan, Answer) sit in the bottom third; the top holds rare ones.

## 4. Target flows

**4.1 First open.** One screen: "Private chats with people you know." Buttons: **I'm new**, **I already use LinkWell**. Third: **Scan a code**. Small and set apart: "Use an AI chat only".
- *I'm new:* step 1, sign-up link with a Paste button and "LinkWell is by invitation. Ask a friend who uses LinkWell. They can send you a link, or ask the person who runs LinkWell for one." and "Scan it from their phone" Step 2, username and password: "Write your password down. Only the person who runs LinkWell can reset it."
- *I already use LinkWell:* first **Scan from my other phone** ("Best: your chats open right away"), then **Use my password** ("Your chats stay locked. To open each one, someone in that chat has to show you its code.").
- *Has a friend's chat code:* preview it (works signed out), keep it encrypted on the phone until answered, 7 days at most: "Priya wants to chat with you", who can give out a sign-up link, and "We keep this code for up to 7 days." After sign-in show the join question straight away.
- Then an empty home with two buttons: **Show my code**, **Scan a code**.

**4.2 Start a chat.** New chat → **Show my code**.
1. Reuse an unused waiting chat if there is one; otherwise create one. Show the QR screen frame at once with progress inside it.
2. "Ask your friend to open LinkWell, tap New chat, then Scan a code."
3. While this screen is visible, check members every 5 s (`DeviceApi.members`). When someone joins: haptic, "Priya joined", open the chat.
4. The empty chat offers one tap to send "Hi 👋". Nothing is sent on its own.
Closing early leaves one "Waiting for your friend" row; tapping it shows the code again.

**4.3 Join by QR.** New chat → **Scan a code** → "Chat with Priya?" → **Start chat** → chat opens. Progress covers preview and join. Handle: used or expired, own code, phone-adding code, AI-agent link, not LinkWell, already a member (just open it, and unlock it). A group needing approval says so and creates no broken row.

**4.4 Group.** New group → name → **Create group** → code screen with "Anyone who scans this can join, for 7 days" and a live count "3 people joined". It stays open for more scans; **Done** opens the group.

**4.5 Call.** Buttons only with `caps.calls` / `caps.videoCalls`, in joined two-person chats. Before the first microphone request, one line of why. If offline: "Priya doesn't have LinkWell open. Calls only work when you both do." with **Send a message**. A call leaves a local line in the chat: "You called · No answer". Name big, status under it, End always at the bottom centre.

**4.6 Photo, voice, file.** Photos: pick → preview with remove, caption, **Send**. Files: the same with name and size. Voice: tap mic, speak, tap send, or bin. Upload shows progress and can be cancelled. Without `caps.blobs` hide the buttons.

**4.7 Find a message.** Home search shows people first, then messages; tap jumps and flashes. If nothing matches: "Nothing found on this phone. Older messages may not have been downloaded." Photos: chat ⋮ › Photos and files.

**4.8 Second phone.** You › Add another phone → three numbered steps → **Show code**. Show the 10-minute countdown; on expiry, **Make a new code**. New phone: "Opening your chats". It can then read and send. Its first try at New chat, Scan or Add another phone asks once: "Enter your password once to start new chats on this phone", which adds an app token to the existing identity **[core]**, without leaving the page. Say honestly that recent messages come over, not all history or photos.

**4.9 Locked chat.** Never show the word key. A panel replaces the composer: "This phone can't open this chat yet", button **Unlock** → sheet:
- "On Priya's phone: open your chat, tap your name at the top, then Show code. Scan it here." → **Scan code**.
- "My other phone has this chat": You › Add another phone › Show code, then scan here. If the username matches, import only keys this phone lacks, then unlock; do not redeem the pairing code. No wire change, but it leaves an unused device on the hub.
- "Type a chat key" (Advanced).
After any of these call `engine.unlock` and re-check `hasKey`. If some messages stay locked: "Some older messages can't be opened on this phone."

**4.10 Offline or waking.** Saved chats show immediately; the connection never blocks reading or typing.

| State | Home line |
|---|---|
| under 3 s | nothing |
| 3-10 s | "Connecting…" |
| over 10 s with internet | "LinkWell is waking up. This can take a minute." |
| over 75 s, or the server refuses | "Can't connect. Trying again…" + **Try now** |
| no internet | "No internet. You can still read and write. Keep LinkWell open to send." |
| back after 5 minutes or more | at once "Checking for new messages…", then "Up to date" for 2.5 s; any trouble above wins |

- Distinguish the last row with `ConnectivityManager` (needs `ACCESS_NETWORK_STATE`) **[core]**. Nielsen's limits set the timing: about 1 s keeps flow, about 10 s keeps attention ([source](https://www.nngroup.com/articles/website-response-times/)).
- Messages written offline show the clock and "Not sent yet. Keep LinkWell open to send it." (under the last one of several), and send in order on reconnect **[core]**. Auto-send only when the request surely never left; after a timeout keep "Not sent. Tap to try again", since a blind retry could send twice.
- Pull down on the list to check now (`ForegroundSync.refreshNow` exists).

**4.11 Sign out, and being signed out.** You › Sign out opens a page, not a dialog: what goes ("412 messages in 6 chats will be deleted from this phone"), what helps (**Add another phone first**, **Save my chats**), then **Sign out and delete**. If offline, add: "You're offline, so LinkWell may keep listing this phone as signed in."
- Signed out by the server: "Please sign in again. Your chats are safe on this phone." Ask for the password in place; same server and username keeps the database and keys, and gets a new device **[core]**. Choosing another account goes through the page above. Until built, the dialog must state the deletion and offer export.

**4.12 AI agent.** AI chats → **Start an AI chat** → optional topic → "1. Copy this invitation. 2. Paste it into your AI app. 3. Come back here." → **Copy invitation** (Share second) → "Waiting for your AI agent to join" → chat. Always visible: "Not private: LinkWell can read AI chats" and "Ends tomorrow at 14:05" with **Keep longer**. End and Remove both live in ⋮. Joining is one row: "Join with a code or link".

**4.13 Leave and delete.** Member: "Leave chat". Owner: "End this chat" (or group) in Chat info, with Archive offered instead; never show Leave to an owner. Message: one **Delete** → "Delete for everyone" / "Delete only for me" / Cancel. "Only for me" also offers Undo for 8 s; delay removing its file until then **[core]**.

## 5. Words

| Old | New | Note |
|---|---|---|
| hub, server | LinkWell | "Server address" only in Advanced |
| device | phone | "computer" for scripts |
| QR, invite, pairing QR | code | "Show my code", "Scan a code" |
| pairing code (script) | one-time code | Computer setup only |
| encryption key | chat key | Advanced only |
| key missing, locked | "This phone can't open this chat yet" | |
| end-to-end encrypted | "Private: only people in this chat can read it" | Technical term once, in Help and Privacy |
| agent room, agent | AI chat, AI agent | |
| script, command list | computer, actions | |
| direct chat, plain chat | chat; "Not private" when unencrypted | |
| gone, no access | "You're no longer in this chat" | |
| clear history | "Delete messages from this phone" | |
| read only | can read, can't write | |
| export | save a copy | |

Copy rules: one idea per sentence, about 12 words; say what happened, then what to do; buttons are verbs naming the result, never "OK" or "Yes" for a consequence; no blame, no codes, no raw exception text; name people; scope every deletion ("from this phone", "for everyone"); never promise delivery, notifications or total secrecy (the server still sees who writes when).

## 6. Exact strings

| Place | String |
|---|---|
| Home, empty | **No chats yet** / "Sit next to a friend. One shows a code, the other scans it." / Show my code · Scan a code |
| New sheet | **New chat** / "Show my code: a friend scans it to chat with you" / "Scan a code: a friend is showing you one" / "New group: one code for everyone" / "Connect something else: AI agent or computer" |
| QR, person | **Let your friend scan this** / "Works for one person, for 7 days." |
| QR, group | **Scan to join {group}** / "Anyone who scans this can join, for 7 days. Show it only to people you trust." |
| QR, own phone | **Scan with your new phone** / "This code opens your chats. Show it to nobody else." |
| Invite someone new | **For a friend without LinkWell** / "You send them a link. With it they make their own account. Each link works once, for one person, and for 7 days." / Make an invite |
| Sign-up link on a signed-in phone | **This link is for someone new** / "It makes a new account, and you already have one. The link still works for the person it is meant for." |
| Waiting row, locked row | "Waiting. Tap to show the code" / "Locked. Tap to open" (one line at 360 dp) |
| Locked messages | "1 locked message" / "8 locked messages", a tap unlocks; "Locked message" in quotes and on home |
| Many pages of only locked messages | "Show older messages" |
| Top bar of a chat of two | "Online" / "Seen 17:59" / "Seen yesterday" / "Seen 12 Dec"; Chat info has the long form |
| First message sent, once | "Priya will see this when they open LinkWell." |
| Notice after first chat, closable | "Open LinkWell to get messages. It can't alert you yet." |
| Chat, empty | "Private: only people in this chat can read it." / Say hi 👋 |
| Slow action, after 5 s | "LinkWell is waking up. This can take a minute. Keep this open." |
| Network error | "Couldn't connect. Check your internet, or try again in a minute." |
| Wrong password | "That username or password isn't right." |
| Used or expired code | "This code was already used or is too old. Ask for a new one." |
| Not our code | "This isn't a LinkWell code." |
| Own code | "This is your own code. Your friend needs to scan it." |
| Leaving with a recording | **Delete recording?** / "Your voice message isn't sent yet. If you leave this chat now, it is gone." / Delete recording · Keep it |
| After three chats on the only phone, closable | "Your chats are only on this phone. If you lose it, they are hard to get back." / Add another phone |
| Any instruction that leads to You | "tap You at the top of Chats" (`TAP_YOU`) |
| Unknown error | "Something went wrong. Please try again." |
| File expired | "This file is no longer available. Ask {name} to send it again." |
| Delete messages | **Delete all messages in this chat?** / "All {n} messages are deleted from this phone. Others keep theirs. You can't undo this." / Delete messages |
| Leave group | **Leave {group}?** / "You won't get new messages. Old ones stay on this phone." / Leave |
| End chat (owner) | **End this chat?** / "Nobody can write here again. It disappears from your phone. Others keep their messages." / Archive it instead · Save a copy first · End chat |
| Delete for everyone (message) | "It is removed from everyone's chat. Someone may have already read it." |
| Remove person | **Remove {name}?** / "They get no new messages. They keep what they already have." / Remove |
| Sign out | **Sign out of this phone?** / "Your messages and photos here will be deleted. LinkWell can't bring them all back." / Sign out and delete |
| Change chat key | **Make a new chat key?** / "Others can't open new messages until they scan the new code." / Make new key → then the code screen |
| App lock | "Ask for my fingerprint, face or PIN" |
| Hide in recents | "Hide my chats in screenshots and recent apps" |

## 7. Add, defer, drop

| # | Add | Need |
|---|---|---|
| 1 | Keep history when signing in again [core] | Prevents the worst loss |
| 2 | Unlock by scanning, including from my own other phone | Ends the dead end |
| 3 | Live "joined" on the code screen | Proof that the only way in worked |
| 4 | Send when connected [core] | Trust in a sleeping server |
| 5 | "New messages" divider; open at the first unread | With no alerts, people return to batches |
| 6 | Photo and file preview before sending | Prevents wrong-photo mistakes |
| 7 | Held chat code through sign-up | Friend's code works on day one |
| 8 | Password-once upgrade on QR-added phones [core] | Makes the main button work |
| 9 | Pull to check, with "Checked just now" | Control where nothing is pushed |
| 10 | Save a copy of all chats (one zip of text files) | Safe sign-out. Warn that the copy is not protected |
| 11 | Help: five short answers (no alerts, codes, lost phone, privacy, calls) | One place for the truth |
| 12 | Call lines in the chat | "Did I miss it?" |

- Optional after these: "Notes to me", a private chat with yourself that also works across phones; it uses one of 50 chat slots.
- Not now: restorable backup (valuable, but key handling needs its own design); local "remember to check" reminders (needs the owner's OK and can nag); multi-select; widget; tablet layout.
- Drop: items marked Remove in section 3, the "Direct" filter, ≈ sizes per chat in Storage beyond a simple sorted list.
- Do not add streaks, "come back" prompts, typing pressure, invite nags or red badges for non-messages.

## 8. Principles that settle arguments
- **Loss weighs more than gain:** anything that destroys data names the amount and scope, offers a way out first, and is never the highlighted button. Reversible things (archive, pin, unread) never ask.
- **Recognition over recall:** icons outside the chat top bar carry text ([NN/g](https://www.nngroup.com/articles/icon-usability/)). Instructions sit on the screen where they are needed, not in a tour.
- **Feedback:** every tap changes something within 100 ms; work over 1 s shows progress; over 5 s says why.
- **Honest trust:** state limits before they bite. A missed message blamed on the app costs more than a plain notice.
- **Access:** targets 48 dp or more, text contrast 4.5:1, no meaning by colour alone, works at 200% font size, screen-reader labels, long-press never the only way.
- **Expert load:** advanced things are one labelled step away, never deleted, never on the ordinary path.

## 9. Acceptance checks
State 2026-12-23. `[x]` met by the code (read, and unit-tested or rendered where possible). `[~]` built, but only a phone or a running server can prove it. `[ ]` not met. A first phone test ran on 2026-12-23; points without "seen on the phone" were not confirmed there.

**All screens**
- [x] No user-visible "hub", "device", "token", "script", "room", "pairing" outside Advanced and computer setup; "key" only there and in Privacy › Advanced. **Met; "Type a chat key" also stands in the Unlock sheet, as a small link.**
- [x] Every `Runner` action shows progress; a tap while busy is visibly disabled, not ignored. **Met.**
- [x] No raw exception text reaches a snackbar; `friendlyError` ends in the generic string. **Met, FriendlyErrorTest.**
- [x] QR content is never copyable, shareable or logged. **Met; only the computer setup copies its values, marked sensitive.**
- [~] Usable at 200% font size; every icon button has a content description. **Needs a device: rendered at 200%; TalkBack and the real font setting not tried.**

**First open and sign-in**
- [x] One welcome screen, two main choices; server address only under Advanced. **Met.**
- [x] Password sign-in warns about locked chats before submitting. **Met.**
- [x] A newcomer with a friend's code learns who can give a sign-up link. **Met on the join question, sign-up step 1, the code screens and in Help.**
- [x] A button never refuses silently: tapping it with something missing marks the field. **Met, AuthFormsTest. Send and dialog buttons stay disabled while empty.**
- [~] A chat code scanned signed out leads to its join question after sign-in, also when Android ended the app before; it is stored only encrypted. **Needs a device: scan signed out, end the app, open it, sign in.**

**Home**
- [x] Top bar holds title, search and "You" with my photo only; New sheet has 3 rows plus "Connect something else", and "Invite someone new" where the server allows it. **Met.**
- [x] AI chats row only while one is active or unread (else under You); Archived after the last chat, when not empty; filters only from 10 chats. **Met.**
- [x] Never two waiting chats made by Show my code; a waiting row never shows my own name or "say hi". **Met (`unusedWaitingChat`).**
- [x] A draft shows even in a chat without messages (today `ChatListScreen.kt:428` hides it). **Met.**
- [~] After a longer absence "Checking for new messages…" comes at once, then "Up to date". **"Can't connect" and "Up to date" seen on the phone; the first not.**
- [x] At most one note at a time: update, alerts, only on this phone. **Met; the last asks the server whether another phone exists.**
- [~] The five connection states of 4.10 are distinct, and none covers the list. **Needs a device: words and timing are in code; a sleeping server and flight mode not tried.**

**Code screens**
- [~] Person code opens the chat within about 10 s of a join with the app connected; polling stops when the screen is hidden. **Needs a device: two phones.**
- [~] Group code shows the joined count. Phone code shows a countdown and can be renewed. **Needs a device: code and renewal built, the count needs a second phone.**

**Chat**
- [x] ⋮ is a dropdown at its button with at most 6 items; owners never see Leave. **Met.**
- [~] A locked chat has an Unlock button; after a valid scan old messages open without leaving the chat. **Needs a device: all three ways are wired; needs real codes.**
- [x] Picked photos never send without a Send tap. **Met.**
- [x] Message delete always asks for scope; "only for me" can be undone. **Met; Undo shows for 8 s (see decisions in redesign screens).**
- [x] Opens at the first unread message with a divider. **Met, seen on the phone with 14, 16 and 353 waiting.**
- [~] Offline text says "Not sent yet. Keep LinkWell open to send it."; no message shows the clock after an app restart. **Needs a device: kill the app while sending. A queued message keeps its clock on purpose, because it is still sent.**
- [~] Back with a recording asks first; holding the mic records and letting go stops, a tap records until send. **Needs a device: gesture and timing.**
- [~] A dangerous computer command always asks for the phone's lock, also when it is tried again, on Android 8 and 9 through the keyguard page. **Needs a device and a script.**
- [x] Ticks are explained in Help and as a word in the message's sheet. **Met.**
- [x] Call and attach buttons follow `HubCapabilities`. **Met; call buttons are also hidden while a chat waits for its friend.**

**Chat info**
- [x] Has a "Show code" row in every chat I may invite to, two-person chats included (4.9 depends on it). **Met.**
- [x] Privacy row is a plain sentence; key tools are behind Advanced and complete (show, copy, enter, change). **Met.**
- [~] After a key change the code screen for members opens. **Needs a device: against a server.**
- [x] Exactly one of Leave / End this chat / Remove from this phone, matching my role. **Met, ChatInfoTest; offline and unknown it shows none and says why.**

**You**
- [x] At most 12 rows on the first level; Sign out is last and leads to a page with counts and safer options. **Met, 11 rows.**
- [x] "My phones" does not claim another phone stops getting messages. Until that is possible: "This stops the phone from starting chats or adding people. It can still read messages." **Met in another way: signing a phone out now really stops it (`disableDevice`), so the page says that. Never tried against a server.**
- [~] On a QR-added phone, actions needing the account ask for the password instead of failing. **Needs a device: a phone added by code.**

**Calls** [~] An unreachable person offers "Send a message". [~] Refused camera still allows voice. **Both built; need a device.**

**AI chats and computer**
- [x] The not-private line and end time are visible without a menu; remove is possible without long-press. **Met.**
- [~] Computer setup is numbered steps with the 10-minute limit visible; everything the tester used (actions, forms, lock check, key) still works. **Needs a device: steps and time limit are met; cards, forms and lock check need a script.**

## Careful
- Scanning a chat code as an existing member is safe: the hub answers `already_member` and does not use the code up.
- A chat code carries only the current key; messages from before a key change may stay locked.
- Navigation keys hold ids only since 2026-12-23 ([NavKeys](../app/src/main/kotlin/com/linkwell/app/NavKeys.kt)); keep codes, links and message text out of them.
- New unsent-message and re-sign-in behaviour must keep the wire protocol and hub API unchanged.

## Decisions
- 2026-12-23 One home without a bottom bar, because only Chats is used daily.
- 2026-12-23 Chat ⋮ keeps the dropdown form but drops starred, export and clear to Chat info (replaces the 2026-12-20 item list in [local chat features](./local-chat-features.md)), because nine equal items hid the common ones.
- 2026-12-23 "End this chat" (replaces 2026-12-23 "Delete chat for everyone"), because other people keep their copies.
- 2026-12-23 Words say that LinkWell must stay open to send, because there is no background work (owner's rule).
- 2026-12-23 AI chats stay a separate list, shown on home only while one is active or unread, and Archived stands after the last chat (replaces 2026-12-23 both above the chats), because on a real phone only four chats fitted.
- 2026-12-24 "Invite someone new" stands in the New chat sheet and under my code, not under You, because that is where a person notices that a friend has no account, and You is at its 12 rows.

## Open items
- Owner to confirm: no bottom bar; whether signing out a lost phone needs a new hub request (disable another phone's device token).
- Test with 3-5 people who have never seen the app: first chat, second phone, locked chat. All [A] marks depend on it.

## Related
- [root](../_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [design system](./design-system.md), [redesign screens](./redesign-screens.md), [local chat features](./local-chat-features.md), [QR links](./qr-links.md), [accounts and devices](./accounts-and-devices.md), [agent rooms](./agent-rooms.md), [calls](./calls.md), [files](./files.md), [sync](./sync.md)
