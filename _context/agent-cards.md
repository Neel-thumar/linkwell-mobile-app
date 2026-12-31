# Agent cards (messages made of blocks)
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: A program on a computer sends cards made of generic blocks (status, fields, buttons, forms...) to the phone and gets taps back. The app knows only the blocks, never what they are about, so new features need changes on the computer only. Extends [device control](./device-control-protocol.md): same encrypted json channel and envelope, two more kinds.
Verified: 2026-12-29 (code and JVM tests; not tried with a real program)

## How it works
1. `card` (computer to phone): `d` = `{id, rev, from:{name}, thread_title, text, blocks[], expires_at, say}` (`say`: words for [voice mode](./voice-mode.md)). Other fields are ignored. `id` max 64 characters. Parsed by [Cards.kt](../core/src/main/kotlin/com/linkwell/core/control/Cards.kt).
2. Update: the WHOLE card again with the same `id` and a higher `rev`. [MessageApplier](../core/src/main/kotlin/com/linkwell/core/chat/MessageApplier.kt) changes the stored row in place, like an edit: no new row, not unread. Same or lower `rev`, or another sender: does not touch it.
3. Blocks: `text` (plain|markdown), `status`, `fields`, `actions`, `progress`, `list`, `table`, `code`, `form`. Unknown or malformed: the block's `fallback`. Without blocks: `text`. Drawn by [AgentCards.kt](../app/src/main/kotlin/com/linkwell/app/ui/chat/AgentCards.kt).
4. `act` (phone to computer): `{id, v, ts, type:action|form, ref:<card id>, rev, action_id|form_id, label, danger?, data?, values?}`. `data` goes back untouched. `rev` is the one the user saw when tapping, also when the card changed under the confirm question.
5. Button states: "sent" until a newer `rev` or 60 s, then it can be tapped again; `single_use` stays used once answered; `expires_at` of button or card; `disabled`. Read from this phone's own `act` rows, nothing extra is stored.
6. `style: danger` asks for the phone's lock, also on "Try again". `confirm` asks a question first.
7. A text reply (button "Reply" on the card) is a normal `msg` with the hub's `replyTo` = hub id of the card's first version.

## Why it is this way
- 2026-12-29 No `/agent/v1` endpoints on the hub: the hub cannot read encrypted chats, and its generic messages already cover it.
- 2026-12-29 Whole card instead of a patch: no merging on the phone, and sending again after a lost answer is safe (the hub has no idempotency for channel messages).
- `primary` looks like a normal button: marigold is kept for the one next step of a screen.

## Careful
- `raw` is stored with `id` first (`CardCodec.ordered`): the lookup matches the start of the text (`rawStart`). Changing that order orphans stored cards.
- App 1.6.0 and older ignore `card` completely.
- Notifications still say only "New message"; the sender asks for one with the hub's `notify: true`.
- Every update is a hub message: one retention slot (max 1000) and one database wake-up. Senders should batch progress.

## Open
- Released in 1.7.0 (2026-12-31). On a phone only simple text cards that change were seen (2026-12-31): try blocks, buttons and forms with the real program. Not built: reactions on cards, `file` block (shows its fallback), separate views per thread.

## Related
- [device control](./device-control-protocol.md), [message protocol](./message-protocol.md), [core/control](../core/src/main/kotlin/com/linkwell/core/control/_CONTEXT.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md)
