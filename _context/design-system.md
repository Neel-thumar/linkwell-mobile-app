# Design system
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: How LinkWell looks and why, and which token or component to use. Look "marigold and leaf", 2026-12-23. What each screen contains: [redesign screens](./redesign-screens.md).
Verified: 2026-12-23 (rendered with `android preview`, light, dark and 200% text; not seen on a phone)

## The idea: colour belongs to people
1. The interface is ink on plain paper. The strong colours on a screen are people: marigold is **me** (my bubbles, the one next step), and each contact has one soft colour of their own, the same in the list, the header, quotes and group names.
2. So a glance answers "who?" and "what do I do next?", and nothing else competes. No cards around lists, gradients, glow or tinted panels: hairlines, headings and space separate things.
3. Avatar shape has meaning: **round = one person, squared = group, computer or AI chat.**
4. Leaf green is the ground of the brand: icon, launch, call screen; in light mode also links, switches and unread counts. In dark mode marigold takes that job.
5. The mark is two rings that really interlock, marigold and petal on leaf.

Why these: marigold and green are near-opposites, so mine and theirs separate without outlines; the other big messengers own green, blue and violet bubbles; the same ink text is readable on marigold in both themes. Unread counts use the accent, not marigold, because marigold on white is too pale for a small dot.

## Tokens ([theme](../app/src/main/kotlin/com/linkwell/app/ui/theme/_CONTEXT.md))
| Need | Use |
|---|---|
| Colour | `LinkWellTheme.colors`: `paper` page · `raised` sheet, menu, dialog · `sunken` search, notice, code block · `control` secondary button · `chatBackground` · `ink` / `inkSoft` text · `line` hairline · `lineStrong` visible edge · `accent` · `accentSoft` · `mine*` / `theirs*` bubbles · `danger*` · `online` · `inverse*` snackbar · `person(key)` |
| Text | `MaterialTheme.typography`; each slot's job is written in [Type.kt](../app/src/main/kotlin/com/linkwell/app/ui/theme/Type.kt). Nothing under 12 sp. Keys and codes: `MonoStyle` |
| Distance, size | `Space` (gutter 20, target 48), `Sizes` |
| Corners | `Corners`: controls 14, bubbles and notices 18, sheets and dialogs 26. Round only for people, counts, send and call buttons |
| Shadow | `Elevation`: only what floats over content |
| Motion | `Motion.spec()`, `expand()`, `collapse()`, `settle()`: they stop by themselves when the phone removes animations. Endless movement checks `Motion.reduced` |

Typeface: Atkinson Hyperlegible Next and Mono (OFL, licence in `res/raw/atkinson_ofl.txt`): made for low vision, I/l/1 and O/0 differ, which also matters for keys. The zero has a slash. Other scripts (Hindi, Gujarati) fall back to the phone's font.

## Components ([components](../app/src/main/kotlin/com/linkwell/app/ui/components/_CONTEXT.md))
| Need | Use |
|---|---|
| A page | `LwScreen` (bar, insets, snackbar, bottom button; `scroll = false` + `listPadding()` for lazy lists), `PageIntro` for a page that asks one thing |
| Bars | `LwTopBar`, `HomeTopBar`, `ChatTopBar`, `FindBar` |
| Buttons | `LwButton`: at most one Primary per screen; Danger only deletes. `busy` while working. Several: `ButtonStack`, never side by side. `FloatingAction(wide =)` (false: only the icon, while scrolling), `LwLink` for a way few people need, `LwIconButton` (needs a label), `FilterToggle` |
| Input | `LwField` (`help`, `error` under it), `SearchField` |
| Rows | `ChatListRow`; `LwRow` for other lists; `SettingSection` with `SettingItem`, `SettingSwitch`; `ChoiceRow` |
| People | `PeerAvatar` (loads the photo), `Avatar(kind =)`, `CountBadge`. Colour key: the device id if known, else the name |
| Sheet, menu | `LwSheet` + `SheetRow`; `LwMenu` + `LwMenuItem` in the same Box as its ⋮ button, at most six items |
| Questions | `ConfirmDialog` (title is the question with the name, body says what is lost and for whom, button is the verb), `DeleteMessageDialog`, `ChoiceDialog`, `InputDialog` |
| Telling | `EmptyState`, `Notice`, `ConnectionLine(sync state .line)`, `SlowNote(busy)`, `WorkingPane`, `SkeletonRows`, `NumberedSteps`, `offerUndo` |
| Codes | `CodeFrame { QrCode(..) }`: always white |
| Chat | `Bubble` + `BubbleText(above = quote or name) { BubbleMeta }`, `BubbleNote(onClick =)` when its words say "Tap", `BubbleQuote`, `ReactionStrip`, `ReactionPicker`, `DayDivider`, `UnreadDivider`, `ChatNote(icon =, onClick =, clickLabel =)`, `JumpToLatest`; `ComposerArea` with `ComposerButton`, `ComposerField`, `ComposerContext`; `ComposerPanel` instead of a composer; `RecordingBar(running =, onHear =, playing =)`; `MarkdownText(ink, soft, inset)` for laid-out text in a bubble |
| Media | `MediaFrame`, `FileTile`, `VoiceBar(meta = time and ticks)` with a `Transfer` state and `onCancel` while sending; `Removable` in the send preview |
| Calls | `CallHeader`, `CallControls`, `CallButton`, colours `CallColors` in both themes |

[ComponentPreviews](../app/src/main/kotlin/com/linkwell/app/ui/preview/ComponentPreviews.kt) shows all of them; every screen has its own `*Previews.kt`.

## Rules
- Menus (owner's taste, 2026-12-20): ⋮ is a dropdown under its button; long-press is a plain list; no tile grids. The composer floats over the wallpaper.
- Every colour from `LwColors` (the voice page only: `VoiceLook`), every icon from `LwIcons` ([fetch_icons.py](../tools/fetch_icons.py), Material Symbols Rounded). No inline hex, no material-icons-extended.
- Colour never carries meaning alone: read is a double tick, danger has words, online is also a word.
- Text wraps before it is cut; only names and previews may end in "…". At 150% text and more (`isLargeText`) times move under the text.
- A button is not disabled because a field is empty: it marks the field (`error`). Send in a composer is the exception.
- No Material dynamic colour: the app looks the same on every phone.
- Things that touch (runs of bubbles) have tight corners; things that stand alone have full ones.

## Check before calling a screen done
- Render light, dark and `fontScale = 2f` at 360 dp and look at it: `android --no-metrics preview render :app --fqn=<file>Kt.<name> -o <folder>`. Heights over about 2340 px are cut and squash the last row.
- Contrast is a unit test: [ThemeContrastTest](../app/src/test/kotlin/com/linkwell/app/ui/theme/ThemeContrastTest.kt) (text 4.5:1, edges 3:1, `control` 1.3:1 against every surface, both themes). A new role or pairing needs a line there.

## Careful
- `onMineSoft` is for `mine` only; on paper use `inkSoft`.
- The mark's geometry lives twice: `linkRings` in [People.kt](../app/src/main/kotlin/com/linkwell/app/ui/components/People.kt) and `res/drawable/ic_launcher_foreground.xml` / `_monochrome.xml` (scaled 0.88). `BrandPreviewsKt.Marks` shows both.
- Leaf lives twice: `Brand.Leaf` and `brand_leaf` in `res/values/colors.xml` (splash).
- Text outside a Surface has no colour and renders black in dark mode.

## Decisions
- 2026-12-31 The voice page wears its own five looks (replaces 2026-12-31 `CallColors` there), because the owner wants it to feel special and unlike the rest of LinkWell.
- 2026-12-23 Secondary buttons have their own colour `control` (replaces 2026-12-23 filled with `sunken`), because on the chat background and on dark incoming bubbles `sunken` could not be seen.
- 2026-12-23 Marigold and leaf, colour belongs to people, flat paper (replaces 2026-12-18 Iris violet gradient, glow and gradient avatars), because the gradient covered interface and people alike and looked like many other apps.
- 2026-12-23 Atkinson Hyperlegible Next (replaces 2026-12-18 Inter), for readability and distinct key characters.
- 2026-12-23 The slashed zero stays: Atkinson Hyperlegible Next has no plain one (no `zero` feature), and codes in Mono need the difference.
- 2026-12-23 The unheard part of a voice message is `voiceTrack` (3:1 on the bubble), not the inset colour, which could not be seen.
- 2026-12-23 Composer: attach left, camera inside the field, mic on the right which becomes send (replaces 2026-12-20 mic inside, camera outside), so the button under the thumb always sends something.

## Related
- [redesign behaviour](./redesign-behaviour.md), [redesign screens](./redesign-screens.md), [performance](./performance.md), [ui notes](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md), [intro notes](../app/src/main/kotlin/com/linkwell/app/ui/intro/_CONTEXT.md)
