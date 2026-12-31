#!/usr/bin/env python3
"""Draws res/raw/chime.wav: soft bells, a short phrase and then a breath, made to loop. Played when the phone has no alarm sound set,
or can't play the one it has. Plain samples, so that nothing has to decode it: Sound.java reads it as 16 bit, one channel, 24000 a second."""
import math, struct, wave
from pathlib import Path

RATE, LONG = 24000, 6.0
NOTES = [(0.0, 392.0), (0.45, 493.9), (0.9, 587.3), (1.6, 784.0), (3.0, 587.3), (3.45, 493.9), (3.9, 587.3)]
PARTS = [(1.0, 1.0, 1.7), (2.0, .38, 1.1), (3.01, .16, .7), (5.4, .06, .28)]          # overtone, how loud, how long it rings
sound = [0.0] * int(RATE * LONG)
for at, pitch in NOTES:
    for over, loud, rest in PARTS:
        for i in range(int(RATE * min(rest * 5, LONG))):
            t = i / RATE
            sound[(int(at * RATE) + i) % len(sound)] += loud * min(t / .012, 1) * math.exp(-t / rest) * math.sin(2 * math.pi * pitch * over * t)
top = max(map(abs, sound)) / .89
with wave.open(str(Path(__file__).parent / 'res/raw/chime.wav'), 'wb') as w:
    w.setparams((1, 2, RATE, 0, 'NONE', None))
    w.writeframes(b''.join(struct.pack('<h', round(s / top * 32767)) for s in sound))
