# core/voice
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: What of a message is read aloud in voice mode, and the stored form of its two fields.
Connects to: [core notes](../../../../../../../_CONTEXT.md), [voice mode](../../../../../../../../_context/voice-mode.md), [core/chat](../chat/_CONTEXT.md)
Verified: 2026-12-31

## Files
### [VoiceText.kt](./VoiceText.kt)
- Does: `meta`/`via` (raw of a TEXT row), `spoken(message)`, `plain` (markdown, code, links, emoji out), `sentences` (pieces for the engine), `language` (Hindi or Gujarati script).
- Used by: [MessageApplier](../chat/MessageApplier.kt), [ChatEngine](../chat/ChatEngine.kt), app [voice](../../../../../../../../app/src/main/kotlin/com/linkwell/app/voice/_CONTEXT.md)
- Careful: `spoken` returns null for running jobs, photos and my own messages.
### [Heard.kt](./Heard.kt)
- Does: TinyASR's JSON words as text. Used by app `OwnEar`, see [TinyASR](../../../../../../../../_context/tinyasr.md).

Tests of both: [VoiceTextTest](../../../../../../test/kotlin/com/linkwell/core/VoiceTextTest.kt)
