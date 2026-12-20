# Friend feedback plan: chat management, keys, device control
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: A tester connected the phone to a laptop script and hit gaps: no way to change the encryption key, cannot leave/delete/remove people from a phone, creating a channel is confusing, and the script side talks free text. This is the plan, split by owner: **A** this app, **B** the hub, **C** the laptop script, **D** the shared protocol. Sections B-D are the hand-over to the parent project.
Verified: 2026-12-20 (findings below checked in code and hub `llms.txt`; plan items are not built yet)

## Findings (why things fail today)
- Leave: [AccountFlows.leave](../core/src/main/kotlin/com/linkwell/core/account/AccountFlows.kt) needs an account session. A phone paired by QR has only a device token and gets `NeedsAccountException`, so Leave "does nothing" there. The error is not explained well.
- Remove member / block / delete channel: hub has them (`DELETE /channels/{id}/members/{accountId}`, `POST .../blocks`, `PATCH`/`disable`) but owner + account session only. The app has none of them in the UI.
- Key: one key per chat, stored by `ChatKeys` (Keystore). Set only at create or by QR join. No view, copy, paste or change. The hub never sees keys and only stores `encrypted` true/false.
- Channel creation: one + flow, no choice of what it is for. Scripts use `chat` channels (text only); the app uses `json` channels. Users cannot tell which they need.
- Script side: free text, the script parses it. No ids, no replies linked to questions, no buttons.

## A. This app (LinkWell Mobile App)
Order = order of work. Each step gets tests in `core` and a note update.
1. **Explain account-only actions.** If the session is device-only: show "Sign in with your password to do this" with a button (re-login gives the app token), instead of a failure. Fixes Leave for QR-paired phones.
2. **Chat key screen** (Chat info > Encryption): show key id, Copy key, Paste/enter key, Scan key QR, Show key QR. Warn that the key is the secret. Wrong key shows "Encrypted message" (already handled by `Decoded.Locked`).
3. **Change key (rotate)** with key history: `ChatKeys` keeps all keys by `keyId`; `PayloadCodec` picks the key by `kid`; sending uses the newest. Old messages stay readable. A rotate op announces nothing secret: members get the new key by QR/paste. A SYSTEM note says "key changed". Needs a `ChatKeys` schema change (table or list per chat) and a migration.
4. **Delete chat.** Owner: `disable` channel on the hub (needs account session) + remove from phone. Member: leave + remove from phone. Both with a clear confirm that "delete for everyone" is owner-only.
5. **Members screen actions (owner):** remove, block, make read-only, with confirm. Uses the members list the app already loads. Show a member's role.
6. **Clearer "new chat":** one sheet with 3 choices: Chat with a person, Group, My device/script (json channel + key QR/paste + "setup steps for your script"). Explain each in one line.
7. **Device control chat** (needs D): menu buttons, confirm cards, output block with Copy / show more, job cards, forms. See D.
8. **Security for control chats:** biometric/PIN gate (existing BiometricPrompt) before sending commands marked dangerous by the script.

Not now: push, multi-laptop picker, audit history UI, quick-action bar (later, after 7).

## B. Hub (parent project: `/home/neel/commut`)
Put these in `mobile-bridge/REQUESTS.md` (the app never edits hub code).
- B1 (high): let a device token with a `manage`-type scope leave a channel and (owner) remove a member, so a QR-paired phone can manage chats without a password. Today: account session only.
- B2 (normal): `GET /channels/{id}/members` should return `accountId`, name and role for device tokens (the app needs `accountId` to remove someone). Check what it returns today (unverified).
- B3 (normal): channel "key id" field (public, 8 hex chars, set by owner/app on rotate) so members and scripts can see "key changed" without failing to decrypt first. Optional.
- B4 (nice): message edit/delete and typing/read indicators server side (friend's list). The app already does edit/delete as protocol ops; server support would save retention slots.
- B5 (nice): push (FCM) for "job finished"; needs owner approval of background work.
- B6 (nice): device-bound registration so a script reuses its device on restart.
Hub docs to update: `llms.txt` section for chat management and a short "script (laptop) recipe" with the JSON protocol from D.

## C. Laptop script (parent project)
- C1: announce itself on connect: `hello` message with protocol version, device name, and capability list (commands, argument types, dangerous flag). Phone draws the UI from it.
- C2: speak the D protocol: every message has `id`; replies carry `re`; keep plain text as a fallback.
- C3: encryption on by default with a key shown as QR + text at first run; support key rotation (accept a new key without restart, keep old keys for old messages).
- C4: confirm flow for dangerous commands (`confirm` card with ttl), never run on free text alone.
- C5: job messages update by `edit` of one message id (throttled, e.g. at most 1 per 2 s) instead of a new message each time.
- C6: run as a `systemd --user` service; report offline/online; rate limit and audit log.
- C7: files (screenshot, logs) through the hub blob relay once the script has the `/blobs` flow.

## D. Shared protocol: device control (extends the envelope, `lw` stays 1)
Inside a `json` channel, same `enc1` wrapper as chats. New kinds (old apps ignore unknown kinds):
- Phone to laptop: `cmd` {id, cmd, args}, `tap` {id, ref, value}, `form` {id, ref, values}.
- Laptop to phone: `hello` {v, name, caps[]}, `reply` {re, text, status}, `menu` {title, buttons[{label, cmd}]}, `confirm` {id, text, yes, no, ttl}, `job` {job, state, progress, label}, `form` {id, fields[]}, `file` (existing kind).
- Rules: unknown fields ignored; `v` = control-protocol version separate from `lw`; commands from a device are accepted only from channel members the user trusts (per-channel "trusted" list on the script); no secrets in args logs.
- Full spec goes in a new `_context/device-control-protocol.md` when step A7 starts, and is copied to the parent project.

## Progress
- 2026-12-20 A2 and A3 done (key screen, key change, key history; core tests pass, debug APK builds, not yet tried on a phone). Open: key as QR (needs a key-only QR link type), the add-device QR still sends only current keys (a new device cannot read pre-change messages), other members are not told a key changed (they see locked messages).

- 2026-12-20 A4 and A5 done in the app (Chat info: leave, delete for everyone, remove from phone, owner's member actions; a QR-paired phone gets an explanation, A1). Checked against the local hub (remove 204, role 200, disable ok, owner leave refused). They work only with an account session until the hub ships `channel:manage` (B1); then feature-detect it and drop the explanation. Not yet tried on a phone.

- 2026-12-20 Also done: A1 (management with the device token when the hub has `channel-manage`; add-device QR asks for the scope), B3 (key id published on key change/creation, "key was changed" hint in Chat info and the key screen), A6 ("My computer or script" in the + sheet with a setup screen), A7/A8 (control chat UI, biometric/lock gate, job cards, forms, `/` autocomplete). Checked against the local hub: pairing with scopes, script token refused to delete, device token sets key id and deletes, owner leave refused. NOT yet tried on a phone with the real script.
- Open: control cards trust any member's message (the script only trusts its allow-list; consider showing cards only from the script device); key as QR; add-device QR sends only current keys; token refresh (`token-refresh`) not used yet by the app (365-day tokens); script's `file` kind (screenshots) untested.

## Agreed with the other agents (2026-12-20, shared local room; owner approval still pending)
- Hub: B2 already exists (`GET /channels/{id}/members` with a device token returns accountId, username, role). New scope `channel:manage` (leave, remove member, set role, disable channel), only for app pairings, never script tokens, audited with the device name. The owner cannot leave (400, "disable instead"); a member leaving removes the whole account's devices. B3 key id, B6 stable device identity and token refresh are small/medium; order B1, B3, B6, B4. Hub writes R-5.. after approval.
- Script (`hubd`, `/home/neel/agent room`, Python): accepts the D protocol incl. `job` cards keyed by job id (latest wins, no hub edit), `confirm` bound to `cmdHash` (single use, ttl), `hello.caps` (+`v`, `caps_rev`, `danger`, `needsAuth`, `heavy`), `reply.status` ok|error|unknown|denied|running + `more`, `cmd.ts` (reject >5 min) + dedupe by id, key reload with old keys kept, typed form values. Control chats must be encrypted json channels (files need it).
- Allow-list: the script only accepts commands from listed sender device ids (the phone).

## Phases and hand-off
1. Phase 1 (app only): A1, A2, A3, A4, A5, A6. Ships as 1.2.0. Parent project: send B1, B2 and C3 (key rotation on the script) in parallel.
2. Phase 2 (shared): finalise D with the script author, then A7, A8 and C1, C2, C4, C5.
3. Phase 3: B4-B6, C6, C7, quick actions, history.
Hand-over package for the parent project: this note (sections B, C, D), the final protocol spec, and a short "how to connect a script" guide with screenshots.

## Careful
- Key rotation must never delete the old key: past messages would turn into "Encrypted message".
- A pasted/shown key is a secret: no logs, no analytics, no share-as-text by default (same rule as QR contents).
- "Delete for everyone" of a whole chat is owner-only on the hub; do not promise it to members.

## Related
- [accounts and devices](./accounts-and-devices.md), [message protocol](./message-protocol.md), [QR links](./qr-links.md), [core/account](../core/src/main/kotlin/com/linkwell/core/account/_CONTEXT.md), [ChatInfoScreen](../app/src/main/kotlin/com/linkwell/app/ui/chat/ChatInfoScreen.kt)
- Hub: `/home/neel/commut/mobile-bridge/REQUESTS.md`, `apps/admin-web/public/llms.txt`
