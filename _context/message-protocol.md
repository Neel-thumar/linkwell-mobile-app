# LinkWell message protocol (v1)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: What LinkWell apps put inside hub messages so app-to-app chats get edit, delete for everyone and reactions, which the hub itself does not have. The hub only relays; every app applies the rules.
Verified: 2026-12-20

## How it works
1. App chats are hub channels of type `json`, encrypted (`enc1`) by default. Created by [AccountFlows.createChat](../core/src/main/kotlin/com/linkwell/core/account/AccountFlows.kt).
2. Each message payload is an [Envelope](../core/src/main/kotlin/com/linkwell/core/protocol/Envelope.kt): `{"lw":1,"k":kind,"b":body,"from":name,"ref":hubMessageId,"e":emoji}`.
   - `msg`: a message (`b` = text). Replies use the hub's own `replyTo` field, not the envelope.
   - `msg` may carry `via: "voice"` (it was spoken) and `say` (short words to read aloud): [voice mode](./voice-mode.md).
   - `edit`: `ref` = target hub id, `b` = new text.
   - `del`: delete for everyone, `ref` = target.
   - `react`: `ref` = target, `e` = emoji; empty `e` removes this device's reaction.
   - `file`: a photo, voice note or document in the hub's file relay; `f` = {id, key, sha, mime, size, name, w, h, dur, thumb}, `b` = caption. Encrypted chats only. See [files](./files.md).
   - `name`: renames a group for everyone, `b` = new name (max 80). Any member may; the op with the highest hub cursor wins. Each one shows as a SYSTEM note ("alice renamed the group to …"). The hub channel name is not changed (only the owner could, and only with the account session).
3. [PayloadCodec](../core/src/main/kotlin/com/linkwell/core/protocol/PayloadCodec.kt) wraps it:
   - encrypted json channel: `{"enc":"1","kid","ct"}` where ct = enc1(JSON of the envelope). The hub enforces this shape.
   - unencrypted json channel: the envelope plus `text` (a readable fallback for the hub's web chat, which shows only `payload.text`).
   - `chat` channels (web, scripts): plain `{"text"}` or `enc1.<kid>.<ct>` text; only `msg` is possible there.
4. Incoming: [MessageApplier](../core/src/main/kotlin/com/linkwell/core/chat/MessageApplier.kt) decodes and applies rules:
   - `edit`/`del` count only if sent by the same hub device that sent the target (the hub identifies devices, not people; `from` is just a label).
   - ops whose target is not stored yet wait in `pending_ops` and apply when the target arrives (paging older history can deliver the edit before the message).
   - applying the same hub message twice is a no-op.

## Why it is this way
- The hub has no edit/delete/reaction API and keeps only the newest N messages; a client protocol adds features with no server change.
- `ref` uses hub message ids (known after publish), so no client ids are needed.
- Same-device rule: the only sender identity the hub guarantees.

## Careful
- Extending: add a kind constant in `Envelope.Kind` and handle it in `MessageApplier`; old apps ignore unknown kinds and fields. Only a breaking change bumps `lw`; apps show "Update LinkWell" for a higher version.
- Delete for everyone is cooperative: the ciphertext stays on the hub until retention trims it, and a modified client could ignore `del`.
- An edit/delete sent from another of my own devices is ignored (same-device rule). Known limit; a future fix could sign ops with an account key.
- Apps older than 2026-12-19 ignore `name` ops and keep showing the hub channel name.
- Every op is a hub message and uses one retention slot (max 1000 per channel).

## Related
- [core/chat notes](../core/src/main/kotlin/com/linkwell/core/chat/_CONTEXT.md), [core/protocol notes](../core/src/main/kotlin/com/linkwell/core/protocol/_CONTEXT.md)
- [QR links](./qr-links.md), [sync](./sync.md)
- Hub side: `/home/neel/commut` llms.txt sections "Optional encryption (enc1)" and "Sync recipe".
