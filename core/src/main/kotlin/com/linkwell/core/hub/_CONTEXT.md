# core/.../hub
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Talk to the Linkwell hub REST API (/api/v1).
Connects to: [core note](../../../../../../../_CONTEXT.md), [accounts topic](../../../../../../../../_context/accounts-and-devices.md). Hub contract source: `/home/neel/commut/packages/contracts/src/index.ts`, `https://<hub>/llms.txt`, hub changes in `/home/neel/commut/mobile-bridge/HUB-UPDATES.md`.
Verified: 2026-12-24

## Files
### [HubApi.kt](./HubApi.kt)
- Does: interfaces split by credential: `PublicApi` (no auth; `capabilities`), `AccountApi` (app token bearer or cookie + CSRF; `appLogin`, `appSessions`, `revokeAppSession`, `linkSessionDevice`, `signUpInvites`/`createSignUpInvite`/`revokeSignUpInvite`, `leaveChannel`, owner-only `removeMember`, `setMemberRole`, `disableChannel`: all need the account session, or the same routes with the device token when the hub has `channel-manage` and the token has the `channel:manage` scope: `deviceLeave`, `deviceRemoveMember`, `deviceSetRole`, `deviceDisable`, `deviceSetKeyId`; `setChannelKeyId`, `pairingCode(scopes)`; `ChannelDto.keyId`; capabilities `channelManage`, `keyId`, `tokenRefresh`), `DeviceApi` (device token; `changes` with `readsAfter`/`peersVersion`, `peers`, avatars, blobs create/complete/download/ack, `signOutDevice`), `PushApi` (push token, status, test, mute; feature `push`; `mute` without an end is a PUT without a body), `FileTransfer` (signed-link PUT/GET), `CallApi` (voice-call set-up: start, accept, end, connected, signals long-poll; see [calls](../../../../../../../../_context/calls.md)). `changes(..., calls = true)` adds `calls=1` and reads `incomingCall`.
- Used by: [ChatEngine](../chat/ChatEngine.kt) (DeviceApi), [AccountFlows](../account/AccountFlows.kt).
### [OkHttpHub.kt](./OkHttpHub.kt)
- Does: implements all three for one server. Account auth (`account()`): app token as `Authorization: Bearer hubs_` (from the `appToken` lambda or the last `appLogin`), else cookie + CSRF from login/signup. `hasAccountSession`. Maps HTTP errors to `HubException`.
- How: calls use `enqueue` inside `suspendCancellableCoroutine`, so cancelling a coroutine aborts the HTTP call (needed for the 25 s changes long-poll).
- Careful: file bytes use a separate client (`transferHttp`, 10 min call timeout, no cookies) and send the signed headers except Content-Length/Host. assignDevice PUT is sent with no body (hub 400s on empty JSON). Read timeout 70 s because the hosted hub can take about a minute to wake. A 401 on a CSRF call clears the cookie session so `AccountFlows` logs in again (old hubs only). `appLogin` clears cookies. `logout` throws on failure (callers wrap it).
- `live()` gives the WebSocket client of [core/live](../live/_CONTEXT.md) with the same token.
- `postOnce` marks bodies one-shot for requests that must not happen twice (publish, create device/chat/invite/token, start call, call signal): OkHttp otherwise repeats them by itself on a dead kept connection.
- `upload(..., onProgress)` writes 32 KB pieces and flushes each, so the count follows the network. `credentials(deviceId)`, `assignments(channelId)`: existing hub routes, account session.
- One base client is shared (lazy, TLS set up once), with a dispatcher per hub object; JSON is decoded on Dispatchers.Default. `networkChanged()` drops old connections. `AccountApi.devices/enableDevice/disableDevice`.
- Careful: `Network.requestSent` decides whether a message may be sent again by itself. It is false only when no request byte was written; when unsure it must stay true.
### [HubDtos.kt](./HubDtos.kt)
- Does: wire types (incl. `AppLoginResponse`, `AppSessionDto`, `ChangesResponse`, `CapabilitiesResponse` with every limit optional). `HubJson` ignores unknown keys, so new hub fields never break the app.
### [HubException.kt](./HubException.kt)
- Does: typed failures (Unauthorized, Forbidden, NotFound, Conflict 409, Gone 410, BadRequest, RateLimited, Server, Network). UI maps them in `ui/common/Ui.kt friendlyError`.
### [HubCapabilities.kt](./HubCapabilities.kt)
- Does: every hub limit, poll interval and feature in one place. Defaults = oldest supported hub; `from(CapabilitiesResponse)` overlays the hub's limits and `features`. Flags: `appSessions`, `changesFeed` (changes + changes-wait + wait > 0), `deviceSignOut`, `sessionDevice`, `userInvites` (comes and goes with the admin's setting), `readEvents`, `presence`, `avatars`, `blobs`, `calls` (+ `stunServers`, `callRingSeconds`, `callSetupSeconds`, `callSignalMaxBytes`), `videoCalls` (`video-calls` and `calls`); limits incl. `avatarMaxBytes`, `blobMaxBytes`, `blobTtlDays`; `fromHub`.
- Terminal relay: `terminal`.
- Push: `push`, `pushCalls`, `pushNotify` (publish takes `notify`), `callPushedRingSeconds`; `callSetupMs` never cuts the ringing short.
- Careful: new hub features must be gated on a flag here; production gets them only after the owner releases. See [sync topic](../../../../../../../../_context/sync.md#future-switches-where-to-change).

## Lessons
- 2026-12-23 A 4xx without the hub's `{"error":{"code"}}` body comes from the hosting (hub down, deploying) and is `Server(fromHub = false)`, never "signed out", "no access" or "old hub". Shared by both clients: `hubError` in [HubException](./HubException.kt).
