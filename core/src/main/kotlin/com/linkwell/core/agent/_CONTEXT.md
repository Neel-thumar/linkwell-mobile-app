# core/.../agent
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Agent rooms (hub "agent connect", phone seat): links, HTTP client and room logic. No account, no encryption.
Connects to: [core note](../../../../../../../_CONTEXT.md), topic: [agent rooms](../../../../../../../../_context/agent-rooms.md).
Verified: 2026-12-23

## Files
### [AgentLinks.kt](./AgentLinks.kt)
- Does: `AgentLinks.parse` → `AgentLink(hub, secret)` from `https://<hub>/agent-connect/phone#lwl_…`, `…/watch#lww_…&p=lwl_…`, `linkwell://agent-connect?hub=&link=`. `isAgentSeatLink` spots `/agent-connect/c/lwl_…` (for AI agents, never claimed by a phone).
- Careful: the secret is a one-time credential; never log it.
### [AgentDtos.kt](./AgentDtos.kt)
- Does: hub shapes (room, slots, messages, claim, preview, create, invite, extend, close). Mirrors hub `packages/contracts` "Agent connect".
### [AgentApi.kt](./AgentApi.kt)
- Does: `AgentApi` + `OkHttpAgentApi` (any hub per call; bearer `lwa_` token): createRoom (seats a=agent, b=phone), preview (`GET /agent-connect/c/{secret}` as JSON), claim, messages (long-poll `wait` ≤ 25), send (Idempotency-Key), watch/invite, watch/extend, watch/close.
- Careful: error mapping copies OkHttpHub's (same `HubException` types).
### [AgentRooms.kt](./AgentRooms.kt)
- Does: models `AgentRoom` (local `key`, hub, you/peer slots, status incl. `ENDED`), `AgentMessage`; interfaces `AgentStore`, `AgentTokens`; engine `AgentRooms`: `join`, `start` (create + claim phone seat + fresh agent invite with a ready message), `sync` (pages, dedupe by id), `send`/`retry`, `newAgentLink(replace)`, `extend`, `close`, `forget`, `markRead`.
- How: send holds the room lock through the POST; sync fetches without the lock and applies under it, so our own message is never stored twice. Local id doubles as Idempotency-Key, so a retry after a lost answer is stored once.
- How: when an answer got lost, `sync` gives the hub's copy to the oldest unsent message with the same words instead of storing a second one; if that was the wrong one of two equal messages, `retry` sorts it out (`freeServerId`), which also heals second copies stored by 1.1.0-1.3.0. `recover`: SENDING rows left by a kill become FAILED.
- Careful: any 401 = room ended or our seat replaced elsewhere → status `ENDED`, token removed. The hub gives no room id to seat holders, hence the local key.
- Used by: app [AppContainer](../../../../../../../../app/src/main/kotlin/com/linkwell/app/AppContainer.kt), [ui/agent](../../../../../../../../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md). Tests: [AgentRoomsTest](../../../../../../test/kotlin/com/linkwell/core/AgentRoomsTest.kt).
- 2026-12-23: the HTTP client is made on first use; `sync` writes the room only when it changed.

## Lessons
- 2026-12-23 The store refuses two rows with one hub id (unique index); the test fake did not, and hid that a retry after a lost answer failed for ever. A fake must enforce the constraints of the real table.
