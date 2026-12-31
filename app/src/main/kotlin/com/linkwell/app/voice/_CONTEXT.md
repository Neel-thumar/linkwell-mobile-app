# app/voice
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Purpose: Hearing and speaking for voice mode: speech recognition, offline voices and their downloads.
Connects to: [app package](../_CONTEXT.md), [voice mode](../../../../../../../../_context/voice-mode.md), [ui](../ui/_CONTEXT.md), [core/voice](../../../../../../../../core/src/main/kotlin/com/linkwell/core/voice/_CONTEXT.md)
Verified: 2026-12-31

## Files
### [Voices.kt](./Voices.kt)
- Does: the list: `VoicePack` (archive, size, SHA-256) and `Voice` (speaker number, steps). `Voice.id` is saved in the settings: never rename.
### [VoiceFiles.kt](./VoiceFiles.kt)
- Does: download, check, unpack, remove; `state` per pack. A folder with its final name is complete.
### [Speakers.kt](./Speakers.kt)
- Does: `Speaker`; `OfflineSpeaker` (sherpa-onnx + AudioTrack), `PhoneSpeaker` (Android text-to-speech).
- Careful: engine calls only on `engineThread`; `release` too.
### [VoiceOut.kt](./VoiceOut.kt)
- Does: one text at a time with the chosen voice, audio focus, fallback, `level` for the picture. One model in memory; `rest()` frees it.
- Used by: [VoiceModel](../ui/voice/VoiceModel.kt), [VoiceSettingsScreen](../ui/voice/VoiceSettingsScreen.kt), made in [AppContainer](../AppContainer.kt)
### [Ear.kt](./Ear.kt)
- Does: SpeechRecognizer, main thread only; a new recognizer per sentence. When Google's speech service has no microphone permission of its own (error 9 although LinkWell has it), it goes on with the phone's own recognition (`refused`).
- Careful: recording ourselves and passing `EXTRA_AUDIO_SOURCE` does not help then: `RecognitionService` refuses before it listens (tried on Android 17).
### [Turns.kt](./Turns.kt)
- Does: which messages are answers, each read once; `Times` for the line with the delays.
### [Loudness.kt](./Loudness.kt)
- Does: `loudness` 0..1 for the moving circle, `fastCores` for the number of threads. Its own file, because `Speakers.kt` needs Android to load.
### [VoiceIcon.kt](./VoiceIcon.kt)
- Does: switches the second launcher icon (activity-alias, off by default).

Tests: [VoiceTest](../../../../../../test/kotlin/com/linkwell/app/voice/VoiceTest.kt)
