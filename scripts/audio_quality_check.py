#!/usr/bin/env python3
"""Audio quality check for the app's speech loop (TTS output and ASR robustness).

Part 1 - TTS endings. Synthesises every curriculum target with the Kotlin-equivalent
pipeline (scripts/replicate_kotlin_tts.py) and measures how loud the last 10 ms frame is
relative to the clip's loudest frame. A clip that ends above ~10% of peak is cut off
mid-sound ("TTS stops very fast"). Each target is measured with the app's sentence-end
fix and, for comparison, without it.

Part 2 - ASR robustness. Takes the TTS audio of every `speak` target, simulates
recording conditions (silence around speech, quiet mic, background noise, clipping,
room echo, phone bandwidth, a lost first syllable), transcribes with the INT8 ASR
model and grades exactly like the app (TeluguText.matchScore >= 0.80), reporting the
score before and after spelling folding. It also checks that no transcript passes as a
*different* target.

Writes a JSON report (default evidence/audio_quality.json). Exits 1 if any clip still
ends cut off, if any clean speak item fails, or if a wrong phrase would be accepted.
"""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np
import onnxruntime as ort
import soundfile as sf
from transformers import Wav2Vec2CTCTokenizer, Wav2Vec2FeatureExtractor

sys.path.insert(0, str(Path(__file__).resolve().parent))
from diagnose_speech_loop import app_normalize, app_similarity  # noqa: E402

SR = 16_000
CUT_OFF_RATIO = 0.10
THRESHOLD = 0.80


def synthesize(script: Path, model_dir: Path, text: str, out: Path, sentence_end: bool) -> np.ndarray:
    cmd = [sys.executable, str(script), "--model-dir", str(model_dir), "--text", text, "--out", str(out)]
    if not sentence_end:
        cmd.append("--no-sentence-end")
    subprocess.run(cmd, check=True, capture_output=True, text=True)
    audio, _ = sf.read(out, dtype="float32")
    return audio


def tail_ratio(audio: np.ndarray) -> float:
    frames = [float(np.sqrt(np.mean(audio[i:i + 160] ** 2))) for i in range(0, len(audio) - 159, 160)]
    return frames[-1] / max(frames) if frames and max(frames) > 0 else 0.0


def raw_similarity(a: str, b: str) -> float:
    left, right = app_normalize(a), app_normalize(b)
    if left == right:
        return 1.0
    if not left or not right:
        return 0.0
    prev = list(range(len(right) + 1))
    for i, x in enumerate(left):
        cur = [i + 1]
        for j, y in enumerate(right):
            cur.append(min(cur[j] + 1, prev[j + 1] + 1, prev[j] + (x != y)))
        prev = cur
    return 1 - prev[-1] / max(len(left), len(right))


def conditions(rng: np.random.Generator) -> dict:
    floor = lambda x: x + rng.standard_normal(len(x)) * 10 ** (-55 / 20)  # real mics are never silent
    pad = lambda x, a, b: np.concatenate([np.zeros(int(a * SR)), x, np.zeros(int(b * SR))])

    def noise(x, snr):
        n = rng.standard_normal(len(x))
        return x + n * np.sqrt(np.mean(x ** 2) / 10 ** (snr / 10) / np.mean(n ** 2))

    def reverb(x, rt60=0.5):
        t = np.arange(int(SR * rt60)) / SR
        ir = rng.standard_normal(len(t)) * np.exp(-6.9 * t / rt60) * 0.05
        ir[0] = 1.0
        y = np.convolve(x, ir)[: len(x)]
        return y / np.max(np.abs(y)) * np.max(np.abs(x))

    def phone(x):
        spec = np.fft.rfft(x)
        f = np.fft.rfftfreq(len(x), 1 / SR)
        spec[(f < 300) | (f > 3400)] = 0
        return np.fft.irfft(spec, len(x))

    return {
        "clean": lambda x: x,
        "silence 0.8s before, 1.5s after": lambda x: floor(pad(x, 0.8, 1.5)),
        "quiet mic (-20 dB)": lambda x: floor(pad(x * 10 ** (-20 / 20), 0.5, 0.8)),
        "noise SNR 20 dB": lambda x: noise(pad(x, 0.5, 0.8), 20),
        "noise SNR 10 dB": lambda x: noise(pad(x, 0.5, 0.8), 10),
        "clipping (+12 dB)": lambda x: np.clip(floor(pad(x, 0.5, 0.8)) * 4, -1, 1),
        "room echo (RT60 0.5 s)": lambda x: floor(pad(reverb(x), 0.5, 0.8)),
        "phone band 300-3400 Hz": lambda x: floor(pad(phone(x), 0.5, 0.8)),
        "first 150 ms not captured": lambda x: floor(pad(x[int(0.15 * SR):], 0, 0.8)),
    }


def main() -> None:
    repo = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser()
    parser.add_argument("--tts-model-dir", type=Path, default=repo / "app/src/main/assets/models/tts")
    parser.add_argument("--asr-onnx", type=Path, required=True)
    parser.add_argument("--asr-tokenizer", type=Path, required=True)
    parser.add_argument("--curriculum", type=Path, default=repo / "app/src/main/assets/curriculum.json")
    parser.add_argument("--out", type=Path, default=repo / "evidence/audio_quality.json")
    args = parser.parse_args()

    script = Path(__file__).resolve().parent / "replicate_kotlin_tts.py"
    items = [i for lesson in json.loads(args.curriculum.read_text())["lessons"] for i in lesson["items"]]
    work = Path(tempfile.mkdtemp(prefix="akshara-audio-"))

    # Part 1: TTS endings.
    tts_rows, speak_audio = [], {}
    for index, item in enumerate(items):
        fixed = synthesize(script, args.tts_model_dir, item["target"], work / f"t{index}.wav", True)
        before = synthesize(script, args.tts_model_dir, item["target"], work / f"b{index}.wav", False)
        tts_rows.append({
            "type": item["type"], "target": item["target"],
            "seconds": round(len(fixed) / SR, 3),
            "tail_ratio": round(tail_ratio(fixed), 3),
            "tail_ratio_without_sentence_end": round(tail_ratio(before), 3),
        })
        if item["type"] == "speak":
            speak_audio[item["target"]] = fixed
    cut_before = sum(r["tail_ratio_without_sentence_end"] > CUT_OFF_RATIO for r in tts_rows)
    cut_after = [r for r in tts_rows if r["tail_ratio"] > CUT_OFF_RATIO]
    print(f"TTS clips ending cut off (> {CUT_OFF_RATIO:.0%} of peak): before fix {cut_before}/{len(tts_rows)}, "
          f"after fix {len(cut_after)}/{len(tts_rows)}")

    # Part 2: ASR robustness, graded like the app.
    extractor = Wav2Vec2FeatureExtractor.from_pretrained(args.asr_tokenizer)
    tokenizer = Wav2Vec2CTCTokenizer.from_pretrained(args.asr_tokenizer)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 4
    session = ort.InferenceSession(str(args.asr_onnx), sess_options=options, providers=["CPUExecutionProvider"])

    def transcribe(audio: np.ndarray) -> str:
        inputs = extractor(audio.astype(np.float32), sampling_rate=SR, return_tensors="np").input_values
        logits = session.run(["logits"], {"input_values": inputs.astype(np.float32)})[0]
        return tokenizer.decode(np.argmax(logits[0], axis=-1), skip_special_tokens=True).strip()

    targets = list(speak_audio)
    asr_rows, wrong_accepts, max_wrong = {}, [], 0.0
    for name, transform in conditions(np.random.default_rng(0)).items():
        rows = []
        for target in targets:
            transcript = transcribe(transform(speak_audio[target].astype(np.float64)))
            rows.append({
                "target": target, "transcript": transcript,
                "score_before_folding": round(raw_similarity(transcript, target), 3),
                "score": round(app_similarity(transcript, target), 3),
            })
            for other in targets:
                if other != target:
                    s = app_similarity(transcript, other)
                    max_wrong = max(max_wrong, s)
                    if s >= THRESHOLD:
                        wrong_accepts.append({"condition": name, "said": target, "accepted_as": other, "score": s})
        before = sum(r["score_before_folding"] >= THRESHOLD for r in rows)
        after = sum(r["score"] >= THRESHOLD for r in rows)
        asr_rows[name] = {"pass_before_folding": before, "pass": after, "total": len(rows), "items": rows}
        print(f"ASR {name:32s} pass {before:2d}/{len(rows)} before folding -> {after:2d}/{len(rows)}", flush=True)
    print(f"Highest score of a transcript against a WRONG target: {max_wrong:.3f} (threshold {THRESHOLD})")

    report = {
        "purpose": __doc__.strip().splitlines()[0],
        "tts": {"cut_off_ratio": CUT_OFF_RATIO, "cut_off_before_fix": cut_before,
                "cut_off_after_fix": len(cut_after), "total": len(tts_rows), "items": tts_rows},
        "asr": {"threshold": THRESHOLD, "conditions": asr_rows,
                "max_score_against_wrong_target": round(max_wrong, 3), "wrong_accepts": wrong_accepts},
    }
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    failed = bool(cut_after) or asr_rows["clean"]["pass"] < len(targets) or bool(wrong_accepts)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
