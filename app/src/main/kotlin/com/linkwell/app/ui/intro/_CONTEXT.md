# app/.../ui/intro
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Everything before the app proper: launch animation and first-open welcome pages.
Connects to: [ui note](../_CONTEXT.md), [design system](../../../../../../../../../_context/design-system.md).
Verified: 2026-12-18

## Files
### [IntroGate.kt](./IntroGate.kt)
- Does: wraps `AppNavigation` (called from `MainActivity`): LAUNCH (once per process) → WELCOME (first open and signed out) → app, with a fade/scale between stages.
### [LaunchAnimation.kt](./LaunchAnimation.kt)
- Does: after the system splash (same colour and mark): rings (`LinkRings`, the shared mark) slide together with a spring, small pulse, wordmark rises; about 1.1 s, then `onFinished`.
### [WelcomeScreen.kt](./WelcomeScreen.kt)
- Does: 3-page pager (encrypted, connect with a scan, history on the phone) with animated art, stretching page dots, Skip / Next / Get started. `WelcomePrefs` (plain prefs `ui.welcomeSeen`).
### [IntroPreviews.kt](./IntroPreviews.kt)
- Does: @Preview functions for welcome (light/dark), launch, chat-list skeleton. Render without a device: `android --no-metrics preview render :app --fqn=com.linkwell.app.ui.intro.IntroPreviewsKt.WelcomeDark -o out/`.

## Decisions
- 2026-12-18 Launch animation plays once per process, not on every resume, so it never slows down returning to the app.
- 2026-12-18 System splash via androidx core-splashscreen (`Theme.LinkWell.Starting` in res/values/themes.xml, colour `brand_leaf`), icon = launcher foreground.

## Lessons
- 2026-12-18 Text outside a Surface/Scaffold has no content colour and renders black in dark mode; give text on raw backgrounds an explicit colour. Found with `android preview`.
