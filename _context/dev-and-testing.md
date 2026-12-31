# Developing and testing
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How to build, test and run the app against the local hub on this laptop (7 GB RAM: run one heavy thing at a time).
Verified: 2026-12-19

## How it works
1. Local hub (parent project): `cd /home/neel/commut && PATH=~/.nvm/versions/node/v24.24.0/bin:$PATH pnpm dev` (API on http://127.0.0.1:3000; Postgres runs in Docker). Health: `curl http://127.0.0.1:3000/api/v1/ready`.
2. Test users on the local hub: `alice_test`, `bob_test`; password in git-ignored `.local/test-accounts.env`. Create more with `pnpm --silent accounts create <name>` in commut (password from stdin).
3. Fast checks (no Android): `./gradlew :core:test` (protocol, crypto, sync rules, HTTP client).
   Live check against the local hub (app tokens, changes long-poll, app-session revoke, device sign-out): `LINKWELL_LIVE_HUB=1 ./gradlew :core:test --tests '*LiveHubTest*'` (reads `.local/test-accounts.env`; reuses one chat "LinkWell live check"; signs its two devices out again).
4. App build: `./gradlew :app:assembleDebug`, APK at `app/build/outputs/apk/debug/app-debug.apk`. The debug build is `com.linkwell.app.debug` ("LinkWell Dev") and defaults to server `http://127.0.0.1:3000`.
5. Device: emulator `linkwell_api37` (see root note) or the owner's phone over USB. Run `adb reverse tcp:3000 tcp:3000` so `127.0.0.1:3000` on the device reaches the laptop's hub. Install: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
6. Second participant without a second phone: [tools/peer.py](../tools/peer.py) (join from QR text, send, edit, delete, react, read). Read a QR on screen with [tools/QrDecode.java](../tools/QrDecode.java) from a screenshot.
7. Look at the app: `android --no-metrics screen capture -o shot.png`, `android --no-metrics layout` (UI tree), `adb shell input tap X Y` / `input text`.

## Testing the control chat on the phone (2026-12-20, worked)
1. Local hub up (step 1), `adb reverse tcp:3000 tcp:3000`, install the debug APK (only `.debug`).
2. Phone (signed in as a test user): + > My computer or script > Create. The setup screen shows the pairing code and the phone's device id; the key is under Chat info > Encryption key > Show key (read it with `tools/adb_ui.py dump`).
3. `tools/control_peer.py --code … --key … --phone …` (the stand-in script). Buttons appear above the message box; try Status, Long output + Show more, Job, `/echo` (form), `/wipe` (the phone asks for fingerprint/screen lock, then a confirm card), change the key (old messages stay readable, the peer logs "cannot read"), Delete group for everyone (script token then gets 404).
4. Stop the peer, the hub and `adb reverse --remove tcp:3000`.

## Testing calls (2026-12-20)
1. Local hub (`pnpm dev` shows `calls` in `/capabilities`), `adb reverse tcp:3000 tcp:3000`, install the debug APK, phone signed in as a test user with a direct chat to `bob_test`.
2. `python3 -u tools/call_peer.py --user bob_test ring <chatId>` rings the phone (fake offer); `... answer 90` waits, so tapping the call icon on the phone reaches it and prints the phone's real offer/ICE. SDP is fake on the peer side, so the phone ends with "Couldn't connect"; audio needs two real devices.
3. Stop the hub (the `pnpm dev` child holds port 3000: kill by `ss -ltnp | grep :3000`), the peer and `adb reverse --remove`.

## Careful
- Owner's rule: stop whatever you started (local hub, emulator, `adb reverse` rules, background shells) as soon as your testing is done. Leave things you did not start (Postgres, the RustFS objectstore container) alone.
- Find tap targets by text with `android --no-metrics layout --flat` (JSON with `text`, `content-desc`, `center`) instead of guessing coordinates; the keyboard moves things.
- Release builds allow only HTTPS; the debug build may talk plain HTTP to 127.0.0.1, localhost and 10.0.2.2 only ([debug network config](../app/src/debug/res/xml/network_security_config.xml)).
- After hub code changes, the running hub keeps the old code: rebuild and restart it (`pnpm build && pnpm start` in commut, Node 24). Check with `curl 127.0.0.1:3000/api/v1/capabilities`.
- Two agents building at once share Gradle locks; a run can wait minutes and log "Could not close incremental caches" without failing.
- Gradle daemons are capped in `gradle.properties` for memory. Stop them with `./gradlew --stop` before starting the emulator if RAM is short.
- QR scanning needs Google Play services (the emulator's google_apis image has them) and a camera. On the emulator, test joins by putting the QR text through the same code path, or use a real phone.
- The owner offered their phone for testing: ask them to connect it when real-camera or real-device tests are needed. Their phone also has the release app (production, real account): never touch `com.linkwell.app`, only `.debug`.
- Files and photos locally: the hub needs object storage: `pnpm files:up` in commut (RustFS on :9000), then start the API with the four OBJECT_STORE_* values from commut's `.env.example`; on the phone also `adb reverse tcp:9000 tcp:9000`. Use a pushed test image (`adb push … /sdcard/Download/` + media scan) instead of the owner's own photos, and delete it afterwards.
- Testing a database migration: build the previous version in a git worktree (`git worktree add <scratch>/v1 <old commit>`, copy `local.properties`), install its debug APK, sign in and make data, then `adb install -r` the new one. Remove the worktree afterwards.
- OPPO phones show an "install finished" screen over the app after `adb install`; press BACK first. `adb shell input text` breaks on `(`; use `%s` for spaces. Select all in a field: `adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_A`.

- Laptop memory (7 GB): run one Gradle build at a time and `./gradlew --stop` after it. With the daemons, the hub and a browser running, memory and swap filled up, the hub answered 500 and the app rightly said "Not sent". `--stop` also kills a build started elsewhere.
- One Gradle daemon used from several worktrees grows until the laptop swaps and a build hangs (2026-12-24: 40 minutes without an end). End each build with `./gradlew --stop` inside the shared lock, and count a time limit only from when the lock is held.
- Never switch the owner's phone's screen off while testing without them: it locks and only their code opens it (2026-12-31).
- Phone signed out and only the owner can sign in: build the app once with another `applicationIdSuffix` (restore the file), `-Pandroid.injected.build.abi=arm64-v8a`, install with `adb install -t`. LinkWell Dev keeps its data. OPPO asks "Continue installation" on the screen.
- Voice mode without a person: play a WAV on the laptop (`pw-play`) while `adb shell input swipe x y x y <ms>` holds the circle.
- The hub shows a phone as online for 45 s after its last sign of life, also after a clean goodbye.
- App lock on LinkWell Dev without the owner: closing the prompt, rotation, sharing and calls can be tried; opening needs their finger. The switch is `app_lock` in `shared_prefs/app_prefs.xml` (`run-as`, app stopped).
- Emulator as a second phone next to the owner's: `-read-only -no-snapshot -no-window` leaves its saved state alone. It takes nearly 4 GB: no build at the same time, and stop it as soon as the laptop swaps (it restarted itself). Switch off its Google apps first. `input text` drops letters while it is slow: compare the field before going on. Its Google push link can be dead: toggle its Wi-Fi, then test with a message.
- The owner's phone may be the laptop's hotspot (`ip addr` shows `ap0`): never switch off its mobile data; its Wi-Fi switch then changes no network.
- OPPO refuses `pm revoke`/`pm grant` over adb: test missing permissions on the emulator.
- After testing against a copy of the hub's database, the phone's `syncCursor` is ahead of the real one and would skip messages: send that many messages on the real local hub (any chat) before using the phone there.

## Related
- [sync](./sync.md), [QR links](./qr-links.md)
