# Calls: what the computer's agent has to do
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Instructions for the program on the PC that takes part in LinkWell voice and video calls. Give it this file and [computer_call.py](../tools/computer_call.py), a working example (Python, aiortc). Sound and picture go directly between phone and PC (WebRTC); the hub only passes the set-up. How the app does it: [calls](./calls.md). Messages: [voice for agents](./voice-for-agents.md).
Verified: 2026-12-31 (sections 1 to 6 by real calls with the example on Linux; what is not tried stands in [calls](./calls.md#careful))

| Call | Phone sends | PC sends |
|---|---|---|
| Voice (`audio`) | the person's voice | your voice |
| Video (`video`) | the person's voice only, **never a camera picture** | your voice and your screen |

## 0. What must be true first
- **The hub must allow the call.** Since 2027-01-01 production does, also when the PC belongs to the phone's own account (`own-device-calls` in `features`; tested by the hub's automated tests only, not yet with a real phone and PC). When you call the phone you may add `"deviceId":"<the phone's device id>"` to ring exactly that one.
- The phone counts a device as a computer when its name ends in " script" (the app names it so) or it sent a `hello` control message in that chat. Otherwise the phone treats you as a person and sends its camera. So send `hello`.
- All requests: `https://<hub>/api/v1`, header `Authorization: Bearer <the PC's device token>`, JSON. Scopes `channel:read` and `channel:publish` (the PC has them). `GET /capabilities`: `features` must hold `calls` (and `video-calls`); `calls.stunServers` is for your WebRTC library.

## 1. Be ready, and learn of a call
Without one of these the phone shows "isn't ready for calls". **Use the WebSocket**; a long poll in a loop uses up the hub's monthly database hours ([why and how](./connection-for-agents.md)).
- Only for a short test (the example does this; replace it in your program), long poll: `GET /devices/me/changes?wait=20&calls=1`. Ready for 60 s after each request. The answer may hold
  `"incomingCall":{"id":"…","channelId":"…","from":{"deviceId":"…","name":"…"},"media":"audio"|"video","expiresInSeconds":28}`.
- The WebSocket `/live` (the one you already have for messages): include `"calls"` in `watch`. Frames: `{"type":"call","event":"ringing"|"accepted"|"ended","call":{…}}`.
- Take calls only from the `channelId` and `from.deviceId` of your own phone. End all others.

## 2. Endpoints
| Request | Meaning |
|---|---|
| `POST /channels/{channelId}/calls` `{"media":"video","deviceId":"…"}` (`deviceId` optional) | Call the phone. 201 `{id, channelId, status, role, media, peer}` |
| `GET /calls/{id}` | The call now. `status`: `ringing`, `accepted`, `ended`; `reason`: `declined`, `missed`, `ended`, `timeout`, `connected` |
| `POST /calls/{id}/accept` | Answer (only the called side) |
| `POST /calls/{id}/signals` `{"type":"offer"\|"answer"\|"ice","data":"<text>"}` | Pass set-up data on. 204 |
| `GET /calls/{id}/signals?after=<cursor>&wait=20` | The other side's set-up data: `{call, signals:[{seq,type,data}], cursor}`. Waits up to 25 s |
| `POST /calls/{id}/connected` | "Sound flows here." When both said so, the hub forgets the call |
| `POST /calls/{id}/end` | Decline, cancel, or give up during set-up |

Errors: 409 `offline` (phone not reachable), 409 busy, 409 not two people, 403 calls off or chat read-only, 404 call unknown or over, 429 slow down.
Limits: rings 30 s (45 s when a push had to wake the phone), 90 s from start to connected, 32 KiB per signal, 200 signals per call. A hub restart ends calls that are being set up, not running ones.

## 3. The phone calls you
1. `incomingCall` arrives. Prepare the voice (and the screen for `video`), then `POST …/accept`.
2. Poll `signals` from `after=0`. First comes `offer`, whose `data` is the plain SDP text. `ice` can come before or after it: keep early ones until the offer is set.
3. Add your sound track, for `video` also your screen track, **before you make the answer**. Set the offer, create the answer, send it as `answer` (plain SDP text).
4. Go on polling and add `ice` until connected. An `ice` signal is a JSON text: `{"m":"<sdpMid>","i":<sdpMLineIndex>,"c":"candidate:…"}`. Send yours the same way, or wait until all are found and put them into the answer (aiortc does this).
5. Connected: `POST …/connected`, stop polling. From here on the hub is not used.

## 4. You call the phone
`POST …/calls`, then create the offer, send it, poll for `answer` and `ice`. Before the offer:
- Create a data channel named exactly `ctl` (ordered, reliable). The caller always creates it; when the phone calls, you receive it.
- Add the sound track, and for `video` the screen track, direction `sendonly`. The video line must be in the first offer: there is no second one.
Status `ended` with `declined` or `missed`: nobody answered. Do not ring again by yourself; send a message.

## 5. During the call: the `ctl` channel
Plain text messages, both ways:
- `bye`: hang up. Send it, wait about 0.4 s, close. When you receive it, close.
- `cam:1` / `cam:0`: "my picture is on / off". Send `cam:1` when the channel opens; `cam:0` when you stop sharing (the phone shows your name instead of a frozen screen), `cam:1` to go on. The phone sends `cam:0`; ignore it.
- A connection lost for 8 s ends the call on the phone. Do the same.

## 6. Sound: speech to text, text to speech
- WebRTC gives you Opus decoded to 48 kHz. Make it 16 kHz mono 16-bit for speech recognition. The phone already removes echo and noise.
- Use voice detection (for example Silero VAD) and treat about 0.6 s of silence as the end of a sentence.
- Your voice: 48 kHz mono, in 20 ms pieces, in real time; send silence when you say nothing. Start speaking after the first sentence is made, not after the whole answer.
- When the person starts speaking, stop at once and drop what is left (`Mouth.hush()` in the example).
- Greet within a second. For slow work say "On it", then the result. One or two sentences at a time, no code, paths or links: put those into the chat as a message.

## 7. Screen
- H.264 or VP8, about 10 pictures a second, at most 1600 px wide, about 1.5 Mbit/s. Sharp text matters more than smooth motion: set the content hint to `detail` where the library has one.
- The phone shows the whole screen without cutting; the person zooms with two fingers, a tap hides the buttons, turning the phone makes it larger. Nothing the person does there reaches the PC.
- Everything on the screen is visible to whoever holds the phone. Share one screen or window, hide passwords, and show on the PC that it is shared.

## 8. Safety
- Never do something that cannot be undone because of a spoken sentence, not even after a spoken "yes". Send a card with a `style:"danger"` button into the chat; the phone asks for its lock.
- Sound and picture are encrypted between the two devices, but the set-up passes the hub in readable form, so you trust the hub that it connects you to the right phone. Do not speak passwords or keys.
- Do not record unless the person asked for it.

## 9. Libraries
- Python: `aiortc` (the example; `pip install aiortc mss`, works on Windows). C#: SIPSorcery. Go: pion. Node: `@roamhq/wrtc`. Or a hidden browser page with `getDisplayMedia` (unverified here, except aiortc).
- There is no TURN server: some company or mobile networks cannot connect directly, and the phone then says "Couldn't connect". Same Wi-Fi always should. Let Windows Firewall allow UDP for your program.

## 10. Check
1. `computer_call.py … answer --play hello.wav --record heard.wav --test-picture`: call from the phone, by voice and by video. The four coloured edges of the picture must be visible. `heard.wav` must hold your voice.
2. `computer_call.py … ring <channelId> --video`: phone on screen, phone locked, phone declines.
3. Hang up from each side; talk over the voice; stop and restart sharing; Wi-Fi to mobile data.

## Related
- [connection for agents](./connection-for-agents.md), [calls](./calls.md), [voice for agents](./voice-for-agents.md), [voice mode](./voice-mode.md), [device control](./device-control-protocol.md), [tools](../tools/_CONTEXT.md)
