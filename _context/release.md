# Releases
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How to build, sign and publish a LinkWell APK, and how installed apps update themselves. v1.0.0 released 2026-12-18, v1.1.0, v1.2.0 and v1.3.0 built 2026-12-20, v1.4.0 2026-12-23, v1.5.0 and v1.6.0 2026-12-25, v1.7.0 and v1.8.0 2026-12-31, v1.8.1 2027-01-02.
Verified: 2026-12-31

## How it works
1. Bump `versionCode` (+1) and `versionName` in [app/build.gradle.kts](../app/build.gradle.kts).
2. `./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug` (wait until no other Gradle build runs).
3. Release signing reads git-ignored `.local/release-signing.properties` + `.local/linkwell-release.jks`. Without them the release APK is unsigned (cannot be installed).
4. Copy APKs to `releases/v<version>/` (APKs git-ignored; README, NOTES.md and SHA256SUMS committed), then `git tag v<version>` and `gh release create v<version> … --notes-file releases/v<version>/NOTES.md`.
5. Write `releases/v<version>/NOTES.md` for users ("What's new", light markdown: `##`, `-`, `**bold**`): it is shown inside the app's update screen.
6. Ask the hub project (bridge REQUESTS.md) to run `scripts/publish-apk.sh <apk> --notes "$(cat NOTES.md)"`: that public release is what users and the in-app check see. With the owner's word the app agent may do it (1.7.0): `--dry-run` first, then run it in `/home/neel/commut`, `pnpm web:test` and `web:build`, commit only `mobileApp.ts`, push `main` (Render deploys by itself), add a done line to the bridge.

## Where users get it
- The hub's website home page ("Mobile app" section) offers the APK. The parent project publishes it as a GitHub release asset of its public repo (`Neel-thumar/communication-hub`, tag `android-v<version>`, file `linkwell-<version>.apk`) with `scripts/publish-apk.sh`, and lists version, size and SHA-256 in `commut/apps/admin-web/src/site/mobileApp.ts`.
- v1.0.0 there was checked byte-identical to `releases/v1.0.0/LinkWell-1.0.0.apk` (same SHA-256) on 2026-12-18.
- New version: build here, then hand the signed APK to the hub project to publish (do not edit hub code from this project; ask through `commut/mobile-bridge/REQUESTS.md`).

## In-app updates
1. [core Updates](../core/src/main/kotlin/com/linkwell/core/update/Updates.kt) reads the public GitHub releases (`android-v*`, `linkwell-*.apk`, `sha256:` digest, notes = text before `**Install:**`).
2. [UpdateManager](../app/src/main/kotlin/com/linkwell/app/update/UpdateManager.kt): quiet check 3 min after coming to the foreground, max once a day → a closable strip on the chat list; Settings › App version › [UpdateScreen](../app/src/main/kotlin/com/linkwell/app/ui/settings/UpdateScreen.kt) checks on demand and shows what's new.
3. Download → verify SHA-256, package, higher versionCode, same signing certificate → "Allow updates" (Install unknown apps, once) → Android's installer (user taps Install). Data stays (same key).
4. 1.0.0 has no check: its users update once by hand from the website.

## Versions
- 1.2.0 (versionCode 3, 2026-12-20): device-control chat, key change, chat management. Same release key as 1.1.0 (cert SHA-256 starts aac55db8). Production lists `channel-manage`, `key-id` and `token-refresh` (checked 2026-12-20), so 1.2.0 uses them at once; older hubs still work because every feature is detected via `/capabilities`.

- 1.3.0 (versionCode 4, 2026-12-20): voice calls (peer to peer; needs hub feature `calls`, still local-only when built, so the call button stays hidden on production until the hub releases it). Adds the WebRTC library (APK 56 MB). Same release key.

- 1.4.0 (versionCode 5, 2026-12-23): complete redesign and video calls (hub feature `video-calls`, live). Same release key, database schema unchanged (v5). The redesign was tested on a phone as a debug build; the signed release file itself was checked (key, version, server) but not installed.

- 1.5.0 (versionCode 6, 2026-12-25): live connection, push for messages and calls, mute, Google sign-in, invites, phones signed out with their sign-in. New permissions: notifications, full-screen calls. Same release key, database schema unchanged (v5). Tested on a phone as a debug build; the signed file was checked (package, version, key, server) but not installed, so Google sign-in in it is untried: it depends on the OAuth client for `com.linkwell.app` with this key's SHA-1.

- 1.6.0 (versionCode 7, 2026-12-25): terminal of the user's computer (hub feature `terminal`, live). Same release key, database schema unchanged. APK 77 MB (terminal library for four processor types).

- 1.7.0 (versionCode 8, 2026-12-31): voice mode and agent cards. Same release key, database schema unchanged. APK 124 MB (voice engine for two processor types). Needs `tools/fetch_voice_engine.sh` once before building. Voice was tested on the owner's phone as a debug build; cards were not tried with a real program.

- 1.8.0 (versionCode 9, 2026-12-31): TinyASR listening (English, Hindi, Gujarati), voice looks, voice button, calls with a computer. Same release key, database schema unchanged. Needs `tools/build_tinyasr.sh` once besides `tools/fetch_voice_engine.sh` (without it the languages are missing and nothing warns: check that the APK holds `libtinyasr_jni.so`). Tested on the owner's phone as a debug build; the five language downloads were checked against their checksums from the laptop.

- 1.8.1 (versionCode 10, 2027-01-02): calls use Bluetooth buds and headsets. Same release key, database schema unchanged. Unit-tested only: released on the owner's word before a try with real buds.

## Careful
- `assembleRelease` with `--no-daemon -Pkotlin.compiler.execution.strategy=in-process` needs `"-Dorg.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=1g"`: with 512 MB metaspace it hangs without failing, and the old APK stays in the output folder. Always check the version of the APK.
- The release key must never change or be lost: Android refuses updates signed with another key. Back up `.local/linkwell-release.jks` and its properties file outside the laptop. Never commit them.
- Release default server is production (HTTPS only); debug default is the local hub.
- Lint's release check is off (`lint { checkReleaseBuilds = false }`): it ran out of memory with the 1.5 GB Gradle heap. Run `./gradlew :app:lint` on its own when there is memory.
- The owner's phone has BOTH apps: LinkWell (`com.linkwell.app`, production, real account) and LinkWell Dev (`.debug`, local hub). Agents test only on Dev; never install a release over the owner's app without asking.
- Android's window can hang at "Updating…" on OPPO (seen 2026-12-25, 1.4.0 → 1.5.0 on the owner's phone; not our app: download and checks were done). Two verifiers must answer, Play Protect and `com.oplus.stdsp`; the phone killed `com.oplus.stdsp` for memory 5 s after the start, and the install session stayed committed at 0.9 without a result (that it waits for this answer is (unverified)). The old version and its chats stay. An adb install of LinkWell Dev hung the same way on 2026-12-24 and the next try worked. Look with `adb shell dumpsys package` ("Active install sessions", "Verifiers").

## Related
- [dev and testing](./dev-and-testing.md), [root note](../_CONTEXT.md)
