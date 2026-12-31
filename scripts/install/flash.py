#!/usr/bin/env python3
"""Put a folder of partition images on the OnePlus 9: Dumbify's (make_phone_images.py), or LineageOS's own to go back.

    flash.py FOLDER            check everything and say what would be done. Changes nothing
    flash.py FOLDER --flash    do it

The phone has to run LineageOS already and be in fastbootd: from the bootloader, `fastboot reboot fastboot`.
Only product, system and system_ext are written, never the firmware, the bootloader or the owner's data.
"""
import argparse, hashlib, os, re, subprocess
from pathlib import Path

FASTBOOT = os.environ.get('FASTBOOT', str(Path.home() / 'Library/Android/sdk/platform-tools/fastboot'))
PARTS = 'system_ext', 'system', 'product'


def stop(why):
    raise SystemExit(f'STOPPED, nothing was changed: {why}')


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('folder', type=Path)
    a.add_argument('--flash', action='store_true')
    a = a.parse_args()

    want = dict(reversed(l.split()) for l in (a.folder / 'SHA256SUMS').read_text().splitlines())
    for p in PARTS:
        with open(a.folder / f'{p}.img', 'rb') as f:
            if hashlib.file_digest(f, 'sha256').hexdigest() != want.get(f'{p}.img'):
                stop(f'{p}.img is not what SHA256SUMS says')
    print('the images are whole')

    phones = [l.split()[0] for l in subprocess.run([FASTBOOT, 'devices'], capture_output=True, text=True, timeout=20).stdout.splitlines() if l.strip()]
    if len(phones) != 1:
        stop(f'{len(phones)} phones in fastboot, and it has to be one')
    fb = lambda *c, limit=30: subprocess.run([FASTBOOT, '-s', phones[0], *c], capture_output=True, text=True, timeout=limit)

    def get(name):
        r = fb('getvar', name)
        m = re.search(rf'^(?:\(bootloader\) )?{re.escape(name)}: *(.*)$', r.stdout + r.stderr, re.M)
        return m[1].strip() if m else ''

    if get('is-userspace') != 'yes':
        stop('the phone is in the bootloader, not in fastbootd. Run: fastboot reboot fastboot')
    product = get('product')
    if product not in ('lemonade', 'OnePlus9'):
        stop(f'this phone calls itself "{product}", not a OnePlus 9')
    if get('unlocked') != 'yes':
        stop('the bootloader is locked')
    # A fresh install finishes writing itself after its first start. Until then the partitions aren't really there yet.
    if get('snapshot-update-status') not in ('none', ''):
        stop('LineageOS is still finishing its install. Start the phone normally, wait a few minutes, and try again')
    slot = get('current-slot')
    if slot not in ('a', 'b'):
        stop('the phone does not say which half it uses')
    for p in PARTS:
        size = get(f'partition-size:{p}_{slot}')
        need = (a.folder / f'{p}.img').stat().st_size
        if not size or int(size, 16) != need:
            stop(f'{p}_{slot} has {size or "an unknown"} bytes, the image {need:#x}. This is another LineageOS build than the images were made from')
    print(f'the phone is the right one, in fastbootd, and all three partitions of half {slot} fit exactly')
    if not a.flash:
        print('Would write: ' + ', '.join(f'{p}_{slot}' for p in PARTS) + '. Run again with --flash to do it.')
        return
    for p in PARTS:
        print(f'writing {p}_{slot} ...', flush=True)
        r = fb('flash', f'{p}_{slot}', str(a.folder / f'{p}.img'), limit=900)
        if r.returncode:
            raise SystemExit(f'{r.stderr[-1500:]}\n{p}_{slot} was not written. Leave the phone connected, do not restart it, and run the same command again: it starts over safely.')
    print('ALL DONE')


if __name__ == '__main__':
    main()
