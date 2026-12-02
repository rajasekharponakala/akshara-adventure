# అక్షర అడ్వెంచర్ — Akshara Adventure

An offline, Duolingo-style Telugu learning demo for Android. It uses **both** supplied models entirely on-device:

| Role | Model | Runtime |
|---|---|---|
| Text-to-speech | [`viswamaicoe/vachik-spanda-telugu-callcentre-5M`](https://huggingface.co/viswamaicoe/vachik-spanda-telugu-callcentre-5M) | 4 INT8 ONNX graphs, 16 kHz |
| Speech-to-text | [`swechatelangana/swecha-gonthuka-asr`](https://huggingface.co/swechatelangana/swecha-gonthuka-asr) | wav2vec2 CTC, ARM64 dynamic INT8 ONNX |

No server, no API key, no LLM, no `INTERNET` permission. Both models run through `onnxruntime-android`.

## Game loop

1. **Home** — streak, XP, lesson path.
2. **Listen** — Spanda speaks a Telugu target; learner picks what they heard.
3. **Speak** — learner repeats; Gonthuka transcribes locally; app shows transcript and similarity.
4. **Complete** — XP and streak saved in `SharedPreferences`.

Two lessons are bundled in `app/src/main/assets/curriculum.json`.

## Build

Model assets are **not committed**. CI regenerates them from pinned Hugging Face revisions:

```bash
bash scripts/prepare_models.sh
./gradlew testDebugUnitTest assembleDebug
```

`scripts/prepare_models.sh` downloads the ASR checkpoint, exports it to ONNX with Optimum, quantizes it to ARM64 INT8, and copies the Spanda ONNX/config/tokenizer files into `app/src/main/assets/models/`.

GitHub Actions runs the same steps on every push and uploads `app-debug.apk` as an artifact.

## Speaking targets must be phrase-length

Gonthuka ASR needs roughly ≥1 second / ~50 CTC frames of speech and cannot transcribe the 0.1–0.29 s clips Spanda produces for isolated words. `listen` items therefore use short words, while every ASR-graded `speak` item is a validated phrase (1.05–3.06 s, 52–152 CTC frames, 6/6 close matches at similarity ≥ 0.95 — see `evidence/controlled_experiment.json` and `evidence/phrase_validation.json`). Length alone is not enough: some phrases over 1 s still score below 0.3. `CurriculumTest` fails the build if a `speak` target outside that validated set is added; validate new phrases with `scripts/diagnose_speech_loop.py` first.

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
