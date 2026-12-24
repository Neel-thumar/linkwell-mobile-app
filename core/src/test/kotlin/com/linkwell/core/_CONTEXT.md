# core tests
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: JVM tests for core. Run `./gradlew :core:test`.
Connects to: [core note](../../../../../../_CONTEXT.md).
Verified: 2026-12-24

## Files
### [CodecTest.kt](./CodecTest.kt)
- Does: enc1 test vector and round trips, payload encode/decode for all channel kinds, QR link round trips.
### [AgentRoomsTest.kt](./AgentRoomsTest.kt)
- Does: `AgentLinksTest` (link formats) and `AgentRoomsTest` (join, chat without duplicates, idempotent retry, lost answers (matched by sync, second copy healed, two equal texts), a kill while sending, start + invite, agent link refused, extend/replace/close, 401 → ended) against a fake one-room hub.
### [UpdatesTest.kt](./UpdatesTest.kt)
- Does: release feed parsing (only published `android-v*` with an APK, notes without the install text, digest) and version comparison.
### [FilesTest.kt](./FilesTest.kt)
- Does: FileCrypto round trip/tamper/wrong key; photo through the fake relay (store sees only ciphertext, receiver decrypts, ack), damaged → FAILED, gone → EXPIRED, failed upload retried once, encrypted-chat and size rules, progress and cancel (while uploading, while announced, while queued), delete for everyone removes the file.
### [ChatEngineTest.kt](./ChatEngineTest.kt)
- Does: two simulated phones on a fake hub: delivery, dedupe, edit/delete same-device rule, reactions, pending ops, paging, unlock, direct titles, gone chats, change feed (only changed chats synced, new chat id refreshes list, catch-up finds out-of-order commits), direct-chat title learned after a late join, group rename (newest wins, survives list refresh), read events move ticks without reading the chat, peers refresh on a new version.
### [OkHttpHubTest.kt](./OkHttpHubTest.kt)
- Does: MockWebServer checks for cookie + CSRF, body-less PUT, bearer + peek, error mapping, capabilities flags, app sign-in (bearer, no CSRF/cookie, no password kept), app-token 401 without re-login, sign-out order, changes query.
### [LiveHubTest.kt](./LiveHubTest.kt)
- Does: end-to-end run against the real local hub; skipped unless `LINKWELL_LIVE_HUB=1`. See [dev and testing](../../../../../../../_context/dev-and-testing.md).
- Careful: never point it at production; each test signs in twice (user A; user B for the lost-phone and linking checks) with new devices and ends only those. Leaves chats "LinkWell live check…" on the test accounts; a phone signed in as user A may show the first one with a message it cannot open (the key is new in every run).
### [Fakes.kt](./Fakes.kt)
- Does: `FakeStore` (incl. `otherSenderName`, attachments), `FakeKeys`, `FakeMedia`, `FakeHub` (+ read events, peers, avatars, blobs with an in-memory object store `transfer`) (cursor rules like the real hub, global-cursor `changes`, `inject` for out-of-order messages, `reads` log).
- Careful: pages are newest first like the hub's, also with `after`. Still unlike the hub: ids are in order (the hub's are random UUIDs), pages carry no `readers`, old messages are never trimmed, an unknown `replyTo` is accepted (the hub refuses it).
### [SendingTest.kt](./SendingTest.kt)
- Does: offline queue and order, unclear → FAILED, no second copy on retry, recovery after a kill, commands sent again; receiving: position moves to the newest, 250 missed messages, edits and a delete in one page, a stuck position repairs itself; signed out by the hub: refused messages wait, other refusals and commands do not.
### [LiveSyncTest.kt](./LiveSyncTest.kt), [FakeLive.kt](./FakeLive.kt)
- Does: the live connection against engine and fake hub in virtual time: connect order, gaps, reconnect, more than 50 chats, own echo before the answer, late commits, reads, calls, typing, endings. `FakeLive` is as strict as the hub (fields, frame rate, 50 subscriptions).
### [LivePartsTest.kt](./LivePartsTest.kt)
- Does: `OkHttpLive` against MockWebServer (headers, close codes, refusals), pacing, `TypingSender`, `LiveFallback`.
### [ReviewBugsTest.kt](./ReviewBugsTest.kt)
- Does: one test per bug proven in the 2026-12-23 review (double send, missed late commit, file left after delete, stale app token), now fixed; also hosting error pages and making a new key (refused, lost answer, kill).
### [EngineWorkTest.kt](./EngineWorkTest.kt)
- Does: how many writes a sync makes, delete with undo (incl. kill), keys and unlocking, watching joins, call lines.
### [GoogleAccountTest.kt](./GoogleAccountTest.kt)
- Does: Google sign-in, sign-up with a ticket, signing in again (same device, never a new account) and the capability, against a mock hub. Covers [AccountFlows](../../../../../main/kotlin/com/linkwell/core/account/AccountFlows.kt).
### [AccountAgainTest.kt](./AccountAgainTest.kt)
- Does: sign in again (same device, other account refused, failure changes nothing), password once, joining a known chat, invite reuse, keys from my other phone, roles.
### [SessionDeviceTest.kt](./SessionDeviceTest.kt), [SignUpInvitesTest.kt](./SignUpInvitesTest.kt)
- Does: linking the app session (once, quiet failure, again for every new session), signing phones out (linked, unlinked, half); sign-up invites (link, open ones only, tokens kept and dropped, 403/409).
### [terminal/PairingTest.kt](./terminal/PairingTest.kt), [terminal/TerminalLineTest.kt](./terminal/TerminalLineTest.kt)
- Does: terminal code parsing, sealed answer, wake vectors, `connectComputer` against a mock hub; the SSH line against the real Go programs (only with `LINKWELL_TERMINAL_BIN`). See [terminal](../../../../../main/kotlin/com/linkwell/core/terminal/_CONTEXT.md).
### [SetupFlowsTest.kt](./SetupFlowsTest.kt)
- Does: phone codes (end time, replaced, used, expired, failed), computer set-up (every step refused: nothing left; no connection: cleaned later), new code for an existing computer, against a small scripted hub.
### [CallEngineTest.kt](./CallEngineTest.kt)
- Does: the call state machine and the line each call leaves in the chat.
