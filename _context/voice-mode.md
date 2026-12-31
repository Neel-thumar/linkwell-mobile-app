# Voice mode
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Talk to one chat (usually the owner's PC agent) and hear its answers in a natural voice made on the phone. A full-screen page inside LinkWell with its own optional icon "LinkWell Voice". It only sends and reads ordinary chat messages.
Verified: 2026-12-31 (code, JVM tests and the owner's phone; status below)

## How it works
1. Open: chat ⋮ > Voice mode, or the icon (activity-alias `.VoiceLauncher` → [MainActivity](../app/src/main/kotlin/com/linkwell/app/MainActivity.kt) → `AppContainer.pendingVoice` → `VoiceKey`). The chat is remembered in `AppPrefs.voiceChat`; without one the page asks.
2. [Ear](../app/src/main/kotlin/com/linkwell/app/voice/Ear.kt): Android's SpeechRecognizer, English of the phone's country, live words. By default with the phone's own recognition (Android 13+ segmented session, so a pause loses nothing); the switch "Understand me on this phone only" off uses Google's service. Hold the circle and let go to send, or tap: then silence ends it.
3. [VoiceModel](../app/src/main/kotlin/com/linkwell/app/ui/voice/VoiceModel.kt) sends with `ChatEngine.send(spoken = true)`, waits, and gives new messages to [VoiceOut](../app/src/main/kotlin/com/linkwell/app/voice/VoiceOut.kt).
4. What is read: `say`, else the tidied start of the text ([VoiceText](../core/src/main/kotlin/com/linkwell/core/voice/VoiceText.kt)); which messages: [Turns](../app/src/main/kotlin/com/linkwell/app/voice/Turns.kt).
5. [OfflineSpeaker](../app/src/main/kotlin/com/linkwell/app/voice/Speakers.kt) makes sentence by sentence with sherpa-onnx; the next one is made while one plays. Missing or broken voice: Android's own text-to-speech.

## Looks
- Five looks, `VoiceLook` ([VoiceLook.kt](../app/src/main/kotlin/com/linkwell/app/ui/theme/VoiceLook.kt): colours) and one `Scene` each ([VoiceScenes.kt](../app/src/main/kotlin/com/linkwell/app/ui/voice/VoiceScenes.kt): moving picture): Galaxy (default), Aurora, Ocean, Lava, Ink. `Pulse` gives time, voice and state, read only while drawing. Reduced motion: stands still.
- Chosen in the voice settings, not on the page (owner, 2026-12-31). The rest of LinkWell keeps its colours.
- About 62 frames per second on the owner's phone in all five; Ink costs most (16 hairs, 120 steps).
- Chats page: [VoiceButton](../app/src/main/kotlin/com/linkwell/app/ui/voice/VoiceButton.kt) across from New chat (switch `voiceButton`). It and the icon open `AppPrefs.voiceHome` ("Chat to open"), else the last chat.

## Wire format
Envelope fields of kind `msg`: `via: "voice"` (phone) and `say` (computer); `say` also in a card's `d`. Old apps ignore both. Stored in `messages.raw` of a TEXT row as `{"via","say"}`, so no database change. An edit drops `say`. For the other side: [instructions](./voice-for-agents.md).

## Voices ([Voices.kt](../app/src/main/kotlin/com/linkwell/app/voice/Voices.kt))
Time to make a sentence of about 2 s of sound on the owner's phone (CPH2753, MT6835, 2 threads, debug build, 2026-12-31). Loading (2.5 to 5 s) happens when the page opens.
| Voice | Download | Time | Licence |
|---|---|---|---|
| Piper Kristin, John | 67 MB each | 0.5 to 0.9 s (John: 0.9 s with 4 threads) | public domain |
| Supertonic 3, 2 steps | 129 MB | 1.3 s | OpenRAIL |
| Supertonic 3, 5 steps | same | 2.6 s, slower than it speaks | OpenRAIL |
- Threads: only the fast cores (`fastCores`); 4 threads on this phone were up to 60 % slower.
- Unpacking takes 1 to 3 minutes (bzip2), four at once.
- 2026-12-31 The owner keeps Kristin, John, quick Supertonic and one more; Supertonic woman with better sound was taken, because it needs no download of its own.
- Tried and left out: Kokoro Heart and Michael (132 MB, 5.8 s for 1.5 s of sound), Piper hfc_female and ryan (non-commercial), ryan and ljspeech "high" (slow), Pocket TTS (4 s), Kitten mini (6.8 s), Microsoft's online voices (unofficial, sends the text out, one failed).
- Downloaded by [VoiceFiles](../app/src/main/kotlin/com/linkwell/app/voice/VoiceFiles.kt) from sherpa-onnx's GitHub release, checked with SHA-256, unpacked to `files/voices/<pack>`.

## Why it is this way
- A mode, not a second app: pairing, keys, live connection and push exist here.
- Fields, not "/v" in the text: the text stays clean and nothing can look like a command.
- Buttons on cards are not reachable by voice: a misheard word must not confirm anything.

## Careful
- sherpa-onnx stays at 1.13.8: 2.0.4 has no espeak and cannot run the Piper and Kitten packages.
- The engine (`app/libs/`, git-ignored) comes from [fetch_voice_engine.sh](../tools/fetch_voice_engine.sh); the build says so when it is missing. Only for arm64-v8a and x86_64.
- The engine is used from one thread only, and making a sentence cannot be stopped: the sound stops at once, the next text waits.
- Google's speech service can lack its own microphone permission (the owner's phone): it then refuses every app with error 9. `Ear` goes on with the phone's own recognition. Recording ourselves and passing `EXTRA_AUDIO_SOURCE` does not help.
- The recognizer forgets the last words when stopped right behind them (0.6 s wait), and gives each part after a pause only once (`kept`).
- `<queries>` in the manifest is needed, or Android 11+ hides the speech services.

## Status
Tried on the owner's phone 2026-12-31 with the laptop as speaker and a stand-in agent. Passed: hold and tap, pauses, hands-free with a second question and no echo, 8 s silence limit, stop, HOME and screen off silence it, `say`, text without `say`, a card that changes, old messages stay silent, second icon cold and warm, switching when Google's service refuses. Ten voices with English, Indian, Scottish, Irish, American accents: 81 of 88 words right.
- Final code, 2026-12-31 morning, also passed: no connection (hub stopped: the words stay, "This wasn't sent", then "Tap to try again" in the chat sends it), a LinkWell call while speaking and while listening (voice and microphone stop at once, nothing starts again after declining), removing a voice and downloading it again, first word caught 7 of 7 when speaking 0.3 to 1.4 s after pressing.
- Switching to another voice: 4 to 6 s of loading before the first sound (the row says "Playing a sample" meanwhile), then under 1 s.
- Once the first word was missing: the first question after a fresh start with "Understand me on this phone only" off, where Google's service is tried and refuses first. Not seen again (1 try off, 2 on).
- Not tried: TalkBack, the real PC agent, a real person speaking, a call over the mobile network.
- Remove deletes a whole pack: the question says so for Supertonic (three voices).
- eSpeak NG inside the engine is GPL 3.0. The app names it on the App version page; its source is public, but the repo has no licence file yet: the owner decides.
- Branch `tinyasr`: listening in English, Hindi and Gujarati without Android's recognition, see [TinyASR](./tinyasr.md).
- Not built: wake word, listening with the screen off, other languages, voices for the terminal or AI rooms.

## Related
- [TinyASR](./tinyasr.md), [message protocol](./message-protocol.md), [agent cards](./agent-cards.md), [device control](./device-control-protocol.md), [core/voice](../core/src/main/kotlin/com/linkwell/core/voice/_CONTEXT.md), [app/voice](../app/src/main/kotlin/com/linkwell/app/voice/_CONTEXT.md), [ui](../app/src/main/kotlin/com/linkwell/app/ui/_CONTEXT.md)
