# app/.../ui/theme
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Colours, type, sizes and motion. Nothing here knows about screens.
Connects to: [ui note](../_CONTEXT.md), [design system](../../../../../../../../../_context/design-system.md) (what to use when), [components](../components/_CONTEXT.md).
Verified: 2026-12-23

## Files
### [Color.kt](./Color.kt)
- Does: `Brand` (logo colours), `LwColors` roles with `LightColors` and `DarkColors`, `CallColors`, `PersonColor` (eight tones; `person(key)` picks one stably).
- Careful: every pair is checked by [ThemeContrastTest](../../../../../../../test/kotlin/com/linkwell/app/ui/theme/ThemeContrastTest.kt).
### [Type.kt](./Type.kt)
- Does: Atkinson fonts, `LinkWellTypography`, `MonoStyle`, `isLargeText`.
### [Tokens.kt](./Tokens.kt)
- Does: `Space`, `Sizes`, `Corners`, `Elevation`, `Motion`, `LocalReducedMotion`.
### [Theme.kt](./Theme.kt)
- Does: `LinkWellTheme` (maps the roles to Material 3, provides reduced motion), `SystemBarIcons`.
### [Legacy.kt](./Legacy.kt)
- Does: deprecated `Iris`, `BrandGradient`, `HeroGradient`, `SenderColors` in the new colours, until no screen uses them.
