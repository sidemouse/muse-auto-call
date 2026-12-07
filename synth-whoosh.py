#!/usr/bin/env python3
"""Synthesize a Star Trek Enterprise door whoosh (v1.196 item 4).

The TNG door sound is a short broadband "shhhk": filtered noise whose
band-pass centre sweeps up and then down, with a fast attack and a
quick decay. This builds it from white noise through a time-varying
RBJ biquad band-pass, writes a 22050 Hz mono 16-bit WAV to
app/src/main/res/raw/whoosh.wav. No samples, no copyrighted audio -
pure synthesis, generated at build time.
"""
import math
import os
import random
import struct
import wave

SR = 22050
DUR = 0.7
N = int(SR * DUR)

random.seed(196)

# White noise, pre-smoothed a little so the top end is not harsh.
noise = [random.uniform(-1.0, 1.0) for _ in range(N)]
for i in range(1, N):
    noise[i] = 0.5 * noise[i] + 0.5 * noise[i - 1]

# Band-pass centre sweep (Hz): 400 -> 2800 at 40% -> 600 at the end.
def centre_hz(t):
    if t < 0.4:
        return 400.0 * (7.0 ** (t / 0.4))
    return 2800.0 * (600.0 / 2800.0) ** ((t - 0.4) / 0.6)

# Amplitude envelope: 30 ms attack, exponential decay (tau ~0.16 s).
def env(t):
    attack = min(1.0, t / 0.03)
    return attack * math.exp(-t / 0.16)

# RBJ constant-Q band-pass, coefficients updated per sample.
out = [0.0] * N
x1 = x2 = y1 = y2 = 0.0
for i in range(N):
    t = i / SR
    fc = centre_hz(t)
    w0 = 2.0 * math.pi * fc / SR
    alpha = math.sin(w0) / (2.0 * 1.0)  # Q = 1
    b0 = math.sin(w0) / 2.0
    b1 = 0.0
    b2 = -math.sin(w0) / 2.0
    a0 = 1.0 + alpha
    a1 = -2.0 * math.cos(w0)
    a2 = 1.0 - alpha
    x0 = noise[i]
    y0 = (b0 / a0) * x0 + (b1 / a0) * x1 + (b2 / a0) * x2 \
        - (a1 / a0) * y1 - (a2 / a0) * y2
    x2, x1 = x1, x0
    y2, y1 = y1, y0
    out[i] = y0 * env(t)

# A touch of dry noise for air, then normalize to -3 dB peak.
peak = max(abs(v) for v in out) or 1.0
gain = 0.7 / peak
samples = []
for i in range(N):
    v = out[i] * gain + noise[i] * 0.05 * env(i / SR)
    v = max(-1.0, min(1.0, v))
    samples.append(int(v * 32767))

here = os.path.dirname(os.path.abspath(__file__))
path = os.path.join(here, "app", "src", "main", "res", "raw", "whoosh.wav")
os.makedirs(os.path.dirname(path), exist_ok=True)
with wave.open(path, "wb") as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes(b"".join(struct.pack("<h", s) for s in samples))

print("wrote", path, os.path.getsize(path), "bytes,",
      len(samples), "samples at", SR, "Hz")
