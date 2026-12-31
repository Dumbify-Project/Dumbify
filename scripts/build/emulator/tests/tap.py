#!/usr/bin/env python3
"""Taps what is on the emulator's screen by its words, one after the other: tap.py "New event" Save
   It waits up to five seconds for each to be there. tap.py -l lists the words there are. A number after a word, as in Save@2, waits that many seconds after it."""
import os, re, subprocess, sys, time

ADB = [os.environ.get('ANDROID_HOME', os.path.expanduser('~/Library/Android/sdk')) + '/platform-tools/adb', '-s', 'emulator-' + os.environ.get('PORT', '5582')]


def words():
    xml = subprocess.run([*ADB, 'exec-out', 'uiautomator dump /dev/tty'], capture_output=True, text=True, timeout=20).stdout
    for node in re.findall(r'<node[^>]*>', xml):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', node).groups())
        said = {m for m in re.findall(r'(?: text|content-desc|hint)="([^"]+)"', node)}
        if said:
            yield (x1 + x2) // 2, (y1 + y2) // 2, said


if sys.argv[1:] == ['-l']:
    for x, y, said in words():
        print(x, y, ' / '.join(sorted(said)))
    sys.exit()
for want in sys.argv[1:]:
    want, _, rest = want.partition('@')
    until = time.time() + 5             # between two pages Android sometimes has nothing to read out for a moment
    while True:
        there = list(words())
        hits = [(x, y) for x, y, said in there if want in said]
        if hits:
            break
        if time.time() > until:
            sys.exit(f'"{want}" is not on the screen. There is: ' + (', '.join(' / '.join(sorted(said)) for _, _, said in there) or 'nothing'))
    subprocess.run([*ADB, 'shell', f'input tap {hits[-1][0]} {hits[-1][1]}; sleep {rest or 1}'], timeout=30)
