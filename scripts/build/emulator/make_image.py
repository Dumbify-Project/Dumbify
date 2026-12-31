#!/usr/bin/env python3
"""Make an emulator disk that runs the real LineageOS build for the phone, on a Mac.

    make_image.py LINEAGE_ZIP FOLDER

Takes system, system_ext and product from the official LineageOS zip and puts them in a copy of the Android SDK's own
emulator image, which keeps its drivers (vendor). Needs the SDK image "system-images;android-37.0;default;arm64-v8a".

A few values made for the phone would stop it starting, so they are changed in the copy: the kernel version LineageOS claims
for the phone, the camera profile's path, and two switches that allow debugging. Each is swapped for text of equal length,
and every other byte is checked against the original afterwards.
"""
import hashlib, os, struct, subprocess, sys, zlib
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path[:0] = [str(ROOT / 'scripts/install'), str(ROOT / 'scripts/restore')]
sys.dont_write_bytecode = True
from check_lineage import Payload, fields

IMAGE = Path(os.environ.get('ANDROID_HOME', Path.home() / 'Library/Android/sdk')) / 'system-images/android-37.0/default/arm64-v8a'
PARTS = 'system', 'system_ext', 'product'
MB = 1 << 20
SPARE = 3 << 30                         # room for `adb remount` to keep changes in
EDITS = {b'ro.bpf.kver_override=5.10.239': b'ro.bpf.kver_override=6.12.081',
         b'/vendor/etc/media_profiles_vendor.xml': b'/vendor/etc///media_profiles_V1_0.xml',
         b'\nro.debuggable=0\n': b'\nro.debuggable=1\n',
         b'\nro.adb.secure=1\n': b'\nro.adb.secure=0\n'}
assert all(len(a) == len(b) for a, b in EDITS.items())


def edit(data):
    for a, b in EDITS.items():
        data = data.replace(a, b)
    return data


def unpack(payload, name, out, pool):
    """Like Payload.extract, but on every core and straight to disk."""
    import bz2, lzma
    size, sha, ops = payload.parts[name]
    path = out / f'{name}.img'
    if path.exists() and path.stat().st_size == size and hashlib.file_digest(open(path, 'rb'), 'sha256').hexdigest() == sha:
        return path
    to = os.open(path, os.O_RDWR | os.O_CREAT | os.O_TRUNC)
    os.ftruncate(to, size)

    def one(raw):
        o = list(fields(raw))
        d = dict(o)
        if d.get(1, 0) in (6, 7):
            return
        data = os.pread(payload.f.fileno(), d[3], payload.data + d.get(2, 0))
        data = {0: bytes, 1: bz2.decompress, 8: lzma.decompress}[d.get(1, 0)](data)
        for e in (dict(fields(v)) for k, v in o if k == 6):
            n = e[2] * payload.block
            os.pwrite(to, data[:n], e.get(1, 0) * payload.block)
            data = data[n:]
    list(pool.map(one, ops))
    os.close(to)
    if hashlib.file_digest(open(path, 'rb'), 'sha256').hexdigest() != sha:
        raise SystemExit(f'{name}: could not be unpacked correctly')
    return path


def gpt(f):
    f.seek(512)
    head = f.read(92)
    assert head[:8] == b'EFI PART'
    lba, count, size = struct.unpack('<QII', head[72:88])
    f.seek(lba * 512)
    table = f.read(count * size)
    found = {}
    for i in range(count):
        e = table[i * size:(i + 1) * size]
        a, b = struct.unpack('<QQ', e[32:48])
        if a:
            found[e[56:128].decode('utf-16le').rstrip('\0')] = (a * 512, (b - a + 1) * 512, i)
    return found, bytearray(head), bytearray(table), lba, size


def layout(f, base):
    """The list of partitions inside `super` (liblp format)."""
    f.seek(base + 4096)
    geometry = f.read(52)
    assert struct.unpack('<I', geometry[:4])[0] == 0x616c4467
    limit, slots = struct.unpack('<II', geometry[40:48])
    f.seek(base + 12288)
    b = bytearray(f.read(limit))
    head = struct.unpack('<I', b[8:12])[0]
    tables = [struct.unpack('<III', b[80 + 12 * i:92 + 12 * i]) for i in range(4)]
    row = lambda t, i: head + tables[t][0] + i * tables[t][2]
    parts = [(b[row(0, i):row(0, i) + 36].rstrip(b'\0').decode(), struct.unpack('<I', b[row(0, i) + 40:row(0, i) + 44])[0])
             for i in range(tables[0][1])]
    extents = [struct.unpack('<QIQI', b[row(1, i):row(1, i) + 24]) for i in range(tables[1][1])]
    return b, head, row, parts, extents, limit, slots


def build(images, out):
    disk = out / 'system.img'
    subprocess.run(['cp', IMAGE / 'system.img', disk], check=True)
    with open(disk, 'r+b') as f:
        parts, head, table, lba, entry = gpt(f)
        base = parts['super'][0]
        b, hs, row, names, extents, limit, slots = layout(f, base)
        keep = {}
        for name, x in names:
            if name not in images:
                f.seek(base + extents[x][2] * 512)
                keep[name] = f.read(extents[x][0] * 512)
        f.truncate(base + MB)                        # empty first: zero blocks below are skipped, not written
        f.truncate(base + (8 << 30))
        at = MB
        for name, x in names:
            f.seek(base + at)
            if name in images:
                size = images[name].stat().st_size
                with open(images[name], 'rb') as r:
                    while c := r.read(MB):
                        c = edit(c)
                        f.seek(len(c), 1) if not any(c) else f.write(c)
            else:
                size = len(keep[name])
                f.write(keep[name])
            struct.pack_into('<QIQI', b, row(1, x), size // 512, 0, at // 512, 0)
            at = (at + size + MB - 1) // MB * MB
        end = at + SPARE
        struct.pack_into('<Q', b, row(2, 1) + 40, end)
        struct.pack_into('<Q', b, row(3, 0) + 16, end)
        tables_size = struct.unpack('<I', b[44:48])[0]
        b[48:80] = hashlib.sha256(b[hs:hs + tables_size]).digest()
        b[12:44] = bytes(32)
        b[12:44] = hashlib.sha256(b[:hs]).digest()
        for k in range(slots * 2):
            f.seek(base + 12288 + k * limit)
            f.write(b)
        f.truncate(base + end + MB)
        # The outer partition table: a bigger `super`, and its backup copy at the new end of the disk.
        last = (base + end + MB) // 512
        struct.pack_into('<Q', table, parts['super'][2] * entry + 40, (base + end) // 512 - 1)
        for me, other, where in ((1, last - 1, lba), (last - 1, 1, last - 33)):
            h = bytearray(head)
            struct.pack_into('<QQ', h, 24, me, other)
            struct.pack_into('<Q', h, 48, last - 34)
            struct.pack_into('<Q', h, 72, where)
            struct.pack_into('<I', h, 88, zlib.crc32(table))
            h[16:20] = bytes(4)
            struct.pack_into('<I', h, 16, zlib.crc32(h))
            f.seek(where * 512)
            f.write(table)
            f.seek(me * 512)
            f.write(h)
        f.seek(parts['vbmeta'][0] + 120)             # turn boot verification off, as `adb disable-verity` does
        f.write(struct.pack('>I', 3))
    return disk


def check(disk, images):
    with open(disk, 'rb') as f:
        base = gpt(f)[0]['super'][0]
        _, _, _, names, extents, _, _ = layout(f, base)
        for name, x in names:
            if name in images:
                f.seek(base + extents[x][2] * 512)
                with open(images[name], 'rb') as r:
                    while c := r.read(MB):
                        if f.read(len(c)) != edit(c):
                            raise SystemExit(f'{name} in the new disk differs from LineageOS')


def main(source, out):
    out = Path(out)
    (out / 'unpacked').mkdir(parents=True, exist_ok=True)
    payload = Payload(source)
    with ThreadPoolExecutor() as pool:
        images = {n: unpack(payload, n, out / 'unpacked', pool) for n in PARTS}
    disk = build(images, out)
    check(disk, images)
    for f in IMAGE.iterdir():
        if f.name != 'system.img':
            subprocess.run(['cp', '-R', f, out / f.name], check=True)
    print(f'Ready: {disk}')


if __name__ == '__main__':
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
