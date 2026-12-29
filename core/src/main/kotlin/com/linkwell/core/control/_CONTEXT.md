# core/.../control
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Device control protocol v1: parse, build and summarise the structured messages a phone and a script exchange (menus, confirm cards, job cards, forms, commands).
Connects to: [core note](../../../../../../../_CONTEXT.md), spec [device control protocol](../../../../../../../../_context/device-control-protocol.md), [message applier](../chat/_CONTEXT.md), [protocol notes](../protocol/_CONTEXT.md).
Verified: 2026-12-23

## Files
### [Control.kt](./Control.kt)
- Does: `ControlKind`, `Control` (Hello, Reply, Confirm, Menu, Form, Job, and what the phone sends: Cmd, Tap, FormSubmit), `ControlCodec` (`parse`, `parseRaw`, `raw`, `summary`, builders `cmdData`/`tapData`/`formData`, `argsFromLine` typed positional args, `confirmExpired`, `collapseJobs`).
- How: all fields live in envelope field `d` ([Envelope.data](../protocol/Envelope.kt)). Stored in a message as `Content.CONTROL` with `raw` = `{"k":kind,"d":{...}}` (k first so DAO queries can match `{"k":"hello"`) and `body` = a one-line summary. `hello` rows are hidden (the command list), the rest show as cards.
- Careful: a `form` from the phone is a submit, from the script a form to fill: `parse(..., mine)` decides. Unknown fields are ignored. A message from any member is stored; trust is only enforced by the script (it accepts commands from allow-listed devices).
- `ControlCodec.again`: the data of a sent message with a fresh id (and `ts` for `cmd`).
- `collapseJobs`: one card per RUN: an update after done/failed/stopped starts a new card, because scripts reuse job numbers. The "running" reply is hidden once a card follows it.
- Used by: [MessageApplier](../chat/MessageApplier.kt), [ChatEngine.sendControl](../chat/ChatEngine.kt).
- Tests: [ControlTest](../../../../../../test/kotlin/com/linkwell/core/ControlTest.kt) parses every line of the script's own fixtures (`core/src/test/resources/control-v1.jsonl`, a copy of `/home/neel/agent room/fixtures/control-v1.jsonl`; refresh it when the script changes).
### [Cards.kt](./Cards.kt)
- Does: agent cards: `Block` types, `CardAction`, `CardCodec` (`card`, `act`, `actionData`, `formData`, `value`/`initial` for form inputs, `ordered`/`rawStart` to find a stored card). Spec: [agent cards](../../../../../../../../_context/agent-cards.md).
- Used by: [Control.kt](./Control.kt), [MessageApplier](../chat/MessageApplier.kt), app [AgentCards](../../../../../../../../app/src/main/kotlin/com/linkwell/app/ui/chat/AgentCards.kt).
- Tests: [CardsTest](../../../../../../test/kotlin/com/linkwell/core/CardsTest.kt).

Drawn by: [ui notes](../../../../../../../../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md) (ControlCards, ControlBar).
