# core/
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Pure Kotlin (JVM) module with everything that is not Android: hub API client, message protocol, enc1 crypto, QR links, sync and account flows.
Connects to: [root note](../_CONTEXT.md), used by [app](../app/_CONTEXT.md). Topics: [agent rooms](../_context/agent-rooms.md), [protocol](../_context/message-protocol.md), [sync](../_context/sync.md), [accounts](../_context/accounts-and-devices.md), [QR](../_context/qr-links.md).
Verified: 2026-12-19

## Files
### [build.gradle.kts](./build.gradle.kts)
- Does: kotlin-jvm + serialization; deps coroutines, kotlinx-serialization-json, OkHttp (exposed as `api`).
- Careful: no Android imports anywhere in this module, so `./gradlew :core:test` runs in seconds without a device.

### Packages
- [hub/](./src/main/kotlin/com/linkwell/core/hub/_CONTEXT.md): hub REST client, DTOs, errors, capabilities.
- [protocol/](./src/main/kotlin/com/linkwell/core/protocol/_CONTEXT.md): envelope and payload codec.
- [crypto/](./src/main/kotlin/com/linkwell/core/crypto/_CONTEXT.md): enc1 (AES-256-GCM).
- [links/](./src/main/kotlin/com/linkwell/core/links/_CONTEXT.md): QR link formats.
- [chat/](./src/main/kotlin/com/linkwell/core/chat/_CONTEXT.md): models, store interface, sync and send engine.
- [account/](./src/main/kotlin/com/linkwell/core/account/_CONTEXT.md): identity, sign-in, pairing, chat management.
- [agent/](./src/main/kotlin/com/linkwell/core/agent/_CONTEXT.md): agent rooms (phone seat): links, client, room engine.
- [live/](./src/main/kotlin/com/linkwell/core/live/_CONTEXT.md): the WebSocket while the app is open.
- [calls/](./src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md): voice-call state machine (see [calls](../_context/calls.md)).
- [voice/](./src/main/kotlin/com/linkwell/core/voice/_CONTEXT.md): what of a message is read aloud (see [voice mode](../_context/voice-mode.md)).
- [terminal/](./src/main/kotlin/com/linkwell/core/terminal/_CONTEXT.md): terminals on the user's own computer (pairing, wake, SSH).
- [update/](./src/main/kotlin/com/linkwell/core/update/_CONTEXT.md): app release feed and version compare.
- [tests](./src/test/kotlin/com/linkwell/core/_CONTEXT.md)

## Decisions
- 2026-12-17 Split core (JVM) from app (Android), because protocol and sync logic must be testable fast and must not depend on UI or Room.
- 2026-12-17 Hand-written OkHttp client instead of Retrofit: few endpoints, explicit control of CSRF, cookies and the body-less PUT.
