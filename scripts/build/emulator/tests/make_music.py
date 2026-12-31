#!/usr/bin/env python3
"""Makes a small pretend music library, with names, covers and all: make_music.py FOLDER [ALBUMS]. Every song is a few seconds of a tone. Needs ffmpeg."""
import colorsys, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

to, count = Path(sys.argv[1]), int(sys.argv[2]) if len(sys.argv) > 2 else 12
WHO = ['The Quiet Hours', 'Marlow Finch', 'Élodie Vane', 'North Pier', 'Saltwater Choir', 'June & the Lanterns']
ONE, TWO = 'Amber Blue Cedar Distant Early Falling Golden Hollow Island Juniper Kindred Lantern Morning Northern Open Paper Quiet River Silver Tidal Under Velvet Winter Yellow Zephyr'.split(), 'Light Road Letters Garden Weather Rooms Signal Song Harbor Mile'.split()


def ff(*a):
    subprocess.run(['ffmpeg', '-v', 'error', '-y', *map(str, a)], check=True)


def album(n):
    name, who, d = f'{ONE[n * 7 % 25]} {TWO[n * 3 % 10]}', WHO[n % 6], to / f'Album {n + 1:02}'
    d.mkdir(parents=True, exist_ok=True)
    cover = d / 'cover.jpg'
    a, b = ('0x%02x%02x%02x' % tuple(int(255 * v) for v in colorsys.hsv_to_rgb((n * .137 + o) % 1, .55, l)) for o, l in ((0, .85), (.09, .35)))
    if n != 5:                                                  # one has no cover
        ff('-f', 'lavfi', '-i', f'gradients=s=800x800:c0={a}:c1={b}:x0=0:y0=0:x1=800:y1=800:d=1:r=1', '-frames:v', 1, cover)
    for i in range(5):
        k, long = n * 5 + i, 400 if n == 1 and i == 0 else 9 + (n + i) % 6
        title = f'{ONE[k * 11 % 25]} {TWO[(k * 7 + n) % 10]}' + (' (A Name Far Too Long to Fit on One Line of a Phone)' if k == 3 else '')
        art = ['-i', cover, '-map', '0:a', '-map', '1:v', '-c:v', 'copy', '-disposition:v', 'attached_pic'] if n != 5 else []
        ff('-f', 'lavfi', '-i', f'sine=f={220 + 20 * k % 600}:d={long}', *art, '-af', 'volume=.2', '-c:a', 'libmp3lame', '-b:a', '64k', '-id3v2_version', 3,
           '-metadata', f'title={title}', '-metadata', f'artist={who}', '-metadata', f'album={name}', '-metadata', f'track={i + 1}', '-metadata', f'date={2010 + n}', d / f'{i + 1:02} {title.split(" (")[0]}.mp3')
    cover.unlink(missing_ok=True)


with ThreadPoolExecutor(6) as pool:
    list(pool.map(album, range(count)))
(to / 'Album 01/99 Broken.mp3').write_bytes(b'ID3' + bytes(4000))
