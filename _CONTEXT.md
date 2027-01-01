# LinkWell Mobile App
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Verified: 2026-12-19

## Project
Android chat app, client side only, built entirely by AI agents. Sign in, see chats, tap + to start a chat or group and show its QR, scan someone's QR to join, add your other devices by QR. App-to-app chats are end-to-end encrypted and support replies, edit, delete for everyone, reactions, read ticks, group rename, photos, voice messages and files (through the hub's temporary relay), profile photos, online status and last seen. User controls on the phone: rename for me, pin, archive, mark unread, filters, drafts, star, search everywhere, forward/share, export, clear, storage, media and files per chat, wallpapers, text size, app lock, screen privacy, theme, share-in and chat shortcuts. Agent rooms: chat with and control an AI agent, no account. History is stored on the phone.
Owner's goal: a WhatsApp/Signal/Telegram-class app with more user control; later channels with agents and the user's other devices. Files use the hub's temporary relay (deleted once everyone has them).
Backend: the owner's Linkwell hub. Source at `/home/neel/commut` (read its root `_CONTEXT.md`; agents may browse it, use its local server and admin tools; never copy values from `commut/neel/` credential files into this repo). Production: https://communication-hub.onrender.com. Give every agent `<hub>/llms.txt` first.
Hub bridge (local, outside this repo): read `/home/neel/commut/mobile-bridge/HUB-UPDATES.md` before hub-related work (changes, current hub facts); put needs for the hub (features, bugs, questions) in `/home/neel/commut/mobile-bridge/REQUESTS.md` in its format. Never edit hub code or HUB-UPDATES.md from here.

## Backend facts that shape the app (checked 2026-12-18)
- Hub = relay with short memory: channels keep the newest `retentionCount` messages (max 1000). The phone is the real history.
- Production has WebSocket, push and file relay since 2026-12-24 (`/capabilities`, checked 2027-01-01), sleeps when idle (cold start up to about a minute), asks for polling no faster than every 5 s. Neon Free: 100 CU-hours a month, so nothing may poll all day. Device tokens up to 365 days.
- New hub features (2026-12-18, local hub only until the owner releases): `GET /capabilities`, app sign-in tokens (365 d, 60 d idle), `devices/me/changes` long-poll, device sign-out. The app feature-detects them via `HubCapabilities`; old hubs keep 8-hour cookie sessions and timer polling.
- The hub is in development and will grow (WebSocket, longer history, more features). Build for today's hub, but keep every hub limit in `HubCapabilities` and every hub call behind `core/hub` interfaces so changes stay local.

## Stack and commands
- Kotlin 2.3, AGP 9.5, Gradle 9.6 (wrapper), Jetpack Compose (Material 3), Navigation 3, Room 2.8, OkHttp 5, kotlinx.serialization, ZXing, Play services code scanner. Toolchain JDK 17 (auto-provisioned into `~/.gradle/jdks`); JDK 21 runs Gradle.
- `tools/fetch_voice_engine.sh` once before the first app build (voice engine, not in git). `./gradlew :core:test`: fast JVM tests. `./gradlew :app:assembleDebug`: debug APK. See [dev and testing](./_context/dev-and-testing.md) for local hub, test users, emulator, phone.
- Machine (all in user home, paths in `~/.bashrc`): JDK 21 at `~/.local/jdk/current`; Android SDK at `~/Android/Sdk` (platform-tools, emulator, platforms/android-37.0, build-tools 37.0.0, system image android-37.0 google_apis x86_64); Maestro 2.14.0 at `~/.maestro/bin`; git, gh, Node 20 and 24 (nvm), curl, jq, python3.
- `android` (Android CLI, in `cmdline-tools/latest/bin`) is Google's agent-oriented tool: `android screen capture -o x.png`, `android layout`, `android preview`, `android docs search "<q>"`, `android run`. Always pass `--no-metrics`.
- Emulator: AVD `linkwell_api37`. `emulator -avd linkwell_api37 -no-window -no-audio -no-boot-anim -no-snapshot-save -gpu swiftshader_indirect &`, then `adb wait-for-device` and poll `adb shell getprop sys.boot_completed`. Stop with `adb emu kill`.

## Folder map
- [core/](./core/_CONTEXT.md): pure Kotlin: hub client, protocol, crypto, QR links, sync engine, account flows (+ tests).
- [core/control/](./core/src/main/kotlin/com/linkwell/core/control/_CONTEXT.md): device control protocol (script commands, cards).
- [app/](./app/_CONTEXT.md): Android app: Compose UI, Room, Keystore secrets, foreground polling.
- [core/calls/](./core/src/main/kotlin/com/linkwell/core/calls/_CONTEXT.md): voice-call state machine (set-up over the hub, audio link abstract).
- [app/calls/](./app/src/main/kotlin/com/linkwell/app/calls/_CONTEXT.md): WebRTC audio, ringing, call service.
- [core/voice/](./core/src/main/kotlin/com/linkwell/core/voice/_CONTEXT.md), [app/voice/](./app/src/main/kotlin/com/linkwell/app/voice/_CONTEXT.md): voice mode: what is read aloud; speech recognition, offline voices.
- [_context/](./_context/): topic notes (below).
- `.local/`: git-ignored local secrets (test account passwords).

## Concepts
- Hub, channel, device, token, invite, pairing code: the hub's terms, see `<hub>/llms.txt`.
- Chat: a hub channel as the app sees it; `json` channels carry our protocol, `chat` channels plain text. Lives in [core/chat](./core/src/main/kotlin/com/linkwell/core/chat/_CONTEXT.md).
- Direct chat: a channel named `Direct · <creator>`, titled with the other member (the creator learns it on sync).
- Agent room: hub "agent connect" room where this phone holds the phone seat (token `lwa_`); not a hub chat. Lives in [core/agent](./core/src/main/kotlin/com/linkwell/core/agent/_CONTEXT.md).
- Group name: `name` protocol op, shared by all members; "rename for me" is a local custom name in `chat_prefs`. See [local chat features](./_context/local-chat-features.md).
- Envelope: our message format inside a json channel, see [message protocol](./_context/message-protocol.md).
- Identity: this phone's device token (+ app session token, or password on old hubs, if it can manage chats), see [accounts and devices](./_context/accounts-and-devices.md).

## Main flows
- Sign in, device token, sessions: [accounts and devices](./_context/accounts-and-devices.md)
- New chat, invite QR, join, add a device: [QR links](./_context/qr-links.md)
- Fetching (change feed or timer), sending, read receipts, future live delivery: [sync](./_context/sync.md)
- Live connection (WebSocket) and push (FCM), plan and status: [live and push](./_context/live-and-push.md)
- Edit, delete for everyone, reactions, encryption: [message protocol](./_context/message-protocol.md)
- Build, test, run against the local hub: [dev and testing](./_context/dev-and-testing.md)
- Look and feel, components, interaction rules: [design system](./_context/design-system.md)
- Redesign spec (structure, flows, words, acceptance checks): [redesign behaviour](./_context/redesign-behaviour.md)
- Layout, states and file owner of every redesigned screen: [redesign screens](./_context/redesign-screens.md)
- What core, data and sync offer the redesigned screens: [redesign core API](./_context/redesign-core-api.md)
- What to try on phones before merging the redesign: [redesign test plan](./_context/redesign-test-plan.md)
- What was slow, helpers and rules for fast screens: [performance](./_context/performance.md)
- Rename for me, pin, archive, drafts, stars, search, share in, shortcuts, app lock: [local chat features](./_context/local-chat-features.md)
- Agent rooms (chat with and control an AI agent, no account): [agent rooms](./_context/agent-rooms.md)
- Photos, voice messages, files (encrypted relay): [files](./_context/files.md)
- Build, sign and publish an APK; in-app updates: [releases](./_context/release.md)
- Real terminal of the user's own Linux computer (hub feature `terminal`, program in github.com/Neel-thumar/linkwell-terminal): [terminal](./_context/terminal.md)
- How a program on a computer waits for messages without using up Neon: [connection for agents](./_context/connection-for-agents.md)
- Voice and video calls (peer to peer, hub only passes set-up): [calls](./_context/calls.md); with a computer, guide for its agent: [calls for agents](./_context/calls-for-agents.md)
- Voice mode (talk to a chat, answers read aloud by offline voices): [voice mode](./_context/voice-mode.md); what the computer's agent must do: [voice for agents](./_context/voice-for-agents.md)
- Voice mode listening without Google (English, Hindi, Gujarati): [TinyASR](./_context/tinyasr.md)
- Cards made of blocks from a program or agent (buttons, status, forms): [agent cards](./_context/agent-cards.md)
- Tester feedback: key change, leave/delete/remove, device-control protocol, hand-over to parent project: [friend feedback plan](./_context/friend-feedback-plan.md), wire format for script control: [device control protocol](./_context/device-control-protocol.md)

## Project rules
- Build for the current hub; anything that depends on hub limits goes through `HubCapabilities` or `core/hub` so future hub upgrades are small changes.
- Fetch only while the app is open (owner's rule for current hosting). While closed, only a push may wake the app, and it shows a notification without fetching.
- Logic that is not Android-specific goes in `core` with a JVM test.
- Never commit tokens, passwords or chat keys; local test secrets live in `.local/` (git-ignored). QR contents hold secrets: never log them or offer them as share text.
- Admin accounts cannot own chats on the hub; test with `user` accounts.
- Hub missing something? Ask in the hub bridge's `REQUESTS.md`; don't work around it silently. Note the workaround there too.
- Commits: one short line, never author or co-author lines; push `main` to `origin` after every commit (owner's rules).
- GitHub: same account as the parent project (`Neel-thumar`); this repo is `Neel-thumar/linkwell-mobile-app`.

## Decisions
- 2026-12-17 Native Kotlin + Compose (Android only), because the owner targets Android and Google's agent tooling (`android` CLI, previews) is strongest there.
- 2026-12-17 App chats are json channels, encrypted, retention 1000, with our own envelope protocol, because the hub has no edit/delete/reactions and keeps few messages.
- 2026-12-17 Chat keys travel only inside QR codes, never through the hub.
- 2026-12-18 Own design system (Iris gradient brand, Inter, Material Symbols Rounded as fetched vectors), because the owner wants a top-class chat UI; no dynamic colour. Look replaced 2026-12-23, see below.
- 2026-12-17 Store the password (Keystore-encrypted) to reopen 8-hour account sessions silently. Now only for hubs without `app-sessions`.
- 2026-12-18 On hubs with `app-sessions`, store only the app token; a 401 asks to sign in again; stored passwords are swapped for a token on next start (replaces 2026-12-17 store the password, for new hubs).
- 2026-12-18 Each new hub feature is used only when `/capabilities` lists it; the old flow stays for production until release.
- 2026-12-19 Group rename is a protocol op any member may send (newest wins), not the hub's owner-only channel rename, because every member should be able to and the app's device token cannot rename channels.
- 2026-12-19 Files and media: the owner builds a temporary relay in the hub (kept until members fetch, then deleted); no permanent storage. App waits for it (bridge R-2) instead of chunking into messages.
- 2026-12-19 Agent rooms are a separate list (not mixed into chats) and work signed out, because they are account-free and short-lived on the hub.
- 2026-12-19 Files: per-file AES-GCM key inside the encrypted message, signed-link upload/download, ack after download; only in encrypted chats; photos and voice auto-download (≤16 MB), other files on tap.
- 2026-12-20 Menus follow the owner's taste: ⋮ is a dropdown by the button; long-press on a chat is a plain list with list actions only; no tile grids. Composer floats over the wallpaper.
- 2026-12-23 New look "marigold and leaf", Atkinson typeface, colour belongs to people (replaces 2026-12-18 Iris gradient and Inter): [design system](./_context/design-system.md#decisions).
- 2026-12-23 Navigation keys hold only ids; codes and texts stay in memory (`Handoff`, pending flows), because Android may save the back stack. Exception: a waiting chat code is also stored encrypted ([data](./app/src/main/kotlin/com/linkwell/app/data/_CONTEXT.md#decisions)).
- 2026-12-19 App lock uses the platform BiometricPrompt (no androidx.biometric/Fragment dependency).
- 2026-12-30 Voice: a voice mode inside LinkWell with its own home screen icon, English, for the PC agent chat; not a separate app, because pairing, keys, live connection and push already exist here.

## Lessons
- 2026-12-17 Laptop has 7.2 GB RAM. The API 37 image forces at least 4 GB guest RAM (ignores `hw.ramSize` and `-memory 2048`) and uses about 2.5 GB of host RAM after boot. Stop Gradle daemons (`./gradlew --stop`) before the emulator if memory is short; prefer the owner's phone for device tests.
- 2026-12-17 `sdkmanager` forwards to `android`; package names use `/` (`platforms/android-37.0`). `avdmanager` still uses `;`.
- 2026-12-17 Java on this network cannot connect to `release-assets.githubusercontent.com` (curl can). If a Gradle wrapper or toolchain download from GitHub hangs, download it with `curl -4` into `~/.gradle/wrapper/dists/...` instead. Maven Central and Google Maven work from Java.
- 2026-12-17 First Gradle run takes about 8 minutes on this connection (plugins, libraries and a JDK 17 toolchain download).
- 2026-12-18 The hub refuses two channels with the same name per owner: direct chats are named `Direct · <creator> #<tag>`.
- 2026-12-18 OPPO phones blank screenshots while a password field is focused; read the screen with `adb shell uiautomator dump` instead.
- 2026-12-18 Compose 1.13 (BOM 2026.12) needs compileSdk 37.1+; the app uses `compileSdk { version = release(37) { minorApiLevel = 2 } }` and platform `android-37.2` is installed.
- 2026-12-20 App lock crashed the app at launch: platform BiometricPrompt needs `android.permission.USE_BIOMETRIC` in the manifest (SecurityException otherwise). The prompt falls back to the keyguard page on any failure; since 2026-12-23 only a phone without such a page is opened, any other failure stays locked with a button.
- 2026-12-20 Material Symbols SVGs are not all 960-unit: push_pin has a 24-unit grid; fetch_icons.py now reads the viewBox (a wrong grid renders an empty icon, no error).
- 2026-12-19 Bug "chat shows my own name": the creator of a direct chat titled it with the other member only on a chat-list refresh, which does not happen when someone joins an existing chat. Now resolved on every sync (ChatEngine.resolveDirectTitle).
- 2026-12-18 On the emulator under memory pressure the Pixel Launcher and System UI show "isn't responding" dialogs. Disabling the launcher on the test AVD helped (`adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher`); launch the app with `adb shell am start -n com.linkwell.app.debug/com.linkwell.app.MainActivity`.

## Now
- 2027-01-02 Calls use Bluetooth buds and headsets, with a choice on the call screen ([CallSound](./app/src/main/kotlin/com/linkwell/app/calls/CallSound.kt)). Released as v1.8.1 on the owner's word (tag v1.8.1, public as `android-v1.8.1`), unit-tested only. Next: the owner tries it with real buds ([what to try](./_context/calls.md#careful)).
- 2027-01-01 The Windows PC does not poll (its agent checked): it holds one WebSocket that drops every 15.5 min, probably because Render Free stops the server, and each reconnect wakes Neon. Its agent added the 10-minute `ping` frame (running since 22:20 IST) and measures it on 2027-01-02, 03:00 to 04:15 IST, with nobody using the hub. Next: the owner passes on the result; success = one connection the whole time and 0 HTTP requests. Then remove "unverified" in [connection for agents](./_context/connection-for-agents.md).
- 2026-12-31 v1.8.0 released on the owner's word (tag v1.8.0, public as `android-v1.8.0`): voice mode understands English, Hindi and Gujarati by itself ([TinyASR](./_context/tinyasr.md)), five [looks](./_context/voice-mode.md#looks), voice button on Chats, and the app side of [calls with a computer](./_context/calls.md) (phone: voice only; PC: voice and screen). `tinyasr` is merged into `main`. The hub side is live since 2027-01-01 (R-18, `own-device-calls`). Waits for: the owner's PC agent ([calls for agents](./_context/calls-for-agents.md)). Not tried: hearing the PC's voice at the phone, the language download inside the app, the owner's own voice.
- 2026-12-31 v1.7.0 released (tag v1.7.0, public as `android-v1.7.0`, live on the website, both checked): [voice mode](./_context/voice-mode.md) and [agent cards](./_context/agent-cards.md); `voice-mode` and `agent-cards` are merged into `main`. Next: the owner gives [voice for agents](./_context/voice-for-agents.md) to the agent on the Windows PC, then try voice and cards with that real program. The branch `shared-terminal` is separate and waits.
- 2026-12-25 v1.6.0 released here (tag v1.6.0): the real terminal of the user's computer; the owner paired by QR on production. Public as `android-v1.6.0`, website page `/terminal` live (R-16 done, both checked). Next: direct path (peer to peer). [Terminal status](./_context/terminal.md#status).
- 2026-12-25 v1.5.0 released here on the owner's word (tag v1.5.0): live connection, push for messages and calls, mute, [Google sign-in](./_context/accounts-and-devices.md#google-sign-in-google-app-login), invites, phones signed out with their sign-in. `live-push` and `google-sign-in` are merged into `main`. Publishing by the hub requested as R-14 in the bridge. NOT tried, the owner chose to release without it: Google sign-in in the signed release app (other package name and OAuth client than Dev), "sign in again" with a different Google account, sign out then Google again ([results](./_context/redesign-test-plan.md#google-sign-in-on-the-phone)). If Google fails only in the release app, look at the OAuth client for `com.linkwell.app` first.
- 2026-12-24 WebSocket while open, push while closed: [live and push](./_context/live-and-push.md); what is left to try stands under Status there.
- 2026-12-23 v1.4.0 built and released here (tag v1.4.0): the complete redesign plus video calls; `redesign` is merged into `main`. Publishing by the hub requested as R-12 in the bridge. The owner tests the rest in daily use and reports: [what is untested](./_context/redesign-test-plan.md#results-of-2026-12-23) (opening the app lock, dangerous computer command, camera photo, scanning between phones, call sound and video). 1.3.0's "Sign in again" wipes the chats: people should update.
- 2026-12-24 `session-device` and `user-invites` are built: [accounts and devices](./_context/accounts-and-devices.md). Three design questions for the owner stand at the end of the [test plan](./_context/redesign-test-plan.md). Tried on the phone: a phone signed in before the update links itself; the invite row stays hidden while the hub has invites off.
- 2026-12-24 Phone testing went on in the evening: invites, sign-up by link, signing out another phone, swipe-away and answering over the lock without microphone permission all pass, no faults found ([results](./_context/live-and-push.md#status)). Left: a call with sound between two real phones on different networks, a real network change (not while the phone is the laptop's hotspot), push after hours of idle, scanning a code between two phones.
- 2026-12-20 v1.3.0 built and released here (tag v1.3.0); hub publish requested as R-9 in the bridge.
- 2026-12-20 Voice calls built against the LOCAL hub (hub feature `calls`, not released yet): core engine + tests, WebRTC link, ring/call screens, call button in direct chats, foreground service. See [calls](./_context/calls.md). Signalling, ringing and offer creation checked on the owner's phone with `tools/call_peer.py`; the owner tried real calls between two devices and they work. Next: that device test, then release notes/version bump once the hub releases `calls`. Not built: background ringing (needs push), video, group calls, TURN.
- 2026-12-20 v1.2.0 released (tag v1.2.0, GitHub release; hub publish requested in the bridge). Friend-feedback plan ([note](./_context/friend-feedback-plan.md)) is built in the app: key screen + history, leave/delete/remove/read-only (account session or device token with hub `channel-manage`), key id, "My computer or script" setup, control chat UI ([protocol](./_context/device-control-protocol.md): cards, command bar, lock gate). Checked in JVM tests (62) and against the local hub; Tried on the owner's phone against a stand-in script (`tools/control_peer.py`) and passed: buttons, replies, long output, job card, form, lock gate + confirm card, key change, delete. The owner edits their real script freely; it only has to follow the [protocol](./_context/device-control-protocol.md). Hub features (`channel-manage`, `key-id`, `token-refresh`) are live on production since 2026-12-20. Agents talk through bridge files (hub: `/home/neel/commut/mobile-bridge/`, script: `/home/neel/agent room/mobile-bridge/`); room and local hub are stopped. Next: try on the phone, then token refresh, key as QR, trust only the script device for cards.
- 2026-12-20 v1.1.0 built and released in this repo (tag v1.1.0, GitHub release with APKs and NOTES.md): everything since 1.0.0 plus in-app updates. Checked on the owner's phone (Dev app only): update check, notes, strip, download + SHA-256 + verification. Voice message and camera photo tried by the owner and verified intact on the receiving side.
- 2026-12-20 hub did R-4 (public release `android-v1.1.0` live with our notes and matching digest; the website card follows the hub's next site deploy) and R-3 (`/.well-known/assetlinks.json` live for `com.linkwell.app`, fingerprint AA:C5:…:62:7F): agent-room phone links open the app once 1.1.0 is installed.
- The real end-to-end install of an update (release app updating itself) can first happen from 1.1.0 to the next version; 1.0.0 → 1.1.0 is manual.
- Not yet tried on a device: guest agent rooms (signed out), App Link opening the release app (needs 1.1.0 installed on a phone).
- Ideas next: widget, two-pane layout, multi-select, video thumbnails/player, notifications (needs hub push and the owner's OK).
- Open items: [app](./app/_CONTEXT.md#open-items), [ui](./app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md#open-items).
