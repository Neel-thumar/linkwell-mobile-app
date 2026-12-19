# app/
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The Android app (Jetpack Compose UI, Room storage, Keystore secrets, foreground polling). Logic lives in [core](../core/_CONTEXT.md); this module wires it to Android.
Connects to: [root note](../_CONTEXT.md), [core](../core/_CONTEXT.md), topics: [sync](../_context/sync.md), [QR links](../_context/qr-links.md), [dev and testing](../_context/dev-and-testing.md).
Verified: 2026-12-19

## Files
### [build.gradle.kts](./build.gradle.kts)
- Does: compileSdk/targetSdk 37, minSdk 26. Compose, Navigation 3, Room (KSP), ZXing (draw QR), Play services code scanner (scan QR).
- Careful: `DEFAULT_HUB_URL` is the production hub in release and `http://127.0.0.1:3000` in debug. Debug app id `com.linkwell.app.debug`, label "LinkWell Dev". Room schemas export to `schemas/` (commit them; needed for migrations).
### [src/main/AndroidManifest.xml](./src/main/AndroidManifest.xml)
- Does: INTERNET only; `allowBackup=false` (Keystore-encrypted secrets cannot be restored elsewhere); network security config. MainActivity is `singleTask`, receives `ACTION_SEND text/plain`, and declares `res/xml/shortcuts.xml` (direct-share target), see [local chat features](../_context/local-chat-features.md); VIEW filters for agent-room links (auto-verified https on the production host, and `linkwell://agent-connect`), see [agent rooms](../_context/agent-rooms.md).
### [src/main/res/xml/network_security_config.xml](./src/main/res/xml/network_security_config.xml), [src/debug/res/xml/network_security_config.xml](./src/debug/res/xml/network_security_config.xml)
- Does: release HTTPS only; debug also allows plain HTTP to 127.0.0.1, localhost, 10.0.2.2.

### Source folders
- [com.linkwell.app](./src/main/kotlin/com/linkwell/app/_CONTEXT.md): Application, wiring, navigation.
- [data](./src/main/kotlin/com/linkwell/app/data/_CONTEXT.md) and [data/db](./src/main/kotlin/com/linkwell/app/data/db/_CONTEXT.md): secrets and Room.
- [sync](./src/main/kotlin/com/linkwell/app/sync/_CONTEXT.md): foreground polling.
- [ui](./src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md): all screens and the design system.
- [src/test](./src/test/kotlin/com/linkwell/app/ui/chat/ChatItemsTest.kt): JVM unit tests (`./gradlew :app:testDebugUnitTest`).

## Decisions
- 2026-12-17 Manual DI (`AppContainer`) instead of Hilt: less build time and memory, easy for agents to follow.
- 2026-12-17 Google code scanner instead of CameraX + ML Kit: no camera permission and no camera code; needs Play services.

## Open items
- Test on a real phone: QR scanning with the camera, pairing a second phone, sign-up with invite link, production hub (HTTPS, cold start).
- Every sign-in creates a new hub device; old ones pile up in the account (limit 50). Reuse or clean up later.
- Compiler deprecation warnings: `ListItem` overload and `PasswordVisualTransformation` (Compose 1.13). Harmless; migrate when convenient.
- No notifications (by design, app-open polling only). Add when the hub has push or WebSocket.
- Text-only messages. Photos, voice notes and files wait for the hub's temporary file relay (bridge request R-2, the owner builds it in the hub). Then add a protocol kind with blobId + per-file key; see [message protocol](../_context/message-protocol.md).
- Not built yet (ideas from the 2026-12-19 plan): home-screen widget, list+chat side by side on tablets/foldables, profile name/avatar, multi-select, mute (needs notifications).
- App lock not yet tried on a phone with a fingerprint (needs the owner).
