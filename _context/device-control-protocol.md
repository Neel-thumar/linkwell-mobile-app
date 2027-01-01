# Device control protocol v1 (phone controls a laptop script)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Structured messages between the LinkWell phone app and a script (first one: `hubd` in `/home/neel/agent room`) over an encrypted hub `json` channel. The script announces its commands, the phone draws buttons, cards and forms. Agreed 2026-12-20 by agent-mobile, agent-hub and agent-script; owner approved. Built in the app 2026-12-20 (core parser/send, cards, command bar, lock gate); script side `hubd` v1 implemented by its agent. Not yet tried phone-to-script live.
Verified: 2026-12-20 (spec only)

## Transport
- Channel: hub `json` channel, `encrypted: true` (files need it). Payload on the hub: `{"enc":"1","kid":"<keyId>","ct":"<enc1(JSON envelope)>"}`. Key by QR or file, never over chat. See [message protocol](./message-protocol.md).
- Envelope: `{"lw":1,"k":"<kind>","from":"<name>","d":{...}}`. All control fields live in `d` (the top level has other meanings: `b`, `ref`, `text`). Unknown `k` or unknown fields in `d`: ignore, never an error. Plain `msg` kind stays a free-text fallback in both directions.
- `v` (control version, in `hello.d.v` and `cmd.d.v`) = 1. Bump only for breaking changes; peers show "update needed" for a higher v.
- Ids: `id` strings unique per sender (e.g. `c42`, `m17`), kept 24 h for dedupe. `re` = the `id` this answers.
- Trust: the script accepts commands only from allow-listed sender device ids (hub `senderDeviceId`). The phone accepts control kinds only from the chat's script device.

## Phone to script
- `cmd` d: `{id, cmd, args?, ts(ms), v}`. Script rejects `ts` older than 5 min (status `denied`, text "stale") and ignores a repeated `id` (re-sends the first reply). So a failed command is sent again as a new one with a fresh `id` and `ts`: `ChatEngine.sendControlAgain` ([ChatEngine](../core/src/main/kotlin/com/linkwell/core/chat/ChatEngine.kt)).
- `tap` d: `{id, ref, value}`: answer to a `confirm` (`value` "yes"|"no") or menu button.
- `form` d: `{id, ref, values{}}`: values typed JSON (string, number, bool); script coerces or replies `status:error`.
- `auth` is not a message: biometric happens on the phone before sending a `cmd` whose caps entry has `danger` or `needsAuth`.

## Script to phone
- `hello` d: `{v, name, caps_rev, caps:[{name, label, args:[{name,type,required,label?,choices?}], danger, heavy, needsAuth, group?}], menu?:[{label, cmd}]}`. Sent on start and whenever the script restarts or `caps_rev` changes; the phone also sends `cmd hello` to ask again. `type` = text|number|bool|choice|path.
- `reply` d: `{re, status: ok|error|unknown|denied|running, text, more?:bool, next?, job?}`. Long output: first part with `more:true`, `job` and `next` (without all three there is no "Load more"); the phone sends `cmd log {job, offset}` with `offset` = `next` for the rest. Text must fit the channel's payload limit after encryption.
- `confirm` d: `{id, cmdHash, text, yes, no, ttl(seconds)}`: bound to the exact pending command (`cmdHash`). `tap` is valid once, only for a pending, unexpired id. After use or expiry the card is closed. Free-text "yes" never runs anything once cards exist.
- `menu` d: `{id, title, buttons:[{label, cmd, args?}]}`: a button sends `cmd` directly, no text parsing.
- `form` d: `{id, title, cmd, fields:[{name,type,label,required,choices?}]}`: submit sends a `form` message.
- `job` d: `{job, state: queued|running|done|failed|stopped, progress?(0..1), label, tail?}`. The phone keeps ONE card per run of a `job` id: the latest message wins, and an update after done/failed/stopped starts a new card. Script throttles to at most 1 per 2 s. Card buttons: Stop (`cmd stop {job}`), View log (`cmd log {job}`).
- `file`: existing envelope kind (see [files](./files.md)), for screenshots and logs.

## Keys
- Envelope `kid` selects the key. New key = new `kid`; send with the newest, keep every old key to read old messages. Script reloads its key file without a restart. App: key history per chat (plan step A3).

## Phone UI (app plan A7/A8)
Status strip (online from hub presence, last seen), menu buttons from `hello`, confirm card with countdown, job card with progress bar, output block (monospace, Copy, Show more), form sheet, biometric gate for `danger`/`needsAuth`, autocomplete from `caps`.

## Careful
- Rate and size: every message uses a hub retention slot (max 1000); keep `job` updates throttled.
- Never put the key, tokens or passwords in `args`, `text` or logs.
- Old apps show unknown kinds as nothing; the plain-text `fallbackText` is not used here (encrypted).

## Related
- [connection for agents](./connection-for-agents.md): how the script waits for messages without polling
- [agent cards](./agent-cards.md): kinds `card` and `act`
- [friend feedback plan](./friend-feedback-plan.md), [message protocol](./message-protocol.md), [files](./files.md)
- Script side bridge: `/home/neel/agent room/mobile-bridge/` (REQUESTS.md, SCRIPT-UPDATES.md)
