# tools/
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Dev-only helpers for testing the app without a second phone. Not part of the app build.
Connects to: [root note](../_CONTEXT.md), [dev and testing](../_context/dev-and-testing.md), [message protocol](../_context/message-protocol.md).
Verified: 2026-12-20

## Files
### [peer.py](./peer.py)
- `send` and `sendfile` ask for a notification (`notify`) like the app, when the hub has `push-notify`.
- Does: a second chat participant from the laptop: join from QR text, send/edit/delete/react/rename (group `name` op), `sendfile`/`getfiles` (file relay, same crypto as the app), `avatar` (profile photo; re-issues its token with device:write if needed), read (decrypts), list chats. Speaks protocol v1 with enc1.
- Needs: Python `cryptography`; `.local/test-accounts.env` (HUB_URL, TEST_PASSWORD). Keeps its device token and chat keys in `.local/peer-<user>.json`.
- Careful: keep it in step with [PayloadCodec](../core/src/main/kotlin/com/linkwell/core/protocol/PayloadCodec.kt) when the protocol changes; it doubles as an independent check of the wire format.
### [QrDecode.java](./QrDecode.java)
- Does: prints the text of a QR code in a PNG (for example an emulator screenshot of the invite screen).
- How: `java -cp <zxing core jar from ~/.gradle/caches> tools/QrDecode.java shot.png`.
### [fetch_voice_engine.sh](./fetch_voice_engine.sh)
- Does: downloads sherpa-onnx (Apache-2.0) into `app/libs/`, checks SHA-256. Needed once before building the app, also in CI. See [voice mode](../_context/voice-mode.md).
### [build_tinyasr.sh](./build_tinyasr.sh)
- Does: builds TinyASR at a fixed commit and its bridge into `app/libs/jni`, with a small fix for lost first words (the script stops if the place changed). Needs cargo and `NDK`. Optional: without it the app has no own listening. See [TinyASR](../_context/tinyasr.md).
### [terminal_proof.sh](./terminal_proof.sh)
- Does: `start` and `stop`: the terminal screen of LinkWell Dev against this laptop over USB, with `devrelay` from `~/linkwell-terminal/bin` instead of a hub. Stop it when done: it gives the phone a shell.
### [fetch_icons.py](./fetch_icons.py)
- Does: downloads Material Symbols Rounded SVGs and writes `app/src/main/res/drawable/ic_<name>.xml` (`name:fill` for filled). Then add a line to `LwIcons`.
- Careful: most SVGs use viewBox `0 -960 960 960`, but some (push_pin) have no viewBox and a 24-unit grid; the script reads it. A wrong grid renders an empty icon, not an error.
### [QrEncode.java](./QrEncode.java)
- Does: writes text as a QR PNG to show on the laptop screen for a real phone to scan (`java -cp <zxing jar> tools/QrEncode.java "<text>" out.png`). `peer.py create direct` prints a join QR text for it.
### [computer_call.py](./computer_call.py)
- Does: a computer in a real call (aiortc: sound, screen or test picture, `ctl` channel). `answer` waits for calls, `ring <chatId> [--video]` calls the phone. Also the example for the owner's PC agent, see [calls for agents](../_context/calls-for-agents.md).
- Careful: `answer` long-polls in a loop, which keeps the hub's database awake: short tests only, a lasting program uses the WebSocket ([connection for agents](../_context/connection-for-agents.md)).
- Careful: the token comes from `LINKWELL_TOKEN` or `--token-file`, never the command line. Needs `pip install aiortc mss` (in no project environment).
### [call_peer.py](./call_peer.py)
- Does: stand-in for the other phone in a voice call, signalling only (no audio): `ring <chatId> [--video]` calls the phone, `answer [s]` waits for the phone's call, accepts and prints its offer/ICE. Uses a `peer.py` user's device token. See [calls](../_context/calls.md), [dev and testing](../_context/dev-and-testing.md).
### [control_peer.py](./control_peer.py)
- Does: a stand-in for a laptop script, only to test the app's device-control UI (not the owner's real script, which they edit freely). Pairs with the code from the app's "My computer or script" setup screen, speaks control protocol v1 over the encrypted json channel: `hello` with caps and menu, replies, `form` when a required arg is missing, `confirm` with `cmdHash` and single-use `tap`, long output, a 5-step `job` with progress, `sh` (needsAuth) and `wipe` (danger).
- How: `tools/control_peer.py --code ABCD-EFGH --key <key> --phone <phone device id>`; prints every message it gets and sends. Writes `.local/control-peer.json` (git-ignored token). Needs `cryptography`.
- Also answers `stop` and `log` (parts of 20 lines), and keeps polling when the hub fails.
- Careful: the hub lists messages newest first, so it sorts them; without that it ran a command twice. The pairing code lasts 10 minutes. Only the allow-listed phone device's messages are handled.
### [adb_ui.py](./adb_ui.py)
- `tap` takes the first node that contains the text, `exact` the last one with exactly this text (buttons).
- Does: reads the phone screen with uiautomator and taps by text (`dump`, `tap`, `xy`; importable). Used to drive the app on the owner's phone.
- Careful: `tap("Delete")` hits the first node containing the text (dialog titles too): pick the exact node. Composer Send has a content-desc, not text.
