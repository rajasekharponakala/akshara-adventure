#!/usr/bin/env python3
"""Generate the app's UI sound effects procedurally (original, no third-party audio).

Writes 16-bit mono WAVs to app/src/main/res/raw/. Deterministic: rerunning produces
identical files. Levels are kept well below the TTS voice (peak 0.95) so effects never
drown out the Telugu audio.

    python3 scripts/generate_sounds.py
"""
from __future__ import annotations

import wave
from pathlib import Path

import numpy as np

SR = 22_050
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"


def note(freq: float, seconds: float, amp: float, attack: float = 0.004, decay: float = 6.0,
         harmonics: tuple[float, ...] = (1.0, 0.25, 0.08), glide_to: float | None = None) -> np.ndarray:
    n = int(SR * seconds)
    t = np.arange(n) / SR
    f = np.full(n, freq) if glide_to is None else np.geomspace(freq, glide_to, n)
    phase = 2 * np.pi * np.cumsum(f) / SR
    tone = sum(h * np.sin((k + 1) * phase) for k, h in enumerate(harmonics))
    env = np.minimum(1.0, t / attack) * np.exp(-decay * t)
    # 5 ms release so every note ends at exactly zero (no click).
    release = min(n, int(0.005 * SR))
    env[-release:] *= np.linspace(1, 0, release)
    return amp * tone / sum(harmonics) * env


def seq(*parts: np.ndarray, gap: float = 0.0) -> np.ndarray:
    silence = np.zeros(int(SR * gap))
    out = []
    for i, p in enumerate(parts):
        out.append(p)
        if i < len(parts) - 1:
            out.append(silence)
    return np.concatenate(out)


def write(name: str, samples: np.ndarray) -> None:
    samples = np.concatenate([samples, np.zeros(int(0.01 * SR))])
    pcm = (np.clip(samples, -1, 1) * 32767).astype("<i2")
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    print(f"{name}.wav  {len(pcm) / SR * 1000:.0f} ms  peak {np.abs(samples).max():.2f}")


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    # Soft "pop": short downward glide, fast decay.
    write("sfx_tap", note(1150, 0.045, 0.22, attack=0.002, decay=70, glide_to=820, harmonics=(1.0, 0.15)))
    # Bright rising major third + sixth: E6 -> A6.
    write("sfx_correct", seq(note(1318.5, 0.09, 0.30, decay=14), note(1760.0, 0.26, 0.32, decay=9), gap=0.01))
    # Gentle falling minor third, mellow (few harmonics), not a buzzer: A4 -> F#4.
    write("sfx_wrong", seq(note(440.0, 0.13, 0.30, decay=10, harmonics=(1.0, 0.3)),
                           note(370.0, 0.22, 0.30, decay=8, harmonics=(1.0, 0.3)), gap=0.015))
    # Fanfare: C5 E5 G5 arpeggio into a held C6 with a touch of vibrato.
    c6 = note(1046.5, 0.55, 0.32, decay=3.5)
    c6 *= 1 + 0.02 * np.sin(2 * np.pi * 6 * np.arange(len(c6)) / SR)
    write("sfx_complete", seq(note(523.25, 0.10, 0.28, decay=12), note(659.25, 0.10, 0.28, decay=12),
                              note(783.99, 0.10, 0.30, decay=12), c6, gap=0.02))


if __name__ == "__main__":
    main()
