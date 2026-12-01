#!/usr/bin/env bash
# Regenerate the ONNX model assets from pinned Hugging Face revisions.
# Used by GitHub Actions before the Gradle build; assets are intentionally gitignored.
set -euo pipefail

ASR_ID="swechatelangana/swecha-gonthuka-asr"
ASR_REV="72dd62ff8ce62a053acbf9ba236a1c53dd2ba875"
TTS_ID="viswamaicoe/vachik-spanda-telugu-callcentre-5M"
TTS_REV="58cda47c151bade855a8d9ddf83fd4eb0d293ab3"

WORK_DIR="${1:-/tmp/akshara-models}"
OUT_DIR="${2:-app/src/main/assets/models}"
HF_BIN="${HF_BIN:-hf}"
OPTIMUM_BIN="${OPTIMUM_BIN:-optimum-cli}"

mkdir -p "$WORK_DIR" "$OUT_DIR/asr" "$OUT_DIR/tts"

"$HF_BIN" download "$ASR_ID" --revision "$ASR_REV" --local-dir "$WORK_DIR/asr-source"
"$OPTIMUM_BIN" export onnx \
  --model "$WORK_DIR/asr-source" \
  --task automatic-speech-recognition \
  --opset 17 \
  --atol 1e-4 \
  "$WORK_DIR/asr-fp32"
"$OPTIMUM_BIN" onnxruntime quantize \
  --onnx_model "$WORK_DIR/asr-fp32" \
  --arm64 \
  --per_channel \
  --output "$WORK_DIR/asr-int8"

cp "$WORK_DIR/asr-int8/model_quantized.onnx" "$OUT_DIR/asr/model_quantized.onnx"

# The model has 84 output classes but its tokenizer is split across vocab.json
# (ids 0-67) and added_tokens.json (ids 68-82: digits, punctuation, Telugu
# marks). The app loads one vocab.json, so merge them into a single complete
# token->id map; otherwise every id >= 68 is silently dropped by the decoder.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
python3 "$SCRIPT_DIR/merge_asr_vocab.py" \
  "$WORK_DIR/asr-source/vocab.json" \
  "$WORK_DIR/asr-source/added_tokens.json" \
  "$OUT_DIR/asr/vocab.json"

"$HF_BIN" download "$TTS_ID" --revision "$TTS_REV" --local-dir "$WORK_DIR/tts-source"
for name in config.json tokenizer.json encoder.onnx decoder.onnx conditioning.onnx vocoder_step.onnx; do
  cp "$WORK_DIR/tts-source/$name" "$OUT_DIR/tts/$name"
done

echo "Prepared model assets:"
find "$OUT_DIR" -type f -printf '%P %s bytes\n' | sort
