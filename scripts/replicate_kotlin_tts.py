#!/usr/bin/env python3
"""Replicate the Kotlin TeluguTtsEngine pipeline to find implementation bugs."""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import numpy as np
import onnxruntime as ort
import soundfile as sf

VOWELS = {
    "అ": "a", "ఆ": "aa", "ఇ": "i", "ఈ": "ii", "ఉ": "u", "ఊ": "uu",
    "ఎ": "e", "ఏ": "ee", "ఐ": "ai", "ఒ": "o", "ఓ": "oo", "ఔ": "au",
    "ఋ": "rr", "ౠ": "rrh",
}
SIGNS = {
    "ా": "aa", "ి": "i", "ీ": "ii", "ు": "u", "ూ": "uu",
    "ె": "e", "ే": "ee", "ై": "ai", "ొ": "o", "ో": "oo",
    "ౌ": "au", "ృ": "rx", "ౄ": "rrh",
}
CONSONANTS = {
    "క": "k", "ఖ": "kh", "గ": "g", "ఘ": "gh", "ఙ": "ng",
    "చ": "c", "ఛ": "ch", "జ": "j", "ఝ": "jh", "ఞ": "nj",
    "ట": "tx", "ఠ": "txh", "డ": "dx", "ఢ": "dxh", "ణ": "nx",
    "త": "t", "థ": "th", "ద": "d", "ధ": "dh", "న": "n",
    "ప": "p", "ఫ": "ph", "బ": "b", "భ": "bh", "మ": "m",
    "య": "y", "ర": "r", "ల": "l", "ళ": "lx", "వ": "w",
    "శ": "sh", "ష": "sx", "స": "s", "హ": "h",
}
PUNCT = {",": 4, ".": 5, "?": 6, "!": 7}


def phonemize(text: str, phone_to_id: dict[str, int]) -> np.ndarray:
    clean = "".join(c for c in text if c not in "\u200c\u200d\u200b")
    out: list[int] = []

    def boundary() -> None:
        if out and out[-1] != phone_to_id["_"]:
            out.append(phone_to_id["_"])

    i = 0
    while i < len(clean):
        ch = clean[i]
        if ch in PUNCT:
            if out and out[-1] == phone_to_id["_"]:
                out.pop()
            out.append(PUNCT[ch])
            i += 1
            if i < len(clean) and not clean[i].isspace():
                boundary()
        elif ch.isspace():
            boundary()
            i += 1
        elif ch in VOWELS:
            out.append(phone_to_id[VOWELS[ch]])
            i += 1
        elif ch in CONSONANTS:
            out.append(phone_to_id[CONSONANTS[ch]])
            j = i + 1
            virama = j < len(clean) and clean[j] == "్"
            if virama:
                j += 1
            if j < len(clean) and clean[j] in SIGNS:
                out.append(phone_to_id[SIGNS[clean[j]]])
                j += 1
            elif not virama:
                out.append(phone_to_id["a"])
            if j < len(clean) and clean[j] == "ం":
                nxt = clean[j + 1] if j + 1 < len(clean) else " "
                nasal = "ng" if nxt in "కఖగఘఙ" else "nj" if nxt in "చఛజఝఞ" else "n" if nxt in "టఠడఢణతథదధన" else "m"
                out.append(phone_to_id[nasal])
                j += 1
            i = j
        elif ch == "ం":
            out.append(phone_to_id["m"])
            i += 1
        elif ch == "ః":
            out.append(phone_to_id["h"])
            i += 1
        else:
            raise ValueError(f"Unsupported Telugu character: {ch!r}")
    while out and out[-1] == phone_to_id["_"]:
        out.pop()
    return np.array([phone_to_id["<bos>"], *out, phone_to_id["<eos>"]], dtype=np.int64)


def run(session: ort.InferenceSession, inputs: dict) -> list[np.ndarray]:
    return session.run(None, inputs)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model-dir", type=Path, required=True)
    parser.add_argument("--text", default="అమ్మ")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--no-sentence-end", action="store_true",
                        help="reproduce the old behaviour (no full stop added) for comparison")
    args = parser.parse_args()

    tokenizer = json.loads((args.model_dir / "tokenizer.json").read_text())
    phone_to_id = {p: i for i, p in enumerate(tokenizer["phones"])}
    config = json.loads((args.model_dir / "config.json").read_text())
    arch = config["architecture"]
    width = int(arch["width"])
    feature_dim = int(arch["feature_dim"])
    layers = int(arch["decoder_layers"])
    kv_heads = int(arch["kv_heads"])
    heads = int(arch["heads"])
    head_dim = width // heads
    max_token_frames = int(arch["max_token_frames"])
    max_utterance_frames = int(arch["max_utterance_frames"])
    pause_floor = int(config.get("pause_floor", 5))
    sample_rate = int(config["sample_rate"])

    so = ort.SessionOptions()
    so.intra_op_num_threads = 1
    sessions = {
        name: ort.InferenceSession(str(args.model_dir / f"{name}.onnx"), sess_options=so, providers=["CPUExecutionProvider"])
        for name in ("encoder", "decoder", "conditioning", "vocoder_step")
    }

    # Mirror of TeluguTtsEngine.withSentenceEnd: unpunctuated text gets a full stop,
    # otherwise Spanda cuts the final vowel short and ends at full volume.
    text = args.text.rstrip()
    if text and text[-1] not in ".?!," and not args.no_sentence_end:
        text += "."
    tokens = phonemize(text, phone_to_id)
    encoded, log_durations = run(
        sessions["encoder"],
        {
            "tokens": tokens[None, :],
            "voice": np.array([0], dtype=np.int64),
            "lengths": np.array([len(tokens)], dtype=np.int64),
        },
    )
    max_log = math.log1p(max_token_frames)
    durations = []
    for token, raw in zip(tokens, log_durations[0]):
        token = int(token)
        frames = 0
        if token not in (0, 1, 2):
            value = float(np.clip(raw, 0.0, max_log))
            frames = int(round(math.expm1(value)))
            frames = max(0, min(max_token_frames, frames))
            if 3 <= token <= 7:
                frames = max(frames, pause_floor)
            if token >= 8:
                frames = max(frames, 1)
        durations.append(frames)
    total = sum(durations)
    assert 0 < total <= max_utterance_frames, total

    expanded = np.zeros((1, total, width + 4), dtype=np.float32)
    frame = 0
    for token_index, duration in enumerate(durations):
        for offset in range(duration):
            expanded[0, frame, :width] = encoded[0, token_index]
            fraction = (offset + 0.5) / duration
            expanded[0, frame, width:] = [
                2.0 * fraction - 1.0,
                math.sin(math.pi * fraction),
                math.cos(math.pi * fraction),
                math.log1p(duration) / math.log1p(max_token_frames),
            ]
            frame += 1

    caches = {
        f"{kind}{layer}": np.zeros((1, kv_heads, 0, head_dim), dtype=np.float32)
        for layer in range(layers)
        for kind in ("key", "value")
    }
    features = np.zeros((total, feature_dim), dtype=np.float32)
    chunk = 16
    position = 0
    while position < total:
        size = min(chunk, total - position)
        inputs = {
            "expanded": expanded[:, position : position + size],
            "position": np.array(position, dtype=np.int64),
            **caches,
        }
        outputs = run(sessions["decoder"], inputs)
        features[position : position + size] = outputs[0][0]
        for layer in range(layers):
            key = outputs[1 + 2 * layer]
            value = outputs[2 + 2 * layer]
            caches[f"key{layer}"] = key
            caches[f"value{layer}"] = value
        position += size

    state = {
        "memory": np.zeros((1, 256), dtype=np.float32),
        "gru1": np.zeros((1, 160), dtype=np.float32),
        "gru2": np.zeros((1, 128), dtype=np.float32),
        "gru3": np.zeros((1, 128), dtype=np.float32),
        "frame_state": np.zeros((1, 164), dtype=np.float32),
    }
    pcm = np.zeros(total * 160, dtype=np.float32)
    de_state = 0.0
    for frame_index in range(total):
        context_indices = [max(0, frame_index - 1), frame_index, min(total - 1, frame_index + 1)]
        context = np.stack([features[i] for i in context_indices])[None].astype(np.float32)
        log_pitch = np.clip(context[:, :, 18], -10.0, 10.0)
        periods = np.clip(np.round(256.0 / np.power(2.0, log_pitch + 1.5)), 32, 255).astype(np.int64)
        conditioning = run(sessions["conditioning"], {"features": context, "periods": periods})[0]
        flat = conditioning.reshape(-1)
        assert flat.size >= 320, flat.shape
        subframes = []
        for sub in range(4):
            cond_slice = flat[sub * 80 : (sub + 1) * 80][None].astype(np.float32)
            outputs = run(
                sessions["vocoder_step"],
                {
                    "conditioning": cond_slice,
                    "period": periods[:, 1],
                    **state,
                },
            )
            state = dict(zip(state.keys(), outputs[1:]))
            subframes.append(outputs[0][0])
        samples = np.concatenate(subframes)
        for index, sample in enumerate(samples):
            de_state = float(sample) + 0.85 * de_state
            pcm[frame_index * 160 + index] = de_state

    peak = float(np.max(np.abs(pcm))) if len(pcm) else 0.0
    if peak > 0.95:
        pcm *= 0.95 / peak
    sf.write(args.out, pcm, sample_rate)
    print(json.dumps({
        "text": args.text,
        "tokens": tokens.tolist(),
        "frames": total,
        "audio_seconds": round(total * 160 / sample_rate, 3),
        "peak": round(peak, 4),
        "rms": round(float(np.sqrt(np.mean(np.square(pcm)))), 4),
        "output": str(args.out),
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()
