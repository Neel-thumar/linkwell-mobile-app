# Releases
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How to build, sign and publish a LinkWell APK. v1.0.0 released 2026-12-18.
Verified: 2026-12-18

## How it works
1. Bump `versionCode` (+1) and `versionName` in [app/build.gradle.kts](../app/build.gradle.kts).
2. `./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug` (wait until no other Gradle build runs).
3. Release signing reads git-ignored `.local/release-signing.properties` + `.local/linkwell-release.jks`. Without them the release APK is unsigned (cannot be installed).
4. Copy APKs to `releases/v<version>/` (APKs git-ignored; README and SHA256SUMS committed), then `git tag v<version>` and `gh release create v<version> releases/v<version>/*.apk`.

## Careful
- The release key must never change or be lost: Android refuses updates signed with another key. Back up `.local/linkwell-release.jks` and its properties file outside the laptop. Never commit them.
- Release default server is production (HTTPS only); debug default is the local hub.
- Lint's release check is off (`lint { checkReleaseBuilds = false }`): it ran out of memory with the 1.5 GB Gradle heap. Run `./gradlew :app:lint` on its own when there is memory.
- Future (owner's plan): in-app update check; APKs hosted on the LinkWell website or similar. Not built.

## Related
- [dev and testing](./dev-and-testing.md), [root note](../_CONTEXT.md)
