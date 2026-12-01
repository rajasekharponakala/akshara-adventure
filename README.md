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

## Known problem

The current `speak` curriculum uses isolated short words. Gonthuka ASR needs roughly ≥1 second / ~50 CTC frames and cannot transcribe 0.1–0.29 s clips. Production lessons should use phrase-length speaking targets.

Reproduce the finding from a clean clone (regenerates pinned models if needed):

```bash
bash scripts/reproduce_problem.sh
```

This writes `evidence/reproduction.json` (`problem_identified: true`, 0/6 speak items match). Full analysis in [`PROBLEM.md`](PROBLEM.md), reproduction logic in `scripts/diagnose_speech_loop.py`, and CI/CI-fix evidence in `evidence/workflow_failure.json`, `evidence/workflow_sdk_failure.json`, `evidence/ci_success.json`.

## Licenses

- Spanda 5M: CC-BY-4.0 — VISWAM.AI / IIIT Hyderabad / Swecha.
- Gonthuka ASR: AGPL-3.0 — Swecha Telangana.
- ONNX Runtime: MIT.

Attribution details: [`NOTICE.md`](NOTICE.md).
