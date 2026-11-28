#!/usr/bin/env python3
"""
Synthesises Gridline's lo-fi backing track and its beat grid.

Everything is generated here from sine waves and noise, so the result is
original and dedicated to the public domain (CC0). Re-run to regenerate:

    python3 tools/make_music.py app/src/main/assets/music

Writes lofi.m4a (AAC, 48 kHz stereo) and lofi_beats.json.
Needs numpy and ffmpeg (only for the AAC encode).
"""
import json
import os
import subprocess
import sys
import wave

import numpy as np

SR = 48000
BPM = 99.4
BEAT = 60.0 / BPM
BARS = 32                      # 128 beats, ~77 s; loops cleanly on a bar line
N = int(round(BARS * 4 * BEAT * SR))
rng = np.random.default_rng(7)

L = np.zeros(N)
R = np.zeros(N)


def t_of(beat):
    return beat * BEAT


def place(sig, start_s, pan=0.0, gain=1.0):
    i = int(start_s * SR)
    if i >= N:
        return
    sig = sig[: N - i] * gain
    L[i:i + len(sig)] += sig * (1 - pan) * 0.5 * 2 ** 0.5
    R[i:i + len(sig)] += sig * (1 + pan) * 0.5 * 2 ** 0.5


def midi(n):
    return 440.0 * 2 ** ((n - 69) / 12)


def onepole_lp(x, cutoff):
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.empty_like(x)
    acc = 0.0
    for i in range(len(x)):
        acc = (1 - a) * x[i] + a * acc
        y[i] = acc
    return y


def keys(freqs, dur):
    """Soft electric-piano chord with tape wobble."""
    n = int(dur * SR)
    t = np.arange(n) / SR
    wob = 1 + 0.0025 * np.sin(2 * np.pi * 0.7 * t)
    out = np.zeros(n)
    for f in freqs:
        ph = 2 * np.pi * f * np.cumsum(wob) / SR
        tone = np.sin(ph) + 0.35 * np.sin(2 * ph) * np.exp(-t * 6) + 0.12 * np.sin(3 * ph) * np.exp(-t * 9)
        out += tone
    env = (1 - np.exp(-t / 0.012)) * np.exp(-t / 1.4)
    rel = np.clip((dur - t) / 0.25, 0, 1)
    return out * env * rel / len(freqs)


def bass(f, dur):
    n = int(dur * SR)
    t = np.arange(n) / SR
    s = np.sin(2 * np.pi * f * t)
    s = np.tanh(1.6 * s) / np.tanh(1.6)
    env = (1 - np.exp(-t / 0.01)) * np.exp(-t / 0.9) * np.clip((dur - t) / 0.06, 0, 1)
    return s * env


def kick():
    n = int(0.35 * SR)
    t = np.arange(n) / SR
    f = 45 + 75 * np.exp(-t / 0.045)
    ph = 2 * np.pi * np.cumsum(f) / SR
    return np.sin(ph) * np.exp(-t / 0.16)


def snare():
    n = int(0.3 * SR)
    t = np.arange(n) / SR
    noise = onepole_lp(rng.standard_normal(n), 3500)
    tone = np.sin(2 * np.pi * 185 * t) * np.exp(-t / 0.05)
    return (0.8 * noise * np.exp(-t / 0.09) + 0.5 * tone)


def hat():
    n = int(0.06 * SR)
    t = np.arange(n) / SR
    x = rng.standard_normal(n)
    x = x - onepole_lp(x, 6000)
    return x * np.exp(-t / 0.018)


def bell(f):
    n = int(1.2 * SR)
    t = np.arange(n) / SR
    s = np.sin(2 * np.pi * f * t) + 0.25 * np.sin(2 * np.pi * 2.01 * f * t) * np.exp(-t * 4)
    return s * (1 - np.exp(-t / 0.004)) * np.exp(-t / 0.5)


# Fmaj7 - Em7 - Dm7 - Cmaj7 (voiced around middle C), one chord per bar.
chords = [
    ([53, 57, 60, 64], 41),
    ([52, 55, 59, 62], 40),
    ([50, 53, 57, 60], 38),
    ([48, 52, 55, 59], 36),
]
melody = [72, 69, 67, 64, 67, 69, 72, 74]
swing = 0.08 * BEAT  # late off-beats

kick_s, snare_s, hat_s = kick(), snare(), hat()
for bar in range(BARS):
    notes, root = chords[bar % 4]
    b0 = bar * 4
    intro = bar < 2
    place(keys([midi(n) for n in notes], 2.2 * BEAT), t_of(b0), pan=-0.15, gain=0.33)
    place(keys([midi(n + 12) for n in notes[1:]], 1.3 * BEAT), t_of(b0 + 2.5) + swing, pan=0.2, gain=0.16)
    if not intro:
        place(bass(midi(root), 1.8 * BEAT), t_of(b0), gain=0.42)
        place(bass(midi(root + 7), 0.9 * BEAT), t_of(b0 + 2.5) + swing, gain=0.3)
        place(kick_s, t_of(b0), gain=0.62)
        place(kick_s, t_of(b0 + 2.5) + swing, gain=0.45)
        place(snare_s, t_of(b0 + 1), gain=0.26, pan=0.05)
        place(snare_s, t_of(b0 + 3), gain=0.26, pan=0.05)
        for e in range(8):
            off = swing if e % 2 else 0.0
            place(hat_s, t_of(b0 + e * 0.5) + off, pan=0.3, gain=0.09 if e % 2 else 0.13)
    if bar % 2 == 1 and bar >= 4:
        for k in range(3):
            note = melody[(bar + k * 3) % len(melody)]
            place(bell(midi(note)), t_of(b0 + 0.5 + k * 1.0) + (swing if k % 2 else 0), pan=0.35, gain=0.09)

# Vinyl: soft hiss plus sparse crackle.
hiss = onepole_lp(rng.standard_normal(N), 2500) * 0.006
L += hiss
R += np.roll(hiss, 997)
clicks = rng.random(N) < 0.00025
crackle = np.where(clicks, rng.standard_normal(N) * 0.25, 0.0)
crackle = onepole_lp(crackle, 4000)
L += crackle
R += np.roll(crackle, 311)

# Warm it up: gentle low-pass and saturation.
L = np.tanh(1.2 * onepole_lp(L, 7000))
R = np.tanh(1.2 * onepole_lp(R, 7000))
peak = max(np.abs(L).max(), np.abs(R).max())
L, R = L / peak * 0.89, R / peak * 0.89

out_dir = sys.argv[1] if len(sys.argv) > 1 else "."
os.makedirs(out_dir, exist_ok=True)
wav = os.path.join(out_dir, "lofi.wav")
pcm = (np.stack([L, R], axis=1) * 32767).astype("<i2")
with wave.open(wav, "wb") as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes(pcm.tobytes())
m4a = os.path.join(out_dir, "lofi.m4a")
subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "aac", "-b:a", "160k", m4a], check=True)
os.remove(wav)

beats = [round(i * BEAT, 6) for i in range(BARS * 4 + 1)]
with open(os.path.join(out_dir, "lofi_beats.json"), "w") as f:
    json.dump({"bpm": BPM, "duration": round(N / SR, 6), "beats": beats}, f)
print("wrote", m4a, "beats", len(beats), "duration", N / SR)
