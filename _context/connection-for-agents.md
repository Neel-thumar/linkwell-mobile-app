# Connection: how the computer's agent must wait for messages
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Instructions for any program that stays connected to LinkWell (the owner's Windows PC). Give it this file. Wait on ONE quiet WebSocket; never poll. Polling keeps the hub's database (Neon) awake all day and uses up its free monthly hours.
Verified: 2027-01-01 (against the hub's code and production `/capabilities`; the Windows program as described by its agent)

## 1. Why
- Neon Free: 100 CU-hours a month; the database sleeps after 5 minutes without a query. Awake all day at the smallest size (0.25) is 6 CU-hours a day: used up in about 17 days, then the hub's database stops until the next month.
- Every `GET /devices/me/changes` asks the database at its start and its end, also when nothing is new. With `wait=25` in a loop it never sleeps. A timer of 5 minutes or less does the same.
- An open WebSocket with nothing to say makes no query. The hub's pings (every 30 s) are answered in memory. So **staying connected is fine; asking again and again is not**.
- A phone closes its connection and is woken by Google push. A PC program has no such push here, so the quiet socket takes its place. The PC still shows as online: that is correct.

## 2. Stop
- Any loop over `/devices/me/changes`, `/channels/{id}/messages`, `/calls`, `/capabilities` or `/devices/me`, with or without `wait`.
- Heartbeat or "I am online" messages, and status cards sent on a timer. Connected = online. Send only when something changed.
- A second copy of the program, an old version or a scheduled task that still polls. One is enough to keep the database awake.

## 3. Do
1. Start: `GET /capabilities` once; `liveWebSocket` must be `true` (it is in production).
2. Open `wss://<hub>/api/v1/live` with header `Authorization: Bearer <device token>` and no `Origin` header. Wait for `hello`. One connection for the whole program.
3. Send (every frame needs `version` and a `requestId`; unknown fields are refused):
   - `{"version":1,"type":"subscribe","requestId":"s1","channelId":"<chat>","after":"<last handled cursor>"}` brings missed messages (up to 100), then `subscribed`. If that has `truncated:true`, read the rest once with `GET /channels/{id}/messages?after=<cursor>` until nothing is left. On the very first run leave `after` out.
   - `{"version":1,"type":"watch","requestId":"w1","events":["calls","channels"]}`. `calls` makes the PC ready for calls (instead of `calls=1`); `channels` tells of added or removed chats.
4. Then only wait. `{"type":"message","channelId":…,"message":{id, senderDeviceId, payload, cursor, …}}` arrives by itself. Skip your own `senderDeviceId` and ids already handled; save `cursor` after handling.
5. Every 10 min send `{"version":1,"type":"ping","requestId":"p1"}`; the hub answers `pong` without any database query. Render Free stops the server after 15 min without *inbound* traffic (HTTP or WebSocket messages); answering the hub's pings does not seem to count (seen on the owner's PC 2027-01-01: a drop every 15.5 min; that this frame cures it is unverified). Every restart plus reconnect wakes the database for 5 min or more.
   Let the library answer the hub's own pings. If nothing at all, pings included, came for 90 s, close and connect again.
6. Sending stays as it is: `POST /channels/{id}/messages`, only when there is something to send.
7. During the set-up of a call, `GET /calls/{id}/signals?wait=20` is allowed: it is short. Stop when connected.

## 4. When the connection ends
| What | Do |
|---|---|
| Network lost, 1001, 1006, 5xx | Connect again after 2, 4, 8 … up to 60 s, plus a random part. Step 3 brings what was missed. No polling in between |
| 4401, or 401 on connect | Token no longer valid: stop, tell the person on the PC |
| 1008 | Too many or wrong frames: fix the program; wait 60 s |
| 403, 404 on connect | WebSocket refused: log it and try again every 15 min. At each try you may ask `changes?after=<cursor>` once, without `wait` |
| 429 | Wait `Retry-After` |

## 5. Check
1. Log every HTTP request and every connect. Leave the program idle for 30 minutes: **0 HTTP requests**, one connection.
2. Send a message from the phone: it arrives within about a second.
3. Pull the network for two minutes, send a message, plug in: it arrives once.
4. Report to the owner: which loop was there before, how often it asked, and the log of the idle 30 minutes.
5. Owner: with the app and the console closed too, Neon's Monitoring page shows the compute going idle after about 5 minutes. Short wake-ups about once an hour are the hub's own clean-up.

## Careful
- The open console in a browser, the app on a hub without WebSocket, and `tools/computer_call.py answer` also poll.
- The ping frame keeps the free Render server awake all month; the owner decides. A program that reconnects after every drop does nearly the same already. Render Free gives 750 hours a month per workspace; one server all month needs at most 744, a second free one would not fit.

## Related
- [live and push](./live-and-push.md) (the app's side), [calls for agents](./calls-for-agents.md), [voice for agents](./voice-for-agents.md), [device control](./device-control-protocol.md)
