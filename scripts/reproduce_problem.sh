#!/usr/bin/env bash
# Self-contained reproduction of the identified problem.
#
# Problem: Gonthuka ASR cannot produce a transcript matching the short,
# isolated-word audio that Vachik Spanda TTS generates for the app's `speak`
# curriculum items, while a ~1 s punctuated phrase from the same pipeline does.
#
# This script derives every model path from scripts/prepare_models.sh outputs
# (pinned Hugging Face revisions). If those outputs are missing it regenerates
# them first. Override any input with the env vars below to reuse existing
# assets. Requirements: python3 with onnxruntime, transformers, soundfile,
# numpy, plus `hf` and `optimum-cli` on PATH (only needed when regenerating).
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK_DIR="${WORK_DIR:-/tmp/akshara-models}"
OUT_DIR="${OUT_DIR:-$REPO_DIR/app/src/main/assets/models}"
PYTHON_BIN="${PYTHON_BIN:-python3}"

# These are the exact outputs of scripts/prepare_models.sh.
TTS_MODEL_DIR="${TTS_MODEL_DIR:-$OUT_DIR/tts}"
ASR_ONNX="${ASR_ONNX:-$WORK_DIR/asr-int8/model_quantized.onnx}"
ASR_TOKENIZER="${ASR_TOKENIZER:-$WORK_DIR/asr-source}"

if [ ! -f "$TTS_MODEL_DIR/config.json" ] || \
   [ ! -f "$ASR_ONNX" ] || \
   [ ! -f "$ASR_TOKENIZER/vocab.json" ]; then
  echo "Model assets missing; regenerating from pinned Hugging Face revisions..."
  bash "$REPO_DIR/scripts/prepare_models.sh" "$WORK_DIR" "$OUT_DIR"
fi

mkdir -p "$REPO_DIR/evidence"
"$PYTHON_BIN" "$REPO_DIR/scripts/diagnose_speech_loop.py" \
  --tts-model-dir "$TTS_MODEL_DIR" \
  --asr-onnx "$ASR_ONNX" \
  --asr-tokenizer "$ASR_TOKENIZER" \
  --curriculum "$REPO_DIR/app/src/main/assets/curriculum.json" \
  --out-dir /tmp/opencode/speech-loop-diagnosis \
  > "$REPO_DIR/evidence/reproduction.json" || status=$?
status="${status:-0}"

"$PYTHON_BIN" - "$REPO_DIR/evidence/reproduction.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
print("problem_identified (curriculum still broken):", d["problem_identified"])
print("speak_loop_ok (fix verified):", d["speak_loop_ok"])
print("speak items:", len(d["speak_items"]))
print("speak items matching target:", sum(x["asr"]["matches_target"] for x in d["speak_items"]))
print("empty transcripts:", sum(not x["asr"]["transcript"] for x in d["speak_items"]))
print("control target:", d["control_phrase"]["target"])
print("control transcript:", d["control_phrase"]["asr"]["transcript"])
print("control matches target:", d["control_phrase"]["asr"]["matches_target"])
print("control CTC frames:", d["control_phrase"]["asr"]["ctc_frames"])
PY
exit "$status"
