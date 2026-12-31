#!/usr/bin/env python3
"""Compile one Dumbify app and install it on any emulator, also one with plain Android: one_app.py DumbifyMusic --serial emulator-5584

For what LineageOS can't do in the emulator, such as playing sound. There an app can't see the wallpaper, so its glass is plain."""
import argparse, sys, tempfile
from pathlib import Path

sys.dont_write_bytecode = True
import try_layer as t

a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
a.add_argument('app', choices=t.APPS)
a.add_argument('--serial', default='emulator-5584')
a = a.parse_args()
if not a.serial.startswith('emulator-'):
    raise SystemExit('Only for emulators.')
with tempfile.TemporaryDirectory() as d:
    work = Path(d)
    stubs = work / 'stubs'
    t.run(Path(t.os.environ.get('JAVA_HOME', '/usr')) / 'bin/javac', '--release', 17, '-d', stubs, *(t.HERE / 'stubs').rglob('*.java'), '-cp', t.JAR)
    print(t.run(t.SDK / 'platform-tools/adb', '-s', a.serial, 'install', '-r', '-g', t.app(a.app, stubs, work)).strip())
