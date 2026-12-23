# app/.../ui/components
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: The shared parts every screen is built from. Stateless: values in, events out.
Connects to: [ui note](../_CONTEXT.md), [theme](../theme/_CONTEXT.md), [design system](../../../../../../../../../_context/design-system.md) (table: need → component), previews in [preview/](../preview/ComponentPreviews.kt).
Verified: 2026-12-23

## Files
- [Screen.kt](./Screen.kt): `LwScreen` and the top bars. [Buttons.kt](./Buttons.kt). [Fields.kt](./Fields.kt).
- [Rows.kt](./Rows.kt): chat row, plain row, settings rows, `MessageStatus`.
- [People.kt](./People.kt): avatars, badge, the mark (`LinkRings`, also used by the launch animation).
- [Dialogs.kt](./Dialogs.kt): sheets, menu, dialogs. `SheetBody` and `DialogBody` are the contents without a window, for previews.
- [Feedback.kt](./Feedback.kt): empty, notice, connection line, steps, skeletons, snackbar with undo, code frame.
- [Conversation.kt](./Conversation.kt): bubbles and composer. [Media.kt](./Media.kt): photo, file, voice. [Calls.kt](./Calls.kt).
- [RichText.kt](./RichText.kt): `richText` (links, search highlight); `remember` its result per text.
- [Icons.kt](./Icons.kt): `LwIcons`; add with `tools/fetch_icons.py <name>`.

## Decisions
- 2026-12-23 `Bubble` has no words of its own for a long press; the caller gives `longClickLabel`, because AI chats only copy.
- 2026-12-23 My own voice message keeps its play button while it is sent and has the X at the end, because a waiting one may be worth hearing.
- 2026-12-23 A disabled button is an outline, not a grey fill, because a grey fill looked the same as the secondary button.

## Lessons
- 2026-12-23 `BubbleText` lays out quote, text and time together (`above`), because a Column cannot stretch the time to the width of a wider quote.
