#!/usr/bin/env python3
"""Draws the Dumbify OS boot animation: rings spreading on still water, in the launcher wallpaper's colours.

    python3 vendor-extra/bootanimation/make.py          writes bootanimation.zip next to this file

Three parts: one drop, rings that repeat until the phone is ready, then the rings settle. Needs NumPy and Pillow.
"""
import io, sys, zipfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
SIZE, TALL, FPS = 1080, 1440, 30              # the rings fill the top square, the name sits under them
DROP, LOOP, SETTLE = 60, 72, 36                     # frames in each part
FLOOR = np.array([4, 20, 27.])                      # must match the background colour in desc.txt
RAMP = [-1, -.45, 0, .5, 1], ([2, 3, 7, 20, 70], [14, 34, 72, 128, 190], [24, 48, 92, 146, 196])
WARM = np.array([238, 108, 76.])

y, x = np.mgrid[0:SIZE, 0:SIZE].astype('f4') - SIZE / 2 + .5
# slightly uneven water, so the rings aren't perfect circles
r = np.hypot(x + 9 * np.sin(y / 118 + .6), y * 1.04 + 8 * np.sin(x / 131 + 1.1))
light = (x * .95 + y * .45) / np.maximum(np.hypot(x, y), 1)
noise = np.random.default_rng(1).normal(0, .5, (SIZE, SIZE, 1))

FONT = HERE.parent / 'apps/DumbifySystem/res/font/figtree.ttf'


def name_plate():
    font = ImageFont.truetype(str(FONT), 76)
    font.set_variation_by_axes([550])
    plate = Image.new('L', (SIZE, TALL - SIZE))
    ImageDraw.Draw(plate).text((SIZE / 2, 130), 'Dumbify OS', 255, font, anchor='mm')
    return np.asarray(plate, 'f4')[..., None] / 255


NAME = name_plate()


def ease(t):
    t = np.clip(t, 0, 1)
    return t * t * (3 - 2 * t)


def frame(i):
    turn = i / LOOP                                  # one ring leaves the middle each time round
    left = max(i - DROP - LOOP, 0) / SETTLE          # 0 to 1 while settling
    strength = np.exp(-r / 300) * ease(r / 60) * (1 - ease((r - 330) / 200))
    strength *= 1 - ease((r - 540 * ease(i / DROP * .5 + .02) * 2 + 60) / 120)     # nothing ahead of the first ring
    strength *= ease((r - left * 760 + 200) / 200)   # settles from the middle out, following the last ring
    phase = r / 29 - turn * 2 * np.pi
    slope = -np.sin(phase) * np.exp(1.5 * (np.cos(phase) - 1)) * strength * 3.0    # soft crests with still water between
    lit, warm = np.tanh(slope * -light * 1.5), np.tanh(slope * light * 1.3)
    ring = np.stack([np.interp(lit, RAMP[0], c) for c in RAMP[1]], -1)
    ring += (WARM - ring) * np.clip(warm - .12, 0, 1)[..., None] * .8
    a = np.clip(np.abs(slope) * 1.25, 0, 1)[..., None]
    out = io.BytesIO()
    shown = ease((i - 14) / 34) * (1 - ease(left * 1.6))        # the name surfaces with the first ring and leaves with the last
    words = FLOOR + (np.array([238, 246, 246.]) - FLOOR) * NAME * shown
    picture = np.concatenate([FLOOR * (1 - a) + ring * a + noise * a, words])
    Image.fromarray(np.clip(picture, 0, 255).astype('uint8')).save(out, 'JPEG', quality=86)
    return out.getvalue()


if __name__ == '__main__':
    total = DROP + LOOP + SETTLE
    with ProcessPoolExecutor() as pool:
        frames = list(pool.map(frame, range(total), chunksize=4))
    parts = frames[:DROP], frames[DROP:DROP + LOOP], frames[DROP + LOOP:]
    colour = '#%02X%02X%02X' % tuple(int(c) for c in FLOOR)
    desc = f'{SIZE} {TALL} {FPS}\n' + ''.join(f'c {n} 0 part{k} {colour}\n' for k, n in enumerate((1, 0, 1)))
    with zipfile.ZipFile(HERE / 'bootanimation.zip', 'w', zipfile.ZIP_STORED) as z:     # Android needs it uncompressed
        def put(name, data):
            z.writestr(zipfile.ZipInfo(name, (2009, 1, 1, 0, 0, 0)), data)
        put('desc.txt', desc)
        for k, part in enumerate(parts):
            for n, data in enumerate(part):
                put(f'part{k}/{n:04}.jpg', data)
    if len(sys.argv) > 1:                            # contact sheet for a quick look
        picks = [Image.open(io.BytesIO(frames[i])).resize((270, 360)) for i in (8, 18, 30, 45, 70, 100, 138, 148, 158)]
        sheet = Image.new('RGB', (810, 1080))
        for i, p in enumerate(picks):
            sheet.paste(p, (i % 3 * 270, i // 3 * 360))
        sheet.save(sys.argv[1])
