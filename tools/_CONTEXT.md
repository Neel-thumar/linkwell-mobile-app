# tools/
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Dev-only helpers for testing the app without a second phone. Not part of the app build.
Connects to: [root note](../_CONTEXT.md), [dev and testing](../_context/dev-and-testing.md), [message protocol](../_context/message-protocol.md).
Verified: 2026-12-20

## Files
### [peer.py](./peer.py)
- Does: a second chat participant from the laptop: join from QR text, send/edit/delete/react/rename (group `name` op), `sendfile`/`getfiles` (file relay, same crypto as the app), `avatar` (profile photo; re-issues its token with device:write if needed), read (decrypts), list chats. Speaks protocol v1 with enc1.
- Needs: Python `cryptography`; `.local/test-accounts.env` (HUB_URL, TEST_PASSWORD). Keeps its device token and chat keys in `.local/peer-<user>.json`.
- Careful: keep it in step with [PayloadCodec](../core/src/main/kotlin/com/linkwell/core/protocol/PayloadCodec.kt) when the protocol changes; it doubles as an independent check of the wire format.
### [QrDecode.java](./QrDecode.java)
- Does: prints the text of a QR code in a PNG (for example an emulator screenshot of the invite screen).
- How: `java -cp <zxing core jar from ~/.gradle/caches> tools/QrDecode.java shot.png`.
### [fetch_icons.py](./fetch_icons.py)
- Does: downloads Material Symbols Rounded SVGs and writes `app/src/main/res/drawable/ic_<name>.xml` (`name:fill` for filled). Then add a line to `LwIcons`.
- Careful: most SVGs use viewBox `0 -960 960 960`, but some (push_pin) have no viewBox and a 24-unit grid; the script reads it. A wrong grid renders an empty icon, not an error.
### [QrEncode.java](./QrEncode.java)
- Does: writes text as a QR PNG to show on the laptop screen for a real phone to scan (`java -cp <zxing jar> tools/QrEncode.java "<text>" out.png`). `peer.py create direct` prints a join QR text for it.
