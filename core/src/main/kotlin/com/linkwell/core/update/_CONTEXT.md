# core/.../update
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Where new app versions come from, and version comparison. Pure Kotlin, tested.
Connects to: [core note](../../../../../../../_CONTEXT.md), app [update](../../../../../../../../app/src/main/kotlin/com/linkwell/app/update/_CONTEXT.md), topic: [releases](../../../../../../../../_context/release.md#in-app-updates).
Verified: 2026-12-20

## Files
### [Updates.kt](./Updates.kt)
- Does: `Updates.FEED` (GitHub releases API of the public hub repo), `parse` (published `android-v*` releases with a `linkwell*.apk`, newest first; `sha256` from GitHub's asset `digest`; `notes` = body before `**Install:**`), `newer(current, list)`, `compare` (numeric dotted versions), `fetch` (blocking, OkHttp). Model `AppRelease`.
- Careful: depends on the hub's `scripts/publish-apk.sh` naming (tag `android-v<version>`, asset `linkwell-<version>.apk`, `**Install:**` line). If the hub changes them, update here. Unauthenticated GitHub API: 60 requests/hour per IP.
- Used by: [UpdateManager](../../../../../../../../app/src/main/kotlin/com/linkwell/app/update/UpdateManager.kt). Tests: [UpdatesTest](../../../../../../test/kotlin/com/linkwell/core/UpdatesTest.kt).
