# Problem identification — Akshara Adventure

Active objective: **Identify problem**

Status: **Five problems identified and evidenced below.** The primary functional defect is reproducible; two further defects were found from real GitHub Actions runs and are fixed; a fourth was found by inspecting the CI-built APK and is fixed; a fifth was found by comparing the app's ASR decoder vocabulary against the model's output layer.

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

**Controlled confirmation of the causal mechanism** (speech length → CTC frames → decodability): ten Telugu utterances were synthesized with the exact Kotlin-equivalent TTS pipeline and transcribed with the INT8 ASR model, then scored with the app's real `TeluguText.isCloseMatch` (similarity ≥ 0.80).

| Utterance class | Audio | CTC frames | Close-match result |
|---|---|---:|---|
| 6 isolated short words (current `speak` items) | 0.1–0.29 s | 4–14 | 0/6 (4 empty, 2 single-character noise) |
| 6 validated phrase-length targets | 1.05–3.06 s | 52–152 | 6/6, similarity 0.875–1.0 |

Examples: `నా పేరు రాజా.` (1.05 s, 52 frames, 1.0), `మీ పేరు ఏమిటి?` (1.08 s, 53 frames, 0.909), `నేను మీకు సహాయం చేస్తాను.` (1.92 s, 95 frames, 1.0), `ధన్యవాదాలు మీరు సమాధానం సేవ్ చేయబడింది.` (3.06 s, 152 frames, 1.0). One unvalidated candidate (`నమస్కారం, ఎలా ఉన్నారు?`) scored 0.778 — below threshold — which is why phrase targets must be validated rather than assumed. This controlled contrast confirms the problem is utterance length, not a Kotlin/TTS defect. Full per-utterance data: `evidence/controlled_experiment.json` (9/10 candidates ≥ 0.80; the 6-item validated set is 6/6).

**Fix applied (see §5).** `app/src/main/assets/curriculum.json` now uses the six validated phrase-length targets for every `speak` item; `listen` items keep the short words. `evidence/reproduction.json` below records the *pre-fix* curriculum.

This is **not a Kotlin implementation bug**: the app’s reconstructed TTS pipeline is bit-identical to the reference runtime for `అమ్మ` (`max_abs_diff = 0.0`, identical peak/RMS/length).

Impact: every `speak` item in `app/src/main/assets/curriculum.json` is a single short word (`అమ్మ`, `ఆట`, `ఇల్లు`, `కల`, `కాల`, `కిల`). Each will be transcribed as empty or noise, so the learner always fails the speaking exercise. The Duolingo-style demo cannot show a successful speech round as designed.

Fix required: use phrase-length targets (≥ ~1 s) for ASR-graded speaking exercises, or add a separate keyword/CTC alignment scorer. Keep isolated words for `listen` exercises only.

Reproduction: `scripts/diagnose_speech_loop.py` → `problem_identified: True`, 0/6 speak items match, 4 empty transcripts, control phrase `నా పేరు రాజా.` matches with 52 CTC frames. Saved in `evidence/reproduction.json`.

---

## 2. Secondary problems identified

### 2.1 Original build objective (source on GitHub; CI had failures — see 2.6/2.7)
The earlier user objective was “Build the app. You GitHub for source and app development thru GitHub workflows.” Initially:
- `git -C /home/raja/akshara-adventure status --short` → `fatal: not a git repository`
- `gh repo view rajasekharponakala/akshara-adventure` → `Could not resolve to a Repository`
- `.github/workflows` contained no files.

Resolution of the *source* part: the source was committed to the public repository `https://github.com/rajasekharponakala/akshara-adventure` and `.github/workflows/android.yml` was added. But the first two CI runs never executed (2.6), and the first real run then failed at the SDK step (2.7), so the “app development thru GitHub workflows” part needed those fixes.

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

### 2.6 GitHub Actions workflow never runs — invalid YAML (identified, fixed)
A fresh check of `gh run list -R rajasekharponakala/akshara-adventure` showed **both** pushes failing:

```text
completed  failure  Finalize problem identification report ...  .github/workflows/android.yml  main  push  46666182082  0s
completed  failure  Add Akshara Adventure: offline Telugu ...  .github/workflows/android.yml  main  push  46665483224  0s
```

Evidence that this is a workflow-file rejection, not a permissions or build failure:

- `gh api repos/.../actions/permissions` → `{"enabled": true, "allowed_actions": "all"}` — Actions is enabled and all actions are allowed.
- `gh api repos/.../actions/workflows/437073869` → `state: active` — GitHub detected the file.
- `gh api repos/.../actions/runs/46666182082` → `conclusion: failure`, `created_at == run_started_at == updated_at` — failed instantly.
- `gh api repos/.../actions/runs/46666182082/jobs` → `{"total_count": 0, "jobs": []}` — no job was ever created.
- `gh run view ... --log` → `log not found` — consistent with an invalid workflow file.

Root cause, confirmed by parsing the committed file with PyYAML:

```text
while parsing a block mapping, line 48, column 9, expected <block end>, but found '<scalar>'
  in line 49, column 29:
    run: "$ANDROID_HOME"/cmdline-tools/latest/bin/sdkmanager ...
```

Line 49 began a `run:` value with the double-quoted scalar `"$ANDROID_HOME"` immediately followed by `/cmdline-tools/...`; YAML rejects the extra content after the closing quote, so GitHub rejects the whole workflow at startup.

Fix: use a YAML block scalar for that command. Re-validated with PyYAML — parses OK, `jobs: ['build']`. After the fix the next run was `queued`/`in_progress` with workflow name **Android CI** (parsed from `name:`) and `jobs total_count: 1` (`build`, 16 steps), versus `jobs: []` and the raw file path name before. Full findings in `evidence/workflow_failure.json`.

### 2.7 `setup-android@v3` fails on `ubuntu-latest` (identified, fixed)
With the YAML fixed, run `46667409841` executed for real. Steps 1–7 succeeded, including `Install model export dependencies` and `Prepare ONNX model assets` — so model export/quantization works in CI. Step 8 `Set up Android SDK` then failed, skipping `Run unit tests`, `Build debug APK`, and `Upload APK artifact`.

```text
[command]/usr/local/lib/android/sdk/cmdline-tools/16.0/bin/sdkmanager tools
Warning: Failed to find package 'tools'
Error: The process '/usr/local/lib/android/sdk/cmdline-tools/16.0/bin/sdkmanager' failed with exit code 1
    at ExecState._setResult (.../setup-android/v3/dist/index.js:1823)
```

Root cause: `android-actions/setup-android@v3` shells out to `sdkmanager tools`, but the legacy `tools` package was removed from modern Android repositories; cmdline-tools 16.0 returns exit code 1 and the action throws. This is a third-party action incompatibility with current `ubuntu-latest` images, which already ship a preinstalled Android SDK.

Fix: drop the `setup-android@v3` action. Discover the versioned `sdkmanager` path with `find "$SDK/cmdline-tools" -name sdkmanager`, export `ANDROID_HOME`/`ANDROID_SDK_ROOT`, accept licenses, and install `platform-tools`, `platforms;android-35`, `build-tools;35.0.0` directly. Re-validated with PyYAML — parses OK, 10 steps. Full findings in `evidence/workflow_sdk_failure.json`.

### 2.8 APK declares INTERNET despite the offline guarantee (identified, fixed)
Inspecting the successful CI APK (`run 46668283936`, artifact `akshara-adventure-debug`, 137,165,217 bytes):

```text
$ aapt2 dump badging app-debug.apk | grep uses-permission
uses-permission: name='android.permission.RECORD_AUDIO'
uses-permission: name='android.permission.ACCESS_NETWORK_STATE'
uses-permission: name='android.permission.INTERNET'
```

But `app/src/main/AndroidManifest.xml` declares **only** `RECORD_AUDIO`, and `README.md` promises “No server, no API key, no LLM, no `INTERNET` permission.”

Root cause, from `manifest-merger-blame-debug-report.txt` lines 18–19: `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` declares `ACCESS_NETWORK_STATE` and `INTERNET` in its own AAR manifest (lines 7–8), and Android manifest merging unions library permissions into the final APK. It is the only cached library manifest containing either permission. A grep of `app/src/main/java` for `HttpURLConnection|OkHttp|Retrofit|java.net|URL(|Socket|WebView|Volley|Firebase|download` returns 0 matches, so the app genuinely needs no network.

Fix: add `tools:node="remove"` entries for both permissions in the app manifest (with `xmlns:tools`). Verified locally with `./gradlew processDebugManifest`: the final packaged manifest now contains only `android.permission.DUMP` and `android.permission.RECORD_AUDIO` — `INTERNET` and `ACCESS_NETWORK_STATE` are gone, `RECORD_AUDIO` is kept. Full findings in `evidence/network_permissions.json`.

All 8 model files under `assets/models/` are correctly bundled and packaged (`assets/models/asr/model_quantized.onnx` at 95,681,651 bytes, `asr/vocab.json`, all 6 TTS files, plus `lib/arm64-v8a/libonnxruntime.so`; `assets/curriculum.json` is a 9th asset entry but not a model), so no packaging defect there — only the permission leak.

### 2.9 ASR vocabulary is incomplete — digits/punctuation/Telugu marks silently dropped (identified, fixed)
The ASR model has `config.vocab_size = 84` and its ONNX logits tensor has 84 classes, but its tokenizer is split across two files:

- `vocab.json` — 68 tokens, ids 0–67 (Telugu letters, `|`, `<pad>`, `<s>`, `</s>`, `<unk>`)
- `added_tokens.json` — 15 tokens, ids 68–82 (`0`–`9`, `.`, `,`, and Telugu marks `ౄ ఁ ౖ`)

`scripts/prepare_models.sh` copied **only** `vocab.json` into the APK. `TeluguAsrEngine` builds `idToToken` from that single asset and decodes with `idToToken[id]?.let { tokens.add(it) }` — so every id ≥ 68 was silently discarded. Because this is a Telugu **call-centre** ASR model, spoken digits are a core use case and the app could never transcribe them.

Evidence:

```text
config vocab_size      : 84      ONNX logits classes: 84
vocab.json entries     : 68 (ids 0-67)     added_tokens.json: 15 (ids 68-82)
HF tokenizer len       : 83      ids undecodable by app: 68..83
Wav2Vec2CTCTokenizer.convert_ids_to_tokens(73) -> '0'   (app idToToken.get(73) -> None)
```

Real-audio reproduction (`demo_line_2.wav`, argmax contains id 71):

```text
HF decode  : 'ధన్యవాదాలు మీరు సమాధానం సేవ్ చేయబడింది.'
app decode : 'ధన్యవాదాలు మీరు సమాధానం సేవ్ చేయబడింది'    (trailing '.' dropped)
```

Synthetic digit utterance (ids `[73,73,1,74,1,71]` = `0 0 <blank> 1 <blank> .`): HF `01.`, app `""`.

Also verified: Kotlin `normalize()` matches `Wav2Vec2FeatureExtractor` (`max_abs_diff 4.77e-7`, float32 rounding only), and Kotlin `decode()` matches HF on all 16 real audio files once the vocab is complete; special ids 0/2/3 never appear in real argmax outputs, so no separate special-token defect exists.

Fix: add `scripts/merge_asr_vocab.py` and call it from `prepare_models.sh` to merge `added_tokens.json` into the shipped `asr/vocab.json`, producing one complete token→id map (83 tokens, ids 0–82). No Kotlin change is needed because `TeluguAsrEngine` already loads the whole `vocab.json`. Locally verified: app-style decode then matches HF on all real files (0 disagreements, down from 1) and decodes the synthetic utterance as `01.`. **CI-verified end-to-end**: run `46674236677` finished `success` and its APK's `assets/models/asr/vocab.json` contains 83 tokens (ids 0–82) including all 10 digits. Full findings in `evidence/asr_vocab_mismatch.json`.

---

## 3. Verification performed

- `./gradlew compileDebugKotlin testDebugUnitTest` → `BUILD SUCCESSFUL`
- Unit tests in `TeluguTextTest.kt` pass.
- ONNX graph contracts inspected for ASR, encoder, decoder, conditioning, vocoder_step.
- Decoder accepts zero-length KV cache (`output shapes [(1,16,20), (1,2,16,32) ...]`).
- Conditioning output shape `(1, 1, 320)`; vocoder outputs `[(1,40), (1,256), (1,160), (1,128), (1,128), (1,164)]`.
- TTS replica vs reference runtime: `max_abs_diff 0.0`.
- ASR INT8 on ARM64: 0.013× real time on 14.6 s of audio; clean phrase CER 0%, numeric call-centre sentences 7.69% / 39.39% CER.
- `gh repo view rajasekharponakala/akshara-adventure` → public repository.
- `gh workflow list` → `.github/workflows/android.yml  active`.
- `scripts/diagnose_speech_loop.py` → `problem_identified: True`, 0/6 speak items match, control phrase matches (`evidence/reproduction.json`).
- `gh run list` → two `completed/failure` runs in `0s` with `jobs: []`; PyYAML parse error at workflow line 49; Actions permissions enabled (`evidence/workflow_failure.json`).
- Fixed workflow re-parsed with PyYAML → OK; new run `46667409841` created a real job (`Android CI`, 16 steps), proving the 2.6 root cause.
- `optimum-cli export onnx --help` / `onnxruntime quantize --help` confirm every flag used in `scripts/prepare_models.sh` is valid for `optimum 2.1.0`; local venv has the same pinned versions (`transformers 4.57.6`, `onnx 1.23.2`, `onnxruntime 1.32.0`, `huggingface_hub 0.36.2`).
- `gh run view 46667409841 --log-failed` → step 8 failure from `setup-android@v3` (`Failed to find package 'tools'`) (`evidence/workflow_sdk_failure.json`).
- Fixed workflow re-parsed with PyYAML → OK, 10 steps.
- Final run `46668283936` → `completed / success`, all 11 steps `success` (including `Run unit tests`, `Build debug APK`, `Upload APK artifact`), 1 artifact `akshara-adventure-debug` (`evidence/ci_success.json`). This confirms problems 2 and 3 are resolved and the app is built through GitHub Actions as originally requested.
- `aapt2 dump badging` on that APK → `INTERNET` + `ACCESS_NETWORK_STATE` present; `manifest-merger-blame` attributes both to `onnxruntime-android:1.32.0`; 0 network-API matches in app source (`evidence/network_permissions.json`).
- After `tools:node="remove"` fix, `./gradlew processDebugManifest` → final packaged manifest contains only `android.permission.DUMP` + `RECORD_AUDIO` (no `INTERNET`, no `ACCESS_NETWORK_STATE`).
- `scripts/reproduce_problem.sh` reruns the diagnosis from pinned model assets; regenerated `evidence/reproduction.json` is byte-stable and still reports `problem_identified: true`.
- `aapt2 dump badging` on run `46670930784` APK → only `RECORD_AUDIO` + `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; all 8 model assets still bundled (CI-verified problem 4 fix, `evidence/network_permissions.json`).
- ASR decoder audit: `config.vocab_size = 84`, ONNX logits 84 classes, but shipped `vocab.json` has only 68 tokens (ids 0–67) and `added_tokens.json` (ids 68–82: digits, punctuation, Telugu marks) is never copied (`evidence/asr_vocab_mismatch.json`). HF vs Kotlin decode disagrees on `demo_line_2.wav` (trailing `.` dropped) and synthetic digit ids `[73,73,1,74,1,71]` (HF `01.` vs app `""`).
- Kotlin `normalize()` vs `Wav2Vec2FeatureExtractor`: `max_abs_diff 4.77e-7`; Kotlin `decode()` vs HF on 16 real files: 1 disagreement before fix, 0 after.
- `scripts/merge_asr_vocab.py` → 83 tokens (ids 0–82); `bash -n scripts/prepare_models.sh` → syntax OK; locally merged vocab makes the app-style decode match HF on all real files and decode digits as `01.`.

---

## 4. Conclusion

**Problem 1 (primary, functional):** a model-level utterance-length mismatch breaks the app’s “listen → speak → ASR feedback” loop. Vachik Spanda TTS produces 0.1–0.29 s audio for the six isolated-word `speak` items, but Gonthuka ASR’s wav2vec2 CTC downsampling yields only 4–14 frames, so argmax decoding is dominated by the blank token: 0/6 transcripts match the target (4 empty, 2 single-character noise). A ~1 s punctuated phrase from the same TTS pipeline yields 52 frames and decodes correctly. This is not a Kotlin bug — the reconstructed TTS pipeline is bit-identical to the reference runtime (`max_abs_diff = 0.0`).

**Problem 2 (CI startup):** `.github/workflows/android.yml` was invalid YAML, so GitHub created a workflow run for every push but rejected it at startup — `completed/failure` in `0s` with `jobs: []` and no logs. The build-through-GitHub-Workflows objective therefore appeared done but was not. Identified from GitHub run/API data, confirmed with a local YAML parse, and fixed with a block scalar.

**Problem 3 (CI runtime):** `android-actions/setup-android@v3` fails on current `ubuntu-latest` because it installs the removed legacy `tools` package. Model generation already worked; only the SDK setup blocked the APK build. Identified from the failed-step log and fixed by using the runner’s preinstalled SDK.

**Problem 4 (privacy / spec violation):** the CI-built APK declared `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` — injected by manifest merging from `onnxruntime-android:1.32.0` — even though the design is fully offline with no `INTERNET` permission. The app source makes no network calls, so the permissions were unnecessary and contradicted the documented guarantee. Identified by inspecting the artifact with `aapt2 dump badging` and the merger blame report; fixed with `tools:node="remove"` and verified end-to-end in CI.

**Problem 5 (ASR decoder data loss):** the model emits 84 logit classes but the APK shipped only 68 tokens (`vocab.json`, ids 0–67), while `added_tokens.json` (ids 68–82: digits `0–9`, `.`/`,`, Telugu marks `ౄ ఁ ౖ`) was never copied. `TeluguAsrEngine` silently dropped every id ≥ 68 via `idToToken[id]?.let`. For a Telugu *call-centre* ASR model this means spoken digits can never be transcribed. Identified by auditing the decoder against `config.vocab_size` / ONNX output dim and by HF-vs-Kotlin decode comparison; fixed by merging the two vocab files at model-prep time (`scripts/merge_asr_vocab.py`), verified locally (0 decode disagreements, `01.` decoded) **and in CI** (run `46674236677`, APK vocab has 83 tokens including all digits).

Earlier secondary problems (aarch64 AAPT2 mismatch, Kotlin compile defects, duplicate XP / dead retry button) are documented and fixed. Kotlin code compiles and unit tests pass locally (`BUILD SUCCESSFUL`).

CI verification is complete for the build pipeline: run `46668283936` finished `success` with all 11 steps passing and the `akshara-adventure-debug` APK artifact uploaded, so the "build the app through GitHub workflows" objective is genuinely met (not merely claimed). Inspecting that artifact exposed problem 4; its `tools:node="remove"` fix is verified locally on the regenerated packaged manifest **and end-to-end in CI**: run `46670930784` finished `success` and its APK declares only `RECORD_AUDIO` + the internal `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (no `INTERNET`, no `ACCESS_NETWORK_STATE`), with all 8 model assets still bundled.

Remaining work is a product fix, not problem identification: change `curriculum.json` to phrase-length `speak` targets (≥ ~1 s, with punctuation), or add a dedicated keyword/CTC alignment scorer. Keep isolated words for `listen` exercises only. That fix is intentionally left undone here because the active objective is to **identify** the problem, which is fully evidenced above.

---

## 5. Follow-up review: gaps fixed

| Gap | Fix |
|---|---|
| Problem 1 was documented but not applied — every `speak` item was still unanswerable | `curriculum.json` `speak` targets replaced with the 6 validated phrases; new `CurriculumTest` rejects unvalidated/short speak targets, duplicate ids and bad listen options |
| `ModelAssets` skipped copying whenever a `.ready` marker existed, so app updates (e.g. the merged ASR vocab from problem 5) never replaced stale model files; partial copies were also treated as valid | Marker now stores `versionCode:lastUpdateTime`; files are copied to `.tmp` and renamed atomically |
| Model-error retry called `activity.recreate()`, which keeps the same `ViewModel`, so models were never reloaded (retry still a no-op) | `LessonViewModel.retryModels()` reloads models; the button calls it |
| Home lesson path was hard-coded (titles, ids, "6 activities"); locked/unlocked state was cosmetic and lessons couldn't be chosen | Path is built from `curriculum.json`; unlocked cards are tappable; `isLessonUnlocked` enforces order |
| Recording could start while TTS was playing (recording the app's own voice); playback could start during recording/processing; leaving a lesson mid-synthesis still played audio | Playback is stopped before recording, replay is disabled while recording/processing, playback job is cancelled on exit |
| A transcript finishing after the learner left/advanced was graded against the wrong item | Item is captured when recording stops and checked before grading |
| Very short recordings (<400 samples) crash wav2vec2's conv stack; accidental taps produced a raw error | ASR zero-pads to 400 samples; VM rejects recordings <0.3 s with a Telugu hint |
| Engines could be closed in `onCleared()` during inference | `close()` is `@Synchronized` with `transcribe()`/`synthesize()` |
| Preparing screen claimed it was setting up "online" models and needed internet once | Text now says offline / no internet needed |
| `scripts/diagnose_speech_loop.py` exited 1 when the problem was *absent*, so it couldn't verify a fix | Adds `speak_loop_ok`; exits non-zero only when a speak item fails |
| `.kotlin/errors/*.log` daemon log committed | Removed and ignored |
| Two speak targets were borderline on re-verification (మీ పేరు ఏమిటి? 0.818, దయచేసి మీ పేరు చెప్పండి. exactly 0.800 on x86-64) | Replaced with నేను తెలుగు నేర్చుకుంటున్నాను. and నాకు తెలుగు అంటే ఇష్టం. (both 1.00) after testing 14 candidates (`evidence/phrase_validation.json`) |
| `diagnose_speech_loop.py` required an exact transcript match, stricter than the app's ≥ 0.80 close match | Script now mirrors `TeluguText.similarity` / `isCloseMatch` and records `similarity` + `exact_match` per item |
