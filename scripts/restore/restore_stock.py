#!/usr/bin/env python3
"""Put stock OxygenOS 14 back on a OnePlus 9 LE2115 that runs LineageOS or Dumbify.

    restore_stock.py --images DIR --checksums FILE            dry run (default): checks files, prints the plan
    restore_stock.py --images DIR --checksums FILE --phone    dry run that also reads (never changes) a phone in fastbootd
    restore_stock.py --images DIR --checksums FILE --flash    the real thing. ERASES THE PHONE.

Read README.md in this folder first. The bootloader stays unlocked; never relock it.

The method (rebuild `super`, recreate my_company and my_preload) was worked out by
https://github.com/fexxdev/oneplus9-oxygenos-restore (MIT). This is a separate implementation.
"""
import argparse, hashlib, json, os, re, struct, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

# The complete partition list of an OxygenOS 14 update for LE2115. Anything else is refused, never skipped.
FIRMWARE = ('abl aop bluetooth cpucp devcfg dsp engineering_cdt featenabler hyp imagefv keymaster modem multiimgoem '
            'oplus_sec oplusstanvbk qupfw qweslicstore shrm splash tz uefisecapp xbl xbl_config').split()
BOOT = 'boot vendor_boot dtbo vbmeta vbmeta_system vbmeta_vendor vm-bootsys'.split()
LOGICAL = ('system system_ext product vendor odm my_product my_engineering my_stock my_carrier my_region my_bigball '
           'my_heytap my_manifest').split()
# OxygenOS refuses to boot without these, and no update file contains them.
MISSING = ['my_company', 'my_preload']
PRODUCTS = {'lahaina', 'lemonade', 'OnePlus9'}
SUPER_SIZE = 11190403072
# LineageOS 24.0 installs this build's firmware. Going below it is a firmware downgrade.
LINEAGE_FIRMWARE = '14.0.0.1902'


class Stop(Exception):
    pass


# ---------- images ----------

def crc32c(data):
    crc = 0xFFFFFFFF
    for byte in data:
        crc ^= byte
        for _ in range(8):
            crc = (crc >> 1) ^ (0x82F63B78 if crc & 1 else 0)
    return crc


def erofs_checksum(d):
    """Checksum of an erofs superblock: the first block from offset 1024, with the checksum field zeroed."""
    body = bytearray(d[1024:1 << d[1036]])
    body[4:8] = bytes(4)
    return crc32c(body)


def check_erofs(d, name):
    magic, stored, features = struct.unpack_from('<III', d, 1024)
    if magic != 0xE0F5E1E2:
        raise Stop(f'{name}: not an erofs image')
    if features & 1 and stored != erofs_checksum(d):
        raise Stop(f'{name}: erofs checksum is wrong')


def make_stub(carrier, name):
    """Turn the empty my_carrier image into an equally empty image called `name` (same length, so nothing moves)."""
    old, new = b'my_carrier', name.encode()
    if len(old) != len(new):
        raise Stop(f'{name}: must be as long as my_carrier')
    if b'ro.oplus.image.my_carrier.type=empty' not in carrier:
        raise Stop('my_carrier is not an empty image in this build, so it cannot be used as a template')
    check_erofs(carrier, 'my_carrier')
    d = bytearray(carrier.replace(old, new))
    if struct.unpack_from('<I', d, 1032)[0] & 1:
        struct.pack_into('<I', d, 1028, erofs_checksum(d))
    check_erofs(d, name)
    return bytes(d)


def rollback_version(path):
    """Highest anti-rollback version in a signed Qualcomm image, or None if the file has no such record."""
    d, pos, best = Path(path).read_bytes(), 0, None
    while (e := d.find(b'\x7fELF', pos)) >= 0:
        pos = e + 4
        try:
            wide = d[e + 4] == 2
            table, = struct.unpack_from('<Q' if wide else '<I', d, e + (32 if wide else 28))
            size, count = struct.unpack_from('<HH', d, e + (54 if wide else 42))
            for k in range(count if count < 200 else 0):
                p = e + table + k * size
                flags, = struct.unpack_from('<I', d, p + (4 if wide else 24))
                off, = struct.unpack_from('<Q' if wide else '<I', d, p + (8 if wide else 4))
                if flags >> 24 & 7 != 2:
                    continue
                head = struct.unpack_from('<12I', d, e + off)
                if head[1] != 6:            # only header version 6 is understood
                    continue
                at = e + off + 48
                for length in head[10:12]:  # Qualcomm's record, then the phone maker's
                    if length == 120:
                        best = max(best or 0, struct.unpack_from('<I', d, at + 116)[0])
                    at += length
        except struct.error:
            pass
    return best


def prepare(images, checksums, work, originals):
    """Unpack every image, compare it with OnePlus's checksum, and return {partition: (path, size)}."""
    want = json.loads(Path(checksums).read_text())
    expected = set(FIRMWARE + BOOT + LOGICAL)
    if set(want) != expected:
        raise Stop(f'the checksum list does not match an OxygenOS 14 update: {sorted(set(want) ^ expected)}')
    os.makedirs(work, exist_ok=True)

    def unpack(item):
        name, (size, sha) = item
        path = os.path.join(work, name + '.img')
        if not (os.path.exists(path) and digest(path) == sha):
            source = os.path.join(images, name + '.img.zst')
            if not os.path.exists(source):
                raise Stop(f'missing file: {source}')
            subprocess.run(['zstd', '-dqf', '-o', path, '--', source], check=True)
            if digest(path) != sha:
                raise Stop(f'{name}: does not match the official checksum')
        if os.path.getsize(path) != size:
            raise Stop(f'{name}: wrong size')
        return name, (path, size)
    with ThreadPoolExecutor(4) as pool:
        out = dict(pool.map(unpack, sorted(want.items())))
    print(f'{len(out)} images match the official checksums')
    carrier = Path(out['my_carrier'][0]).read_bytes()
    for name in MISSING:
        saved = os.path.join(originals, name + '.img') if originals else ''
        if saved:
            data = Path(saved).read_bytes()
            check_erofs(data, name)
            print(f'{name}: using the original saved from this phone')
        else:
            data = make_stub(carrier, name)
            print(f'{name}: using an empty image made from my_carrier')
        path = os.path.join(work, name + '.img')
        Path(path).write_bytes(data)
        out[name] = (path, len(data))
    total = sum(out[n][1] for n in LOGICAL + MISSING)
    if total > SUPER_SIZE * 0.98:
        raise Stop(f'the system images ({total} bytes) do not fit in the phone')
    return out


def digest(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        while chunk := f.read(1 << 22):
            h.update(chunk)
    return h.hexdigest()


# ---------- phone ----------

class Fastboot:
    def __init__(self, tool, serial=None):
        self.cmd = [tool] + (['-s', serial] if serial else [])

    def run(self, *args, timeout=900):
        try:
            p = subprocess.run(self.cmd + list(args), stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                               errors='replace', timeout=timeout)
        except subprocess.TimeoutExpired:
            return 1, 'timed out'
        return p.returncode, p.stdout

    def var(self, name):
        _, out = self.run('getvar', name, timeout=20)
        m = re.search(rf'^(?:\(bootloader\) )?{re.escape(name)}: *(.*)$', out, re.M)
        return m.group(1).strip() if m else ''

    def logical(self):
        code, out = self.run('getvar', 'all', timeout=60)
        if code:
            raise Stop('could not list the partitions on the phone')
        return sorted(set(re.findall(r'is-logical:([^:\s]+): *yes', out)))

    def must(self, *args, tries=1):
        for n in range(tries):
            code, out = self.run(*args)
            if code == 0:
                return out
            print(f'  attempt {n + 1} of {tries} failed: {out.strip()[-300:]}')
            time.sleep(3 if n + 1 < tries else 0)
        raise Stop(f'failed: fastboot {" ".join(args)}\nDo not reboot. Leave the phone as it is and read README.md, '
                   '"If it stops halfway". The command can be run again.')


def read_phone(fb, images):
    """Refuse to continue unless this is an unlocked OnePlus 9 in fastbootd with every partition we expect."""
    _, out = fb.run('devices', timeout=20)
    if len(re.findall(r'\S+\s+fastboot', out)) != 1:
        raise Stop('expected exactly one phone in fastboot mode')
    if fb.var('is-userspace') != 'yes':
        raise Stop('the phone is in the bootloader, not in fastbootd. Run: fastboot reboot fastboot')
    if (product := fb.var('product')) not in PRODUCTS:
        raise Stop(f'this does not look like a OnePlus 9 (it says "{product}")')
    if (unlocked := fb.var('unlocked')) and unlocked != 'yes':
        raise Stop('the bootloader is locked')
    slot = fb.var('current-slot')
    if slot not in ('a', 'b'):
        raise Stop(f'unknown slot "{slot}"')
    for name in FIRMWARE + BOOT:
        for s in 'ab':
            size = fb.var(f'partition-size:{name}_{s}')
            if not size:
                raise Stop(f'the phone has no partition {name}_{s}')
            if int(size, 16) < images[name][1]:
                raise Stop(f'{name}_{s} is too small for its image')
    return slot


def plan(images, slot, existing):
    """Every command, in order. The slot in use is written last, so one complete set of firmware always exists."""
    other = 'b' if slot == 'a' else 'a'
    steps = []
    for s in (other, slot):
        steps += [('flash', f'{n}_{s}', images[n][0]) for n in FIRMWARE + BOOT]
    steps += [('delete-logical-partition', n) for n in existing]
    for n in LOGICAL + MISSING:
        steps.append(('create-logical-partition', f'{n}_{slot}', str(images[n][1])))
    for n in LOGICAL + MISSING:
        steps.append(('flash', f'{n}_{slot}', images[n][0]))
    return steps + [('set_active', slot), ('erase', 'metadata'), ('erase', 'userdata')]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--images', required=True, help='folder of .img.zst files, named after the build')
    ap.add_argument('--checksums', required=True, help='official checksums for the same build')
    ap.add_argument('--work', help='where to unpack (about 7 GB). Default: "unpacked" next to the images')
    ap.add_argument('--originals', help='folder with my_company.img and my_preload.img saved from this phone')
    ap.add_argument('--older-firmware', action='store_true', help='allow firmware older than what LineageOS installs')
    ap.add_argument('--fastboot', default='fastboot')
    ap.add_argument('--serial')
    mode = ap.add_mutually_exclusive_group()
    mode.add_argument('--phone', action='store_true', help='dry run, but also read the phone')
    mode.add_argument('--flash', action='store_true', help='erase the phone and restore stock')
    a = ap.parse_args(argv)

    folder = os.path.abspath(a.images)
    if not re.search(r'LE2115_14\.0\.0\.\d+$', folder):
        raise Stop('the image folder must be named after its LE2115 OxygenOS 14 build')
    build = folder.rsplit('_', 1)[1]
    images = prepare(folder, a.checksums, a.work or folder + '-unpacked', a.originals)

    versions = {n: v for n in FIRMWARE if (v := rollback_version(images[n][0])) is not None}
    print(f'firmware anti-rollback version: {max(versions.values(), default="not found")} '
          f'(read from {len(versions)} images)')
    if int(build.rsplit('.', 1)[1]) < int(LINEAGE_FIRMWARE.rsplit('.', 1)[1]):
        print(f'WARNING: build {build} has older firmware than LineageOS 24.0 installs ({LINEAGE_FIRMWARE}). '
              'A firmware downgrade can make a phone unusable.')
        if a.flash and not a.older_firmware:
            raise Stop(f'use build {LINEAGE_FIRMWARE}, or read README.md before adding --older-firmware')

    fb = Fastboot(a.fastboot, a.serial)
    if a.phone or a.flash:
        slot = read_phone(fb, images)
        existing = fb.logical()
        print(f'phone checked: slot {slot}, {len(existing)} system partitions to replace')
    else:
        slot, existing = 'a', []
        print('no phone read: slot "a" is assumed, and existing system partitions are not listed')
    steps = plan(images, slot, existing)

    if not a.flash:
        for s in steps:
            print('  would run: fastboot', *s)
        print(f'DRY RUN. {len(steps)} steps, nothing was changed.')
        return
    print('\nThis erases everything on the phone and cannot be undone.')
    if input('Type ERASE to continue: ') != 'ERASE':
        raise Stop('cancelled, nothing was changed')
    fb.run('snapshot-update', 'cancel')  # fails harmlessly when no update is pending
    for n, s in enumerate(steps, 1):
        print(f'[{n}/{len(steps)}] {" ".join(s[:2])}', flush=True)
        fb.must(*s, tries=3 if s[0] == 'flash' else 1)
    print('\nWritten. Now follow "After flashing" in README.md: a real reboot, then erase again from recovery.')


if __name__ == '__main__':
    try:
        main()
    except Stop as e:
        sys.exit(f'STOPPED: {e}')
