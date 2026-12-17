# core/.../hub
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Talk to the Linkwell hub REST API (/api/v1).
Connects to: [core note](../../../../../../../_CONTEXT.md), [accounts topic](../../../../../../../../_context/accounts-and-devices.md). Hub contract source: `/home/neel/commut/packages/contracts/src/index.ts`, `https://<hub>/llms.txt`.
Verified: 2026-12-17

## Files
### [HubApi.kt](./HubApi.kt)
- Does: interfaces split by credential: `PublicApi` (no auth), `AccountApi` (cookie session + CSRF), `DeviceApi` (bearer token).
- Used by: [ChatEngine](../chat/ChatEngine.kt) (DeviceApi), [AccountFlows](../account/AccountFlows.kt).
### [OkHttpHub.kt](./OkHttpHub.kt)
- Does: implements all three for one server. In-memory cookie jar; CSRF from login/signup; `hasAccountSession`. Maps HTTP errors to `HubException`.
- Careful: assignDevice PUT is sent with no body (hub 400s on empty JSON). Read timeout 70 s because the hosted hub can take about a minute to wake. A 401 on a CSRF call clears the session so `AccountFlows` logs in again.
### [HubDtos.kt](./HubDtos.kt)
- Does: wire types. `HubJson` ignores unknown keys, so new hub fields never break the app.
### [HubException.kt](./HubException.kt)
- Does: typed failures (Unauthorized, Forbidden, NotFound, BadRequest, RateLimited, Server, Network). UI maps them in `ui/common/Ui.kt friendlyError`.
### [HubCapabilities.kt](./HubCapabilities.kt)
- Does: every hub limit and poll interval in one place (retention 1000, payload 64 KB, page 100, poll 5 s / 20 s, token 365 d, invite 7 d, liveUpdates=false).
- Careful: change here when the hub grows; see [sync topic](../../../../../../../../_context/sync.md#future-switches-where-to-change).
