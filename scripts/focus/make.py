#!/usr/bin/env python3
"""Composes and paints everything in Dumbify's Focus from nothing: seven sounds and seven pictures. No recordings, samples or photos, so
all of it is free to share. The same numbers every time.

    make.py [name ...]        writes into launcher/app/src/focus/res. Needs NumPy, Pillow and ffmpeg. About a minute.
"""
import json, subprocess, sys, tempfile, wave
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

RES = Path(__file__).resolve().parents[2] / 'launcher/app/src/focus/res'
R, LONG = 48000, 168                    # samples a second, seconds. The launcher melts the end into the beginning
N, S = R * LONG, 840                    # pictures are painted at twice their size
T = np.arange(N) / R
hz = lambda note: 440 * 2 ** ((note - 69) / 12)


# ---- sound

def colored(rng, shape, n=N):
    """Noise whose strength at each frequency is shape(f)."""
    f = np.fft.rfftfreq(n, 1 / R); k = shape(np.maximum(f, 1)) * np.exp(2j * np.pi * rng.random(f.size))
    x = np.fft.irfft(k, n); return x / x.std()


def slow(rng, every, low, high):
    """A value that wanders between low and high, a new place every so many seconds."""
    p = rng.random(int(LONG / every) + 3); t = T / every; i = t.astype(int); u = t - i; u = u * u * (3 - 2 * u)
    return low + (high - low) * (p[i] * (1 - u) + p[i + 1] * u)


def put(mix, at, sound, left=.7, right=.7):
    i = int(at * R); n = min(len(sound), N - i)
    if n > 0: mix[0, i:i + n] += sound[:n] * left; mix[1, i:i + n] += sound[:n] * right


def room(mix, seconds, wet, rng, dark=2600):
    """The room around it: noise that dies away, folded with the sound."""
    n = int(seconds * 2 * R); m = 2 ** int(np.ceil(np.log2(N + n))); out = mix.copy(); t = np.arange(n) / R
    for c in 0, 1:
        tail = colored(rng, lambda f: 1 / (1 + (f / dark) ** 2) * (f > 90), n) * np.exp(-6.9 * t / seconds) * np.minimum(t / .02, 1)
        tail /= np.sqrt((tail ** 2).sum()); out[c] = mix[c] * (1 - wet * .5) + wet * np.fft.irfft(np.fft.rfft(mix[c], m) * np.fft.rfft(tail, m), m)[:N]
    return out


def key(note, long, hard=.5):
    """A felted piano string."""
    t = np.arange(int(long * R)) / R; f = hz(note); out = np.zeros(t.size)
    for k in range(1, 12):
        p = f * k * np.sqrt(1 + .00035 * k * k)
        if p > 9000: break
        out += np.exp(-k * (1.35 - hard)) * 1.9 * np.exp(-t * (.45 + .22 * k) * (f / 260) ** .5) * (np.sin(2 * np.pi * p * t) + .6 * np.sin(2 * np.pi * p * 1.0007 * t + k))
    return out * np.minimum(t / .006, 1) * np.minimum((long - t) / .4, 1)


def string(note, long, rng, bright=.5):
    """A plucked nylon string: a short burst that goes round and round, softer each time."""
    period = int(R / hz(note)); burst = np.convolve(rng.uniform(-1, 1, period + 24), np.hanning(26) / 13, 'valid')[:period]; burst -= burst.mean()
    rounds = [burst]
    for _ in range(int(long * R / period)):
        b = rounds[-1]; rounds.append((bright * b + (1 - bright) / 2 * (np.roll(b, 1) + np.roll(b, -1))) * (1 - .0016 * 200 / hz(note)))
    x = np.concatenate(rounds); t = np.arange(x.size) / R; return x * np.minimum(t / .002, 1) * np.minimum((t[-1] - t) / .3, 1)


def rain(g):
    m = np.stack([colored(g, lambda f: f ** -.45 / (1 + (f / 7500) ** 2) * (f > 140)) for _ in 'lr']) * .2 * slow(g, 9, .75, 1.1)
    m += colored(g, lambda f: f ** -1.1 * (f > 45) * (f < 500)) * .06
    for at in g.uniform(0, LONG - 1, 5200):                                      # single drops on leaves and a sill
        t = np.arange(int(.05 * R)) / R; f = g.uniform(900, 4200); p = g.random()
        put(m, at, np.sin(2 * np.pi * f * t * (1 + 2.2 * t)) * np.exp(-t * g.uniform(90, 260)) * g.exponential(.07), 1 - p, p)
    return room(m, .7, .25, g, 5000)


def forest(g):
    wind = np.stack([colored(g, lambda f: f ** -.8 / (1 + (f / 1500) ** 2) * (f > 90)) for _ in 'lr']) * slow(g, 7, .04, .16)
    brook = np.stack([colored(g, lambda f: np.exp(-(np.log(f / 900) / .75) ** 2)) * slow(g, .12, .5, 1.2) for _ in 'lr']) * .035
    m = wind + brook
    for _ in range(9):                                                           # nine birds, each with its own song and tree
        f, p, song = g.uniform(2300, 4800), g.random(), [(g.uniform(.05, .16), g.uniform(-.25, .3), g.uniform(.03, .12), g.uniform(.9, 1.15)) for _ in range(g.integers(3, 7))]
        far, at = g.uniform(.008, .03), g.uniform(0, 20)
        while at < LONG - 4:
            u = at
            for long, bend, rest, high in song:
                t = np.arange(int(long * R)) / R; e = np.sin(np.pi * t / long) ** 1.5
                put(m, u, np.sin(2 * np.pi * np.cumsum(f * high * (1 + bend * t / long + .012 * np.sin(2 * np.pi * 27 * t))) / R) * e * far, 1 - p, p); u += long + rest
            at = u + g.uniform(5, 19)
    return room(m, 2.2, .45, g, 5200)


def space(g):
    m = np.zeros((2, N)); chords = [(38, 45, 57, 61, 64), (35, 47, 54, 62, 66), (31, 43, 55, 59, 66), (33, 45, 52, 61, 64)]; each = LONG / 8
    for i in range(-1, 8):
        e = np.clip((T - i * each + 5) / 9, 0, 1) * np.clip(((i + 1) * each + 5 - T) / 9, 0, 1); e = np.sin(e * np.pi / 2)
        for note in chords[i % 4]:
            for c in 0, 1:
                for d in -.0022, .0003, .0026:
                    f = hz(note) * (1 + d * (1 - 2 * c)); a = g.uniform(0, 6.28, 3)
                    m[c] += e * .05 * (np.sin(2 * np.pi * f * T + a[0]) + .35 * np.sin(4 * np.pi * f * T + a[1]) * slow(g, 6, 0, 1) + .12 * np.sin(6 * np.pi * f * T + a[2]) * slow(g, 5, 0, 1))
    for at in np.arange(6, LONG - 10, 7.3):                                      # far away, now and then, a star
        t = np.arange(7 * R) / R; f = hz(g.choice([73, 76, 78, 81, 85])); p = g.uniform(.2, .8); put(m, at + g.uniform(0, 3), np.sin(2 * np.pi * f * t) * np.exp(-t * .9) * np.minimum(t / .3, 1) * .035, 1 - p, p)
    return room(m, 6, .6, g, 3000)


def bowl(g):
    m = np.stack([colored(g, lambda f: f ** -1.2 * (f > 60) * (f < 900)) for _ in 'lr']) * .004; at = .5
    while at < LONG - 6:
        f = g.choice([108.0, 144.2, 162.0, 192.4, 216.0]); t = np.arange(int(24 * R)) / R; x = np.zeros(t.size)
        for ratio, loud, dies in (1, 1, .11), (2.71, .5, .17), (5.08, .22, .3), (8.1, .07, .6):
            x += loud * np.exp(-t * dies) * (np.sin(2 * np.pi * f * ratio * t) + np.sin(2 * np.pi * (f * ratio + g.uniform(.4, 1.1)) * t))
        p = g.uniform(.3, .7); put(m, at, x * np.minimum(t / .06, 1) * np.minimum((24 - t) / 4, 1) * g.uniform(.06, .1), 1 - p, p); at += g.uniform(6, 11)
    return room(m, 5, .45, g, 3500)


def piano(g):
    m = np.zeros((2, N)); bars = [(41, 60, 65, 69, 72), (38, 57, 62, 65, 72), (46, 58, 62, 65, 70), (36, 55, 60, 64, 67)]; at, i = .4, 0
    while at < LONG - 9:
        low, *up = bars[i % 4]; put(m, at, key(low, 8, .35) * .16, .8, .6); put(m, at + .03, key(low + 12, 7, .3) * .08, .8, .6)
        for k, n in enumerate(g.permutation(up)[:g.integers(2, 5)]): put(m, at + (k + 1) * .82 + g.normal(0, .025), key(int(n), 6, g.uniform(.3, .5)) * g.uniform(.09, .14), .55, .8)
        if g.random() < .55: put(m, at + 4.1, key(int(g.choice(up)) + 12, 6, .4) * .07, .45, .85)
        at += 5.25 + g.normal(0, .06); i += 1
    return room(m, 3.4, .5, g)


def guitar(g):
    m = np.zeros((2, N)); shapes = [(43, 50, 55, 59, 62, 67), (40, 52, 55, 59, 64, 67), (36, 48, 55, 60, 64, 67), (38, 50, 57, 62, 66, 69)]; at, i = .4, 0; step = .43
    while at < LONG - 6:
        s = shapes[i // 2 % 4]
        for k, n in enumerate((0, 3, 2, 4, 3, 5, 2, 4) if i % 2 == 0 else (0, 2, 3, 4, 5, 4, 3, 2)):
            if k and g.random() < .12: continue
            p = .35 + .06 * n; put(m, at + k * step + g.normal(0, .009), string(s[n], 3.6, g, g.uniform(.35, .6)) * (.5 if n == 0 else g.uniform(.24, .36)), 1 - p, p)
        at += 8 * step; i += 1
    return room(m, 1.8, .32, g, 3800)


def lofi(g):
    m = np.zeros((2, N)); beat = 60 / 72; chords = [(41, 57, 60, 64, 67), (40, 55, 59, 62, 66), (38, 53, 57, 60, 64), (43, 53, 57, 59, 64)]
    kick_t = np.arange(int(.32 * R)) / R; kick = np.sin(2 * np.pi * (46 * kick_t + 5 * (1 - np.exp(-kick_t * 34)) / 2)) * np.exp(-kick_t * 11)
    hat = np.diff(g.normal(0, 1, int(.05 * R) + 1)) * np.exp(-np.arange(int(.05 * R)) / R * 90); brush = colored(g, lambda f: (f > 700) * f ** -.4 * (f < 6500), int(.2 * R)) * np.exp(-np.arange(int(.2 * R)) / R * 24)
    for b in range(int((LONG - 3) / beat)):
        at = .3 + b * beat; c = chords[b // 4 % 4]
        if b % 4 == 0:
            t = np.arange(int(4.3 * beat * R)) / R; long = t[-1]
            for n in c:                                                          # an electric piano, a little out of true like an old tape
                f = hz(n) * (1 + .0016 * np.sin(2 * np.pi * .7 * (t + at))); ph = 2 * np.pi * np.cumsum(f) / R
                put(m, at + g.uniform(0, .03), np.sin(ph + .9 * np.exp(-t * 3) * np.sin(ph * 2)) * np.exp(-t * .75) * np.minimum(t / .01, 1) * np.minimum((long - t) / .2, 1) * (.17 if n < 50 else .085), .75, .7)
        if b >= 8:
            if b % 4 in (0, 2): put(m, at + (.5 * beat if b % 8 == 6 else 0), kick * .3)
            if b % 4 in (1, 3): put(m, at + .012, brush * .035)
            for h in 0, .58: put(m, at + h * beat, hat * g.uniform(.008, .016), .5, .8)
        if b >= 16 and g.random() < .34: put(m, at + g.choice([0, .58]) * beat, key(int(g.choice([72, 74, 76, 79, 81])), 2.6, .35) * .055, .5, .8)
    for at in g.uniform(0, LONG - .1, 1500): put(m, at, g.normal(0, 1, 40) * np.hanning(40) * g.exponential(.012))                     # dust on the record
    m += colored(g, lambda f: f ** -.7 * (f > 200) * (f < 5000)) * .0035
    return room(m, 1.1, .22, g, 3200)


# ---- pictures

Y, X = np.mgrid[0:S, 0:S] / S
mixed = lambda a, b, t: np.asarray(a, float) * (1 - t[..., None]) + np.asarray(b, float) * t[..., None]
paint = lambda a: Image.fromarray(np.clip(a, 0, 255).astype('uint8'))


def clouds(g, size=5, depth=5):
    out = np.zeros((S, S))
    for k in range(depth):
        n = size * 2 ** k; out += np.asarray(Image.fromarray(g.random((n, n)).astype('f4')).resize((S, S), Image.BICUBIC)) / 2 ** k
    return (out - out.min()) / (out.max() - out.min())


def blurred(a, by):
    f = np.hypot(np.fft.fftfreq(S)[:, None], np.fft.rfftfreq(S)[None]); return np.fft.irfft2(np.fft.rfft2(a) * np.exp(-2 * (np.pi * by * f) ** 2), (S, S))


def glow(im, x, y, r, color, much=1.):
    return im + np.array(color, float) * (np.exp(-((X - x) ** 2 + (Y - y) ** 2) / r ** 2) * much)[..., None]


def picture_forest(g):
    im = glow(mixed((236, 226, 178), (92, 138, 116), Y ** .8), .62, .24, .3, (120, 96, 30))
    for k in range(6):
        near = k / 5; mask = Image.new('L', (S, S)); d = ImageDraw.Draw(mask); base = .5 + .13 * k
        for x in np.arange(-.05, 1.1, .16 - .012 * k):
            x += g.normal(0, .03); tall = g.uniform(.26, .42) * (.6 + .8 * near); top = base - tall
            for j in range(9): w = tall * .034 * (j + 1.4); y = top + tall * j / 9; d.polygon([(x * S, (y - .03) * S), ((x - w) * S, (y + tall / 6.5) * S), ((x + w) * S, (y + tall / 6.5) * S)], 255)
        d.rectangle((0, min(base, 1) * S, S, S), 255); a = np.asarray(mask.filter(ImageFilter.GaussianBlur(3.5 - 2.6 * near)), float) / 255
        im = mixed(im, mixed((150, 178, 142), (12, 42, 36), np.full((S, S), near ** .7)), a); im = mixed(im, (206, 214, 172), np.clip((Y - base + .12) * 3, 0, 1) * (1 - near) * .42)
    return im


def picture_rain(g):
    im = mixed((18, 36, 58), (8, 16, 28), Y); d = Image.new('RGB', (S, S)); p = ImageDraw.Draw(d)
    for _ in range(46):
        r = g.uniform(18, 62); x, y = g.uniform(0, S), g.normal(.55, .2) * S; c = np.array([(255, 170, 90), (255, 110, 80), (90, 190, 210), (240, 220, 170)][g.integers(4)]) * g.uniform(.18, .62); p.ellipse((x - r, y - r, x + r, y + r), tuple(int(v) for v in c))
    im = im + np.asarray(d.filter(ImageFilter.GaussianBlur(7)), float); soft = im[::-1, ::-1]; height = np.zeros((S, S))
    for _ in range(520):                                                         # drops on the window, each a small upside-down view
        r = g.gamma(1.5, 3.4) + 2; x, y = g.uniform(0, S), g.uniform(0, S); i, j = (slice(max(0, int(v - 2 * r)), int(v + 2 * r)) for v in (y, x)); yy, xx = np.mgrid[i.start:min(i.stop, S), j.start:min(j.stop, S)]
        b = np.clip(1 - ((xx - x) ** 2 + ((yy - y) / 1.18) ** 2) / r ** 2, 0, 1); height[i, j] = np.maximum(height[i, j], b)
    a = np.clip(height * 5, 0, 1); light = np.clip(np.gradient(height, axis=0) * 5 - np.gradient(height, axis=1) * 2, -1, 1)
    return mixed(im * .9, soft * 1.1 + 10, a * .55) + (light * 44)[..., None]


def picture_space(g):
    c, e = clouds(g, 3, 6), clouds(g, 4, 6); band = np.exp(-((Y - .5 - .55 * (X - .5) + .16 * (c - .5)) / .2) ** 2)
    im = np.full((S, S, 3), (7., 9, 22)) + band[..., None] * (c[..., None] ** 1.5 * (120, 70, 170) + e[..., None] ** 2.2 * (255, 120, 90) + (1 - c[..., None]) ** 2 * (20, 90, 150)); stars = np.zeros((S, S))
    stars[g.integers(0, S, 1500), g.integers(0, S, 1500)] = g.exponential(150, 1500); big = np.zeros((S, S)); big[g.integers(0, S, 46), g.integers(0, S, 46)] = 9000
    return im + np.stack([blurred(v, b) * k for v, b, k in ((stars, .9, 3), (big, 2.6, 1))]).sum(0)[..., None]


def picture_bowl(g):
    x, y = X - .5, Y - .5; r, a = np.hypot(x, y), np.arctan2(y, x); im = mixed((120, 78, 58), (58, 36, 32), clouds(g, 4, 4) * .6 + Y * .4); im *= (1 - .55 * np.exp(-((np.hypot(x - .03, y - .05) - .3) / .1) ** 2))[..., None]
    brass = mixed((96, 58, 22), (246, 200, 116), .5 + .5 * np.sin(2 * a + .9) * np.cos(a * 3 + r * 9)); hammer = clouds(g, 40, 2); inside = mixed((66, 38, 18), (222, 160, 76), np.clip(.5 + (y * .8 - x * .6) * 2.1 + .25 * (hammer - .5) + .07 * np.sin(r * 190), 0, 1))
    cut = lambda edge: np.clip((edge - r) * S / 2, 0, 1); im = mixed(im, brass * 1.05, cut(.385)); return glow(mixed(im, inside, cut(.345)), .4, .36, .1, (120, 90, 50))


def picture_piano(g):
    im = mixed((238, 228, 212), (176, 152, 134), np.clip(X * .7 + Y * .5, 0, 1)); w = 1 / 7
    edge = np.abs((X + .03) % w - w / 2) * 2 / w; im = mixed(im, (66, 50, 46), np.clip((edge - .955) * 40, 0, 1) * .85); im *= (1 - .10 * np.clip(((X + .03) % w) / w, 0, 1))[..., None]; shade = Image.new('L', (S, S)); keys = Image.new('L', (S, S)); a, b = ImageDraw.Draw(shade), ImageDraw.Draw(keys)
    for k in (0, 1, 3, 4, 5, 7): x = (k + 1) * w - .03; a.rounded_rectangle(((x - .02) * S, -40, (x + .075) * S, .645 * S), 14, 255); b.rounded_rectangle(((x - .044) * S, -40, (x + .044) * S, .6 * S), 12, 255)
    im = mixed(im, (70, 48, 44), np.asarray(shade.filter(ImageFilter.GaussianBlur(16)), float) / 255 * .6); im = mixed(im, mixed((34, 28, 32), (74, 60, 62), np.clip((Y - .3) * 2.6, 0, 1)), np.asarray(keys.filter(ImageFilter.GaussianBlur(1)), float) / 255)
    return glow(im, .82, .85, .4, (60, 26, 0))


def picture_guitar(g):
    x, y = X - .5, Y - .54; r = np.hypot(x, y); grain = clouds(g, 3, 3); fine = np.asarray(Image.fromarray(g.random((1, 210)).astype('f4')).resize((S, S), Image.BICUBIC)); im = mixed((214, 140, 72), (150, 84, 38), np.clip(.45 * fine + .5 * grain + .35 * Y - .15, 0, 1))
    for edge, thick, color in (.335, .007, (70, 34, 18)), (.312, .013, (238, 206, 150)), (.29, .006, (70, 34, 18)): im = mixed(im, color, np.clip((thick - np.abs(r - edge)) * S / 2, 0, 1) * .85)
    im = mixed(im, mixed((18, 9, 8), (66, 34, 20), np.clip(.4 + y * 1.6, 0, 1)), np.clip((.262 - r) * S / 2, 0, 1))
    for k in range(6): at = .295 + .082 * k; t = .0062 - .0006 * k; im = mixed(im, (40, 20, 12), np.exp(-((X - at - .012) / .009) ** 2) * .45); im = mixed(im, mixed((250, 240, 220), (170, 140, 110), np.clip((X - at) / t * .5 + .5, 0, 1)), np.clip((t - np.abs(X - at)) * S, 0, 1))
    return glow(im, .2, .15, .42, (52, 34, 10))


def picture_lofi(g):
    im = mixed((52, 42, 92), (240, 132, 104), np.clip(Y * 1.45, 0, 1)); im = glow(im, .66, .34, .05, (255, 220, 170), 1.3); im = glow(im, .66, .34, .2, (90, 60, 40)); city = paint(im); d = ImageDraw.Draw(city)
    for k, c in enumerate(((122, 76, 112), (74, 50, 92), (38, 30, 62))):
        x = -20
        while x < S:
            w = g.integers(50, 120); top = int((.46 + .09 * k + g.uniform(-.07, .07)) * S); d.rectangle((x, top, x + w, S), c)
            for i in range(x + 10, x + w - 12, 18):
                for j in range(top + 14, S, 26):
                    if g.random() < .3: d.rectangle((i, j, i + 7, j + 11), (255, 206, 132))
            x += w + 4
    for box in ((0, 0, S, 26), (0, 0, 26, S), (S - 26, 0, S, S), (S // 2 - 9, 0, S // 2 + 9, S)): d.rectangle(box, (30, 22, 40))
    d.rectangle((0, int(.8 * S), S, S), (58, 34, 44)); d.rectangle((0, int(.8 * S), S, int(.8 * S) + 8), (104, 62, 62)); d.rounded_rectangle((130, 560, 262, 700), 26, (236, 150, 112)); d.arc((236, 586, 306, 664), 270, 90, (236, 150, 112), 16); d.rectangle((130, 560, 262, 580), (250, 178, 140))
    for k, c in enumerate(((92, 150, 150), (224, 176, 104), (196, 92, 88))): d.rounded_rectangle((470 + 12 * k, 664 - 38 * k, 760 - 16 * k, 700 - 38 * k), 7, c)
    return glow(np.asarray(city, float), .24, .66, .2, (50, 30, 10))


ALL = {'forest': forest, 'rain': rain, 'lofi': lofi, 'piano': piano, 'guitar': guitar, 'bowl': bowl, 'space': space}


def make(name):
    seed = list(ALL).index(name) + 11; x = ALL[name](np.random.default_rng(seed)); x /= np.abs(x).max() * 1.12; x *= np.minimum(1, np.minimum(T, LONG - T) / .05)
    with tempfile.NamedTemporaryFile(suffix='.wav') as f:
        with wave.open(f.name, 'wb') as w: w.setnchannels(2); w.setsampwidth(2); w.setframerate(R); w.writeframes((x.T * 32767).astype('<i2').tobytes())
        said = subprocess.run(['ffmpeg', '-hide_banner', '-i', f.name, '-af', 'loudnorm=I=-20:TP=-2:LRA=20:print_format=json', '-f', 'null', '-'], capture_output=True, text=True).stderr; m = json.loads(said[said.rindex('{'):said.rindex('}') + 1])
        gain = min(-20 - float(m['input_i']), -2 - float(m['input_tp']))          # one straight step, so quiet passages stay quiet
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', f.name, '-map_metadata', '-1', '-fflags', '+bitexact', '-af', f'volume={gain:.2f}dB', '-c:a', 'libopus', '-b:a', '96k', RES / f'raw/focus_{name}.ogg'], check=True)
    im = paint(globals()[f'picture_{name}'](np.random.default_rng(seed))).resize((420, 420), Image.LANCZOS); at = RES / 'drawable-nodpi'
    im.save(at / f'focus_{name}.webp', quality=88); im.resize((105, 105), Image.LANCZOS).filter(ImageFilter.GaussianBlur(7)).save(at / f'focus_{name}_soft.webp', quality=92)
    im.resize((168, 168), Image.LANCZOS).filter(ImageFilter.GaussianBlur(2.2)).save(at / f'focus_{name}_hint.webp', quality=88); return f'{name}: {float(m["input_i"]):.1f} LUFS, {gain:+.1f} dB'


if __name__ == '__main__':
    for d in 'raw', 'drawable-nodpi': (RES / d).mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor(4) as pool: print(*pool.map(make, sys.argv[1:] or ALL), sep='\n')
