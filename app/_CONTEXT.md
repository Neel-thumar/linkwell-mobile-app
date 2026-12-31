# app/
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The Android app (Jetpack Compose UI, Room storage, Keystore secrets, foreground polling). Logic lives in [core](../core/_CONTEXT.md); this module wires it to Android.
Connects to: [root note](../_CONTEXT.md), [core](../core/_CONTEXT.md), topics: [sync](../_context/sync.md), [QR links](../_context/qr-links.md), [dev and testing](../_context/dev-and-testing.md).
Verified: 2026-12-20

## Files
### [build.gradle.kts](./build.gradle.kts)
- Does: compileSdk/targetSdk 37, minSdk 26. Compose, Navigation 3, Room (KSP), ZXing (draw QR), Play services code scanner (scan QR), `stream-webrtc-android` (voice calls; adds about 10 MB per CPU type).
- Careful: `DEFAULT_HUB_URL` is the production hub in release and `http://127.0.0.1:3000` in debug. Debug app id `com.linkwell.app.debug`, label "LinkWell Dev". Firebase values come from the git-ignored `.local/google-services.json` as BuildConfig fields; without the file the app builds without push. Room schemas export to `schemas/` (commit them; needed for migrations).
### [src/main/AndroidManifest.xml](./src/main/AndroidManifest.xml)
- Does: INTERNET, RECORD_AUDIO (voice messages and calls, asked on first use), CAMERA (video calls, asked on first use; camera feature not required), MODIFY_AUDIO_SETTINGS, VIBRATE, FOREGROUND_SERVICE(+_MICROPHONE) for `calls.CallService`, USE_BIOMETRIC (app lock), REQUEST_INSTALL_PACKAGES (in-app updates); FileProvider `${applicationId}.files` (`res/xml/file_paths.xml`: `media/`, `cache/camera/`, `cache/updates/`); `allowBackup=false` (Keystore-encrypted secrets cannot be restored elsewhere); network security config. MainActivity is `singleTask`, receives `ACTION_SEND text/plain`, and declares `res/xml/shortcuts.xml` (direct-share target), see [local chat features](../_context/local-chat-features.md); VIEW filters for agent-room links (auto-verified https on the production host, and `linkwell://agent-connect`), see [agent rooms](../_context/agent-rooms.md).
### [src/main/res/xml/network_security_config.xml](./src/main/res/xml/network_security_config.xml), [src/debug/res/xml/network_security_config.xml](./src/debug/res/xml/network_security_config.xml)
- Does: release HTTPS only; debug also allows plain HTTP to 127.0.0.1, localhost, 10.0.2.2.

### Source folders
- [com.linkwell.app](./src/main/kotlin/com/linkwell/app/_CONTEXT.md): Application, wiring, navigation.
- [data](./src/main/kotlin/com/linkwell/app/data/_CONTEXT.md) and [data/db](./src/main/kotlin/com/linkwell/app/data/db/_CONTEXT.md): secrets and Room.
- [sync](./src/main/kotlin/com/linkwell/app/sync/_CONTEXT.md): foreground polling.
- [calls](./src/main/kotlin/com/linkwell/app/calls/_CONTEXT.md): WebRTC audio, ringing, call service (UI: `ui/calls/CallOverlay.kt`).
- [voice](./src/main/kotlin/com/linkwell/app/voice/_CONTEXT.md): speech recognition and offline voices for voice mode.
- [push](./src/main/kotlin/com/linkwell/app/push/_CONTEXT.md): Firebase push, notifications, mutes.
- [ui](./src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md): all screens and the design system.
- [update](./src/main/kotlin/com/linkwell/app/update/_CONTEXT.md): in-app updates.
- [src/test](./src/test/kotlin/com/linkwell/app/ui/chat/ChatItemsTest.kt): JVM unit tests (`./gradlew :app:testDebugUnitTest`).

- Own listening: `src/main/cpp/tinyasr_jni.c` and `libs/jni/<abi>/libtinyasr_jni.so` (git-ignored), from [build_tinyasr.sh](../tools/build_tinyasr.sh). See [TinyASR](../_context/tinyasr.md).
- Voice engine: `libs/sherpa-onnx-1.13.8.aar`, git-ignored, from `tools/fetch_voice_engine.sh`; about 25 MB per CPU type, 64-bit only (`jniLibs` excludes). The alias `.VoiceLauncher` is the second icon, off by default.

## Decisions
- 2026-12-17 Manual DI (`AppContainer`) instead of Hilt: less build time and memory, easy for agents to follow.
- 2026-12-17 Google code scanner instead of CameraX + ML Kit: no camera permission and no camera code; needs Play services.

## Open items
- Test on a real phone: QR scanning with the camera, pairing a second phone, sign-up with invite link, production hub (HTTPS, cold start).
- Every sign-in creates a new hub device; old ones pile up in the account (limit 50). Reuse or clean up later.
- Compiler deprecation warnings: `ListItem` overload and `PasswordVisualTransformation` (Compose 1.13). Harmless; migrate when convenient.
- Not built yet: home-screen widget, list+chat side by side on tablets/foldables, multi-select, video thumbnails/player, markdown in agent messages.
- Not yet tried on a device: voice recording/playback (needs the owner's voice), Camera capture, Document picker, signed-out guest agent rooms.
