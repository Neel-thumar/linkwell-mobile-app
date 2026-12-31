# TinyASR: LinkWell listens by itself
> Context note. Follows the Context Notes Protocol: read `AGENTS.md` in the project root before editing this file or the code it describes.

Summary: Speech to text by [TinyASR](https://github.com/dkaraush/tinyasr) (Telegram, Apache-2.0, 2026-12-29) as a choice in [voice mode](./voice-mode.md): English, Hindi, Gujarati or all three, without Google's speech service and without internet. On branch `tinyasr`, not released.
Verified: 2026-12-31 (code, laptop and the owner's phone)

## How it works
1. [Hearing](../app/src/main/kotlin/com/linkwell/app/voice/Hearing.kt): the choices and their files (Hugging Face, fixed revision, SHA-256). [EarFiles](../app/src/main/kotlin/com/linkwell/app/voice/EarFiles.kt) downloads and unpacks them to `files/hearing`, shared between the choices.
2. [VoiceModel](../app/src/main/kotlin/com/linkwell/app/ui/voice/VoiceModel.kt) uses [OwnEar](../app/src/main/kotlin/com/linkwell/app/voice/OwnEar.kt) when such a choice is set and its files are there, else [Ear](../app/src/main/kotlin/com/linkwell/app/voice/Ear.kt) (Android).
3. OwnEar records 16 kHz itself and feeds TinyASR's file mode every 100 ms: it gives a sentence when it ended, and the rest on `finish`. Words shown meanwhile come from an extra pass over the open sentence, only as often as the phone can afford.
4. After a tap 1.3 s without speech end the sentence; after letting go 0.3 s more are recorded.
5. "All three": `tinylid` picks English after 3 s, Hindi and Gujarati only at the end of the sentence (or after 15 s), so these two show no words meanwhile.
6. The sound is made up to 5 times louder, by the loudest sound of the turn so far (`LOUD`): this phone records with peaks of 0.1 to 0.2 only.
7. Kotlin reaches it through [TinyAsr](../app/src/main/kotlin/com/linkwell/app/voice/TinyAsr.kt) and [tinyasr_jni.c](../app/src/main/cpp/tinyasr_jni.c), built by [build_tinyasr.sh](../tools/build_tinyasr.sh) into `app/libs/jni` (git-ignored, about 1 MB per CPU type). Not built: the choice is not shown.
8. Hindi and Gujarati answers are read by the phone's own voice ([VoiceOut](../app/src/main/kotlin/com/linkwell/app/voice/VoiceOut.kt)): the offline voices speak English only.

## Measured (laptop i5-6200U, 2 threads, 2026-12-31)
| Test | Wrong words |
|---|---|
| English, real people (FLEURS, 40 clips) | 6.4 % |
| Hindi, the same | 11.0 % |
| Gujarati, the same | 19.0 % |
| 10 short requests, 9 made-up voices with accents (the phone's own got 8 % of them wrong, played through the air) | 4.5 % |
| 30 requests with technical words (git, npm, Postgres, VS Code) | 17 % |
| Both again with people talking behind (10 dB) | 9.1 % and 20 % |
- Work: 15 to 20 times faster than real time; about 75 MB of memory per language.
- Language found: 116 of 120 clips of about 10 s (English 40, Hindi 39, Gujarati 37 of 40); in 2.5 s clips English 40, Hindi 35, Gujarati 26 of 40.

## Beside the phone's own recognition (CPH2753, 2026-12-31, laptop speaker to phone microphone, same clips for both)
| Test | TinyASR | Phone's own |
|---|---|---|
| English, real people, 14 clips, 216 words | 11.6 % wrong | 15.7 % |
| 10 everyday requests, made-up voices | 8.0 % | 8.0 % |
| 18 requests with technical words | 19.0 % | 28.8 % |
| Time to understand after the end | 0.5 s (0.7 s long clips) | 0.7 to 0.8 s |
| Hindi, real people, 8 clips | 9.6 %, 0.9 s | not offered by the app |
| Gujarati, real people, 8 clips | 12.3 %, 1.3 s | not offered by the app |
- Small samples, and the speaker blurs the sound: the same requests given as files had 4.5 % and 17 % wrong. A real person has not tried it yet.
- The loudness was tuned on the 28 requests; the real-people clips were not used for tuning.
- Speed on the phone: 15 times faster than real time (English), 9 to 12 times (Hindi).

## Why it is this way
- File mode, not TinyASR's live mode: live needed 8 to 10 times the work (1.5 to 2 times real time on the laptop) and got more words wrong.
- The English pack `en-ru-uk`: `en-es-it-pt` made more mistakes with technical words (22 %).
- No list of special words (`set_context`): it changed 17.3 % to 16.5 % only.

## Careful
- TinyASR drops all but the newest piece while it waits for speech, and the start of the first word with it ("Remind" became "Mind"). `build_tinyasr.sh` patches `src/file.rs` to keep 0.48 s; without it 33 % instead of 19 % of the technical words were wrong.
- The library must be linked with `-lm` and `--no-undefined`: without, it built fine but did not load on a phone, and the choice was just missing.
- `push` before `finish`: TinyASR ignores sound after `finish`.
- Deciding the language after 3 s swapped Hindi and Gujarati in 9 of 16 clips; at the end 2 of 16.
- `git ls-tree -l` or a full clone of TinyASR downloads all models (1.3 GB): the build script takes the code only.
- The emulator does not fit into the laptop's memory beside the editor and browsers: the bridge was tested from Java on the laptop instead.
- The models were made with Hugging Face's files; the packed Hindi and language files on GitHub have another SHA-256 but the same content.

## Status
- Passed on the phone: download (language files), hold, tap with a pause, hands-free with a second question, all three languages with a spoken answer, a call while listening.
- Not tried: a real person's voice, downloading the big language files on the phone (copied over USB), TalkBack.
- Next: the owner decides on a release.
- That folder (about 5 GB: Rust, NDK, models, test clips) can be deleted afterwards; the build script needs Rust and an NDK again.

## Related
- [voice mode](./voice-mode.md), [app/voice](../app/src/main/kotlin/com/linkwell/app/voice/_CONTEXT.md), [core/voice](../core/src/main/kotlin/com/linkwell/core/voice/_CONTEXT.md), [tools](../tools/_CONTEXT.md)
