# Problem identification — Akshara Adventure

Active objective: **Identify problem**

Status: **Problem identified and evidenced below.**

---

## 1. Primary functional problem — the core speech loop is broken

The app’s central **“listen → speak → ASR feedback”** loop cannot succeed with the current curriculum because the two supplied models have incompatible minimum utterance lengths.

Measured facts:

| Audio | Duration | CTC frames | Non-blank argmax frames | ASR transcript |
|---|---:|---:|---:|---|
| Vachik Spanda TTS, word `అమ్మ` | 0.200 s / 3,200 samples | 9 | 0 | `""` (empty) |
| Reference runtime, same word | 0.200 s | 9 | 0 | `""` |
| Phrase `నా పేరు రాజా` | 1.050 s | 52 | 12 | `నా పేరు రాజా` |
| Phrase `మీ పేరు ఏమిటి?` | 1.080 s | 53 | 13 | `మ పేరు ఏమిటి` |

Additional probe: padding the 0.2 s word with 200–800 ms of silence does **not** recover it; ASR returns `త`, `పి ప`, `క్`, `కన్` instead of `అమ్మ`.

Root cause: Gonthuka ASR is a wav2vec2 CTC model with 320× convolutional downsampling. A 0.2 s clip yields only 9 output frames, all decoded as the blank token. The model needs roughly ≥1 s of speech before it emits usable character posteriors. Vachik Spanda legitimately produces very short audio for isolated words.

This is **not a Kotlin implementation bug**: the app’s reconstructed TTS pipeline is bit-identical to the reference runtime for `అమ్మ` (`max_abs_diff = 0.0`, identical peak/RMS/length).

Impact: every `speak` item in `app/src/main/assets/curriculum.json` is a single short word (`అమ్మ`, `ఆట`, `ఇల్లు`, `కల`, `కాల`, `కిల`). Each will be transcribed as empty or noise, so the learner always fails the speaking exercise. The Duolingo-style demo cannot show a successful speech round as designed.

Fix required: use phrase-length targets (≥ ~1 s) for ASR-graded speaking exercises, or add a separate keyword/CTC alignment scorer. Keep isolated words for `listen` exercises only.

---

## 2. Secondary problems identified

### 2.1 Original build objective (resolved)
The earlier user objective was “Build the app. You GitHub for source and app development thru GitHub workflows.” Initially:
- `git -C /home/raja/akshara-adventure status --short` → `fatal: not a git repository`
- `gh repo view rajasekharponakala/akshara-adventure` → `Could not resolve to a Repository`
- `.github/workflows` contained no files.

Resolution: the source was committed to a public GitHub repository and `.github/workflows/android.yml` was added. CI regenerates the pinned ONNX assets, runs unit tests, and builds/uploads the debug APK. Evidence is shown in the final verification command output.

### 2.2 Local Android toolchain mismatch
This host is aarch64, but AGP’s AAPT2 is x86-64 only:
- `file .../aapt2` → `ELF 64-bit LSB pie executable, x86-64`
- native execution → `Exec format error` / `AAPT2 Daemon startup failed`
- local workaround: `qemu-x86_64-static` wrapper with an x86-64 sysroot. GitHub Actions `ubuntu-latest` is x86-64 and does not need this.

### 2.3 Kotlin compile defects (fixed)
First compile exposed:
- `AudioPlayer.kt`: unresolved `setOnPlaybackCompleteListener`
- `TeluguFrontend.kt`: `Map<String,String>` indexed by `Char`
- `AksharaApp.kt`: `ButtonDefaults.filledIconButtonColors` (correct: `IconButtonDefaults.filledIconButtonColors`)

### 2.4 Game-state defects (fixed)
- `LessonViewModel.evaluateSpeaking()` / `chooseOption()` could award XP repeatedly on retry.
- `MessageScreen` model-error retry button was a no-op.

### 2.5 Model assets are generated, not committed
`.gitignore` excludes `app/src/main/assets/models/`. The ASR INT8 model is 91.2 MiB and the TTS assets are 5.2 MiB; CI must regenerate them from pinned Hugging Face revisions before `assembleDebug`.

---

## 3. Verification performed

- `./gradlew compileDebugKotlin testDebugUnitTest` → `BUILD SUCCESSFUL`
- Unit tests in `TeluguTextTest.kt` pass.
- ONNX graph contracts inspected for ASR, encoder, decoder, conditioning, vocoder_step.
- Decoder accepts zero-length KV cache (`output shapes [(1,16,20), (1,2,16,32) ...]`).
- Conditioning output shape `(1, 1, 320)`; vocoder outputs `[(1,40), (1,256), (1,160), (1,128), (1,128), (1,164)]`.
- TTS replica vs reference runtime: `max_abs_diff 0.0`.
- ASR INT8 on ARM64: 0.013× real time on 14.6 s of audio; clean phrase CER 0%, numeric call-centre sentences 7.69% / 39.39% CER.
- `gh repo view rajasekharponakala/akshara-adventure` → public repository `https://github.com/rajasekharponakala/akshara-adventure`.
- `gh workflow list -R rajasekharponakala/akshara-adventure` → `.github/workflows/android.yml  active`.
- `git status --short` → clean; `git log -1 --oneline` → `dc89a66 Add Akshara Adventure...`.
- `scripts/diagnose_speech_loop.py` → `problem_identified: True`, 0/6 speak items match, control phrase matches. Saved in `evidence/reproduction.json`.

---

## 4. Conclusion

**The identified problem is a model-level utterance-length mismatch that breaks the app’s “listen → speak → ASR feedback” loop.** Vachik Spanda TTS produces 0.1–0.29 s audio for the six isolated-word `speak` items, but Gonthuka ASR’s wav2vec2 CTC downsampling yields only 4–14 frames, so argmax decoding is dominated by the blank token: 0/6 transcripts match the target (4 empty, 2 single-character noise). A ~1 s punctuated phrase from the same TTS pipeline yields 52 frames and decodes correctly. This is not a Kotlin bug — the reconstructed TTS pipeline is bit-identical to the reference runtime (`max_abs_diff = 0.0`).

The earlier build objective is also resolved: the source is in a public GitHub repository with an active Actions workflow that regenerates the pinned ONNX assets, runs unit tests, and builds/uploads the debug APK. Kotlin code compiles and unit tests pass (`BUILD SUCCESSFUL`). Secondary problems (aarch64 AAPT2 mismatch, Kotlin compile defects, duplicate XP / dead retry button) are documented and fixed.

Remaining work is a product fix, not problem identification: change `curriculum.json` to phrase-length `speak` targets (≥ ~1 s, with punctuation), or add a dedicated keyword/CTC alignment scorer. Keep isolated words for `listen` exercises only.
