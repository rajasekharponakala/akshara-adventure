#!/usr/bin/env python3
"""Reproduce the identified problem.

Problem: Gonthuka ASR cannot produce a transcript matching the short,
isolated-word audio that Vachik Spanda TTS produces for the app's `speak`
curriculum items. Four of six words decode to an empty string; two decode to
single-character noise; none match the target. A ~1 s punctuated phrase does.

For every `speak` item in curriculum.json this script:
  1. synthesizes the target with the strict Kotlin-equivalent TTS pipeline,
  2. runs the INT8 Gonthuka ASR ONNX model on that audio,
  3. records the transcript.

It also runs a ~1 second punctuated control phrase. The problem is reproduced
when no short-word item's transcript matches its target, while the control does.
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import unicodedata
from pathlib import Path

import numpy as np
import onnxruntime as ort
import soundfile as sf
from transformers import Wav2Vec2CTCTokenizer, Wav2Vec2FeatureExtractor


def normalize(text: str) -> str:
    """NFC-normalize and keep Telugu letters/marks plus ASCII alphanumerics."""
    normalized = unicodedata.normalize("NFC", text)
    return "".join(
        ch
        for ch in normalized
        if ("\u0c00" <= ch <= "\u0c7f" and unicodedata.category(ch)[0] in "LM")
        or (ch.isascii() and ch.isalnum())
    )


def app_normalize(text: str) -> str:
    """Mirror of TeluguText.normalize in the app: NFC, keep Telugu block + letters/digits."""
    normalized = unicodedata.normalize("NFC", text)
    return "".join(ch for ch in normalized if "\u0c00" <= ch <= "\u0c7f" or ch.isalnum())


_UNASPIRATED = str.maketrans("ఖఘఛఝఠఢథధఫభళ", "కగచజటడతదపబల")
_INDEPENDENT = {"ు": "ఉ", "ూ": "ఊ", "ొ": "ఒ", "ో": "ఓ", "ె": "ఎ", "ే": "ఏ"}


def app_fold(text: str) -> str:
    """Mirror of TeluguText.fold: v/y glides, aspiration, ళ~ల and stray digits."""
    text = "".join(ch for ch in unicodedata.normalize("NFC", text) if not "0" <= ch <= "9")
    words = []
    for word in re.split(r"\s+", text):
        if len(word) >= 2 and word[0] == "వ" and word[1] in "ుూొో":
            word = word[1:]
        if len(word) >= 2 and word[0] == "య" and word[1] in "ెే":
            word = word[1:]
        if word[:1] in _INDEPENDENT:
            word = _INDEPENDENT[word[0]] + word[1:]
        words.append(word)
    return app_normalize(" ".join(words).translate(_UNASPIRATED))


def app_similarity(first: str, second: str) -> float:
    """Mirror of TeluguText.matchScore: normalized Levenshtein after app_fold."""
    left, right = app_fold(first), app_fold(second)
    if left == right:
        return 1.0
    if not left or not right:
        return 0.0
    previous = list(range(len(right) + 1))
    for i, a in enumerate(left):
        current = [i + 1]
        for j, b in enumerate(right):
            current.append(min(current[j] + 1, previous[j + 1] + 1, previous[j] + (a != b)))
        previous = current
    return 1.0 - previous[-1] / max(len(left), len(right))


# Same threshold as TeluguText.isCloseMatch.
CLOSE_MATCH_THRESHOLD = 0.80


def tts_synthesize(text: str, model_dir: Path, out_wav: Path, script_dir: Path) -> dict:
    result = subprocess.run(
        [
            sys.executable,
            str(script_dir / "replicate_kotlin_tts.py"),
            "--model-dir",
            str(model_dir),
            "--text",
            text,
            "--out",
            str(out_wav),
        ],
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        raise RuntimeError(f"TTS failed for {text!r}: {result.stderr}")
    return json.loads(result.stdout.strip().splitlines()[-1])


def asr_transcribe(
    wav: Path, onnx_path: Path, tokenizer_dir: Path, blank_id: int, target: str
) -> dict:
    feature_extractor = Wav2Vec2FeatureExtractor.from_pretrained(tokenizer_dir)
    tokenizer = Wav2Vec2CTCTokenizer.from_pretrained(tokenizer_dir)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 4
    session = ort.InferenceSession(
        str(onnx_path), sess_options=options, providers=["CPUExecutionProvider"]
    )
    audio, sample_rate = sf.read(wav, dtype="float32")
    inputs = feature_extractor(
        audio, sampling_rate=sample_rate, return_tensors="np"
    ).input_values.astype(np.float32)
    logits = session.run(["logits"], {"input_values": inputs})[0]
    ids = np.argmax(logits[0], axis=-1)
    transcript = tokenizer.decode(ids, skip_special_tokens=True).strip()
    return {
        "audio_seconds": round(len(audio) / sample_rate, 3),
        "ctc_frames": int(logits.shape[1]),
        "argmax_nonblank_frames": int((ids != blank_id).sum()),
        "transcript": transcript,
        "recognized": bool(transcript),
        "exact_match": normalize(transcript) == normalize(target),
        "similarity": round(app_similarity(transcript, target), 3),
        # Graded exactly as the app grades it (TeluguText.isCloseMatch).
        "matches_target": app_similarity(transcript, target) >= CLOSE_MATCH_THRESHOLD,
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--tts-model-dir", type=Path, required=True)
    parser.add_argument("--asr-onnx", type=Path, required=True)
    parser.add_argument("--asr-tokenizer", type=Path, required=True)
    parser.add_argument("--curriculum", type=Path, required=True)
    parser.add_argument("--out-dir", type=Path, default=Path("/tmp/opencode/speech-loop-diagnosis"))
    args = parser.parse_args()

    script_dir = Path(__file__).resolve().parent
    args.out_dir.mkdir(parents=True, exist_ok=True)
    blank_id = json.loads((args.asr_tokenizer / "vocab.json").read_text())["<pad>"]

    curriculum = json.loads(args.curriculum.read_text())
    speak_targets = [
        item["target"]
        for lesson in curriculum["lessons"]
        for item in lesson["items"]
        if item["type"] == "speak"
    ]

    item_results = []
    for index, text in enumerate(speak_targets):
        wav = args.out_dir / f"speak_{index}.wav"
        generated = tts_synthesize(text, args.tts_model_dir, wav, script_dir)
        recognized = asr_transcribe(
            wav, args.asr_onnx, args.asr_tokenizer, blank_id, text
        )
        item_results.append(
            {
                "target": text,
                "tts_audio_seconds": generated["audio_seconds"],
                "tts_frames": generated["frames"],
                "asr": recognized,
            }
        )

    control_text = "నా పేరు రాజా."
    control_wav = args.out_dir / "control.wav"
    control_generated = tts_synthesize(control_text, args.tts_model_dir, control_wav, script_dir)
    control_asr = asr_transcribe(
        control_wav, args.asr_onnx, args.asr_tokenizer, blank_id, control_text
    )

    all_speak_failed = all(not item["asr"]["matches_target"] for item in item_results)
    all_speak_passed = all(item["asr"]["matches_target"] for item in item_results)
    control_succeeded = control_asr["matches_target"]
    matched = sum(item["asr"]["matches_target"] for item in item_results)

    report = {
        # True when the shipped curriculum still exhibits the short-word problem.
        "problem_identified": all_speak_failed and control_succeeded,
        # True when every ASR-graded speak item round-trips (the fix is in place).
        "speak_loop_ok": all_speak_passed and control_succeeded,
        "speak_items_matched": f"{matched}/{len(item_results)}",
        "problem": (
            "Gonthuka ASR cannot produce a transcript matching the short, isolated-word "
            "audio produced by Vachik Spanda TTS for the curriculum's six `speak` items: "
            "0/6 match (4 empty transcripts, 2 single-character noise fragments), while "
            "a ~1 s punctuated phrase from the same TTS pipeline decodes correctly."
        ),
        "root_cause": (
            "Wav2vec2 CTC downsampling yields only 4-14 frames for 0.1-0.29 s clips; "
            "argmax decoding is dominated by the blank token. ~1 s / ~50 frames is needed "
            "for character posteriors. A trailing punctuation mark adds pause frames that "
            "push the utterance over the usable length."
        ),
        "speak_items": item_results,
        "control_phrase": {
            "target": control_text,
            "tts_audio_seconds": control_generated["audio_seconds"],
            "asr": control_asr,
        },
        "all_speak_items_failed": all_speak_failed,
        "all_speak_items_passed": all_speak_passed,
        "control_succeeded": control_succeeded,
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))
    # Regression check: fail whenever any speak item cannot round-trip through ASR.
    if not report["speak_loop_ok"]:
        sys.exit(1)


if __name__ == "__main__":
    main()
