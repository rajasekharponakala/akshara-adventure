# అక్షర అడ్వెంచర్ — Akshara Adventure

An offline, Duolingo-style Telugu learning demo for Android. It uses **both** supplied models entirely on-device:

| Role | Model | Runtime |
|---|---|---|
| Text-to-speech | [`viswamaicoe/vachik-spanda-telugu-callcentre-5M`](https://huggingface.co/viswamaicoe/vachik-spanda-telugu-callcentre-5M) | 4 INT8 ONNX graphs, 16 kHz |
| Speech-to-text | [`swechatelangana/swecha-gonthuka-asr`](https://huggingface.co/swechatelangana/swecha-gonthuka-asr) | wav2vec2 CTC, ARM64 dynamic INT8 ONNX |

No server, no API key, no LLM, no `INTERNET` permission. Both models run through `onnxruntime-android`.

## Game loop

1. **Home** — streak, XP, a lesson path built from `curriculum.json` (lessons unlock in order; finished ones can be replayed), and a practice card.
2. **Listen** — Spanda speaks a Telugu word automatically; the learner picks it from shuffled options. After two misses the answer and meaning are revealed.
3. **Speak** — the learner repeats a phrase; Gonthuka transcribes it locally and shows the transcript and a match meter (80% needed). The microphone is requested only here, with a settings shortcut if it was permanently denied.
4. **Complete** — XP, first-try accuracy and streak saved in `SharedPreferences`.
5. **Practice sets** — after finishing a lesson, an 8-item mixed review of listen and speak items from completed lessons; practice also keeps the streak alive.

Six lessons (36 activities) are bundled in `app/src/main/assets/curriculum.json`: first vowels, vowel signs, family, food & colours, daily routine, and everyday conversation.

## Build

Model assets are **not committed**. CI regenerates them from pinned Hugging Face revisions:

```bash
bash scripts/prepare_models.sh
./gradlew testDebugUnitTest assembleDebug
```

`scripts/prepare_models.sh` downloads the ASR checkpoint, exports it to ONNX with Optimum, quantizes it to ARM64 INT8, and copies the Spanda ONNX/config/tokenizer files into `app/src/main/assets/models/`.

GitHub Actions runs the same steps on every push and uploads `app-debug.apk` as an artifact.

## Sound effects

Four short UI sounds in `app/src/main/res/raw/` (76 KB total), generated procedurally by `scripts/generate_sounds.py` (original, deterministic, no third-party audio): a soft tap for navigation buttons, a rising chime for a correct answer, a gentle falling tone for a wrong one, and a fanfare when a lesson or practice set is finished. They play through `SoundPool` on media volume, kept quieter than the Telugu voice, and can be switched off with the speaker icon on the home screen (remembered). The microphone button is deliberately silent so no effect ends up in the recording sent to the ASR model.

## Audio quality check

```bash
python3 scripts/audio_quality_check.py --asr-onnx <asr-int8/model_quantized.onnx> --asr-tokenizer <asr-source>
```

Synthesises every curriculum target with the Kotlin-equivalent TTS and checks that no clip ends cut off, then runs the `speak` phrases through simulated recording conditions (silence, quiet mic, noise, clipping, room echo, phone band, lost first syllable) and grades them exactly like the app. Results: [`evidence/audio_quality.json`](evidence/audio_quality.json).

What it found and what the app now does:

- **TTS cut off:** Spanda treats unpunctuated text as unfinished, so every listen word (18/36 clips) ended mid-vowel at full volume. The engine now adds a full stop (0/36 cut off). Separately, `AudioPlayer` slept for the clip length and then flushed, cutting the tail by the device's output latency; it now pads 120 ms / 200 ms of silence, fades the last 15 ms and waits for the playback head. Slowing speech was tested and rejected: 1.25x durations drop ASR intelligibility from 18/18 to 15/18.
- **ASR scoring:** the model writes spoken variants (ఉంది → వుంది, aspiration, ళ/ల, stray digits). `TeluguText.matchScore` folds these before comparing; vowel length and voicing are still graded, and no transcript ever scores above 0.63 against a wrong phrase.
- **Quiet recordings** (loudest speech below −42 dBFS, where recognition collapses) are not graded; the learner is asked to speak closer. A live level meter shows while recording, and a haptic tick marks when capture has actually started (losing the first 150 ms drops 18/18 to ~11/18).
- Trimming silence before ASR was tested and rejected: it hurts noisy recordings (16/18 → 2/18).

## Screenshot tests

Every screen (home, listen, speak, mic-denied, exit dialog, completion, practice, loading and error states) is rendered on the JVM with Robolectric + [Roborazzi](https://github.com/takahirom/roborazzi) — no emulator or models needed — and stored as reference PNGs in [`app/src/test/screenshots/`](app/src/test/screenshots). The same tests also tap a few buttons to check they reach the right action.

```bash
./gradlew recordRoborazziDebug   # write/refresh the reference images after an intended UI change
./gradlew verifyRoborazziDebug   # fail if any screen changed (CI runs this)
```

CI uploads the screenshots (and diff images on failure) as the `akshara-adventure-screenshots` artifact.

## Speaking targets must be phrase-length

Gonthuka ASR needs roughly ≥1 second / ~50 CTC frames of speech and cannot transcribe the 0.1–0.29 s clips Spanda produces for isolated words. `listen` items therefore use short words, while every ASR-graded `speak` item is a validated phrase (1.05–3.06 s, 52–152 CTC frames, 18/18 close matches at similarity ≥ 0.95 — see `evidence/controlled_experiment.json` and `evidence/phrase_validation.json`). Length alone is not enough: some phrases over 1 s still score below 0.3. `CurriculumTest` fails the build if a `speak` target outside that validated set is added; validate new phrases with `scripts/diagnose_speech_loop.py` first.

Rerun the end-to-end speech-loop check (regenerates pinned models if needed):

```bash
bash scripts/reproduce_problem.sh
```

It writes `evidence/reproduction.json` and exits non-zero if any `speak` item fails to round-trip through TTS → ASR. Background analysis is in [`PROBLEM.md`](PROBLEM.md).

## Licenses

- Spanda 5M: CC-BY-4.0 — VISWAM.AI / IIIT Hyderabad / Swecha.
- Gonthuka ASR: AGPL-3.0 — Swecha Telangana.
- ONNX Runtime: MIT.

Attribution details: [`NOTICE.md`](NOTICE.md).
