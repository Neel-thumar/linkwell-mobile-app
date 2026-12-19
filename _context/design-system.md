# Design system
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How LinkWell looks and why, so new screens match. Owner asked for a top-class, modern chat UI (2026-12-18).
Verified: 2026-12-20

## How it works
1. Brand: "Iris" violet-indigo with a violet gradient (`BrandGradient`) for own bubbles, primary buttons, unread badges, the logo and icon tiles. Neutrals are cool greys; dark mode is near-black (#0B0B12) with a faint violet glow at the top of chats.
2. Type: Inter variable font, tight negative tracking on large titles ([Type.kt](../app/src/main/kotlin/com/linkwell/app/ui/theme/Type.kt)).
3. Shape: rounded everywhere (pills for buttons, inputs, search; 20 dp bubbles; 24-32 dp cards and sheets).
4. Avatars: gradient circle with initials, colour stable per name; groups show a group icon.
5. Chat: runs of messages from one sender within 5 min sit together, only the last bubble has a small "tail" corner; day chips; reply quote with a coloured bar; reactions as a pill overlapping the bubble; ticks: clock, check, double check (cyan when read), error.
6. Interaction: swipe right to reply (haptic at threshold), long press for reactions and actions sheet, tap failed message to retry, jump-to-latest button, slide transitions between screens, QR screen raises brightness.
7. Launch: system splash (brand colour + ring mark) → [LaunchAnimation](../app/src/main/kotlin/com/linkwell/app/ui/intro/LaunchAnimation.kt) (rings link, wordmark rises) → first-open [WelcomeScreen](../app/src/main/kotlin/com/linkwell/app/ui/intro/WelcomeScreen.kt). Launcher icon: vector rings on the gradient, adaptive and themed (`res/drawable/ic_launcher_*.xml`).
8. Loading: shimmer skeleton rows (`shimmerBrush`, `SkeletonChatRow`) while the first sync runs; never show an empty state before the first sync.
9. Check looks without a device: `android --no-metrics preview render :app --fqn=<preview>` (see [intro notes](../app/src/main/kotlin/com/linkwell/app/ui/intro/_CONTEXT.md)).
10. Menus (owner's preferences, 2026-12-20): the ⋮ menu in a chat is a dropdown anchored under the ⋮ button (WhatsApp style, [ChatMenu](../app/src/main/kotlin/com/linkwell/app/ui/chat/ChatMenu.kt)); long-press on a chat is a plain list sheet (icon + label rows) with list management only; the attach menu and Agent rooms header use round gradient `ActionCircle`s; "New" uses `ActionRow`s. No big grey tiles (the old `ActionTile` is gone).
11. Composer floats over the wallpaper: round attach button, message pill with the mic at its end, round camera button that becomes send when there is text. The wallpaper ([Wallpapers](../app/src/main/kotlin/com/linkwell/app/ui/chat/Wallpapers.kt)) fills everything under the top bar.
12. Icons: Material Symbols Rounded only, fetched as vectors ([tools/fetch_icons.py](../tools/fetch_icons.py)).

## Why it is this way
- One gradient accent keeps the app recognisable; everything else stays quiet so messages stand out.
- No Material dynamic colour: the brand should look the same on every phone.

## Careful
- Read secondary text on own bubbles from `LinkWellTheme.colors.metaMine`, not `colorScheme.outline` (unreadable on the gradient).
- New colours go in [Color.kt](../app/src/main/kotlin/com/linkwell/app/ui/theme/Color.kt) / `LwColors`, never inline hex in screens (exception: QR card is always white for scanning).

## Related
- [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [components](../app/src/main/kotlin/com/linkwell/app/ui/components/Components.kt)
