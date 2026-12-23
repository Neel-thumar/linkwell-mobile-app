# app/.../ui/intro
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Everything before the app proper: the launch animation.
Connects to: [ui note](../_CONTEXT.md), [design system](../../../../../../../../../_context/design-system.md).
Verified: 2026-12-23

## Files
### [IntroGate.kt](./IntroGate.kt)
- Does: wraps the lock gate and `AppNavigation` (called from `MainActivity`): launch animation once per process, then the app. Skipped with reduced motion.
### [LaunchAnimation.kt](./LaunchAnimation.kt)
- Does: after the system splash (same colour and mark): rings (`LinkRings`, the shared mark) slide together with a spring, small pulse, wordmark rises; about 1.1 s, then `onFinished`.
### [IntroPreviews.kt](./IntroPreviews.kt)
- Does: preview of the animation's first frame. How to render: [design system](../../../../../../../../../_context/design-system.md#check-before-calling-a-screen-done).

## Decisions
- 2026-12-18 Launch animation plays once per process, not on every resume, so it never slows down returning to the app.
- 2026-12-18 System splash via androidx core-splashscreen (`Theme.LinkWell.Starting` in res/values/themes.xml, colour `brand_leaf`), icon = launcher foreground.
- 2026-12-23 No welcome pages (replaces the three pages of 2026-12-18): the first screen is the first decision, [StartScreen](../auth/StartScreen.kt).

## Lessons
- 2026-12-18 Text outside a Surface/Scaffold has no content colour and renders black in dark mode; give text on raw backgrounds an explicit colour. Found with `android preview`.
