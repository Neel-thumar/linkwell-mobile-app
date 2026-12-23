# app/.../update
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: In-app updates for the sideloaded app (Play Store in-app updates don't apply).
Connects to: [app package](../_CONTEXT.md), core [update](../../../../../../../../core/src/main/kotlin/com/linkwell/core/update/_CONTEXT.md), topic: [releases](../../../../../../../../_context/release.md#in-app-updates).
Verified: 2026-12-23

## Files
### [UpdateManager.kt](./UpdateManager.kt)
- Does: `state` (Idle, Checking, UpToDate, Available, Downloading, Ready, Failed), quiet automatic check (3 min after the app comes to the foreground, at most once per 24 h, silent on failure), `checkNow`, `dismiss(version)` for the chat-list strip, `download` (cache/updates/, progress, SHA-256 vs GitHub digest, then package name + higher versionCode + same signing certificate), `canInstall`/`permissionIntent` (Install unknown apps), `installIntent` (Android installer via FileProvider; the user confirms).
- Used by: [LinkWellApp](../LinkWellApp.kt) (`app.updates`), [UpdateScreen](../ui/settings/UpdateScreen.kt), chat-list `UpdateStrip`, Settings "App version".
- `Failed.message` is always a plain sentence (`problem`, `UpdateProblem`; tested in [UpdateProblemTest](../../../../../../test/kotlin/com/linkwell/app/update/UpdateProblemTest.kt)); exception text is never in it.
- Careful: owner's rule: calm. No popups, no check at app open, never blocks the screen. The debug app (`.debug`) can check and download but refuses to install the release APK (different package), by design.

## Decisions
- 2026-12-20 Feed = the public GitHub release the website already publishes, so no hub change was needed; the hub's publish script's `--notes` text becomes "What's new".
- 2026-12-23 The HTTP client is made on first use from `OkHttpHub.defaultClient()`, without a limit on the whole call, because a slow download may take long.
