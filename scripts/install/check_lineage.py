#!/usr/bin/env python3
"""Check a downloaded LineageOS build for the OnePlus 9 before it goes near the phone. Reads files only.

    check_lineage.py FOLDER     (the zip, boot/dtbo/vbmeta/vendor_boot images, and SHA256SUMS)

1. Every file matches the SHA-256 published by LineageOS.
2. The zip is signed with LineageOS's own key.
3. The separate boot images are the same ones the zip installs.
4. Which stock firmware the zip installs, and its anti-rollback version.

Needs the `openssl` command. lineageos_public_key.txt is from https://github.com/LineageOS/update_verifier.
"""
import bz2, hashlib, json, lzma, os, struct, subprocess, sys, tempfile, zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / 'restore'))
from official_checksums import fields
from restore_stock import FIRMWARE, digest, rollback_version


def signature_ok(path, kind):
    """Android signs everything but the zip comment. The comment holds a PKCS#7 block ending in the RSA signature.
    LineageOS currently signs with SHA-1, which is why the published SHA-256 is checked as well."""
    size = path.stat().st_size
    with open(path, 'rb') as f, tempfile.TemporaryDirectory() as t:
        f.seek(size - 6)
        start, magic, comment = struct.unpack('<HHH', f.read(6))
        if magic != 0xFFFF or not 6 + 256 < start <= comment:
            return False
        f.seek(size - 6 - 256)
        Path(t, 'sig').write_bytes(f.read(256))
        p = subprocess.Popen(['openssl', 'dgst', kind, '-verify', HERE / 'lineageos_public_key.txt', '-signature',
                              Path(t, 'sig')], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        f.seek(0)
        left = size - comment - 2
        while left and (chunk := f.read(min(left, 1 << 22))):
            p.stdin.write(chunk)
            left -= len(chunk)
        p.stdin.close()
        return p.wait() == 0


class Payload:
    def __init__(self, path):
        self.f = open(path, 'rb')
        with zipfile.ZipFile(path) as z:
            info = z.getinfo('payload.bin')
            assert info.compress_type == 0
            self.info = z.read('META-INF/com/android/metadata').decode()
        self.f.seek(info.header_offset + 26)
        start = info.header_offset + 30 + sum(struct.unpack('<HH', self.f.read(4)))
        self.f.seek(start)
        magic, _, length, sig = struct.unpack('>4sQQI', self.f.read(24))
        assert magic == b'CrAU'
        manifest = self.f.read(length)
        self.data = start + 24 + length + sig
        self.block, self.parts = 4096, {}
        for k, v in fields(manifest):
            if k == 3:
                self.block = v
            if k == 13:
                p = list(fields(v))
                new = dict(fields(dict(p)[7]))
                self.parts[dict(p)[1].decode()] = (new[1], new[2].hex(), [o for n, o in p if n == 8])

    def extract(self, name, path):
        size, sha, ops = self.parts[name]
        out = bytearray(size)
        for op in ops:
            o = list(fields(op))
            d = dict(o)
            kind = d.get(1, 0)
            extents = [dict(fields(v)) for k, v in o if k == 6]
            if kind in (6, 7):                       # zeroes, already there
                continue
            self.f.seek(self.data + d.get(2, 0))
            blob = self.f.read(d[3])
            blob = {0: bytes, 1: bz2.decompress, 8: lzma.decompress}[kind](blob)
            for e in extents:
                at, n = e.get(1, 0) * self.block, e[2] * self.block
                out[at:at + n], blob = blob[:n], blob[n:]
        out = bytes(out[:size])
        if hashlib.sha256(out).hexdigest() != sha:
            raise SystemExit(f'{name}: could not be extracted correctly')
        Path(path).write_bytes(out)


def main(folder):
    folder = Path(folder)
    sums = {n: h for h, n in (l.split() for l in (folder / 'SHA256SUMS').read_text().splitlines())}
    zips = [n for n in sums if n.endswith('-lemonade-signed.zip')]
    assert len(zips) == 1
    bad = []

    def say(ok, text):
        print('ok     ' if ok else 'PROBLEM', text)
        if not ok:
            bad.append(text)

    with ThreadPoolExecutor(4) as pool:
        signed = [pool.submit(signature_ok, folder / zips[0], k) for k in ('-sha1', '-sha256')]
        got = dict(zip(sums, pool.map(lambda n: digest(folder / n), sums)))
    for n in sums:
        say(got[n] == sums[n], f'checksum  {n}')
    say(any(s.result() for s in signed), 'signed by LineageOS')

    z = Payload(folder / zips[0])
    say('pre-device=OnePlus9' in z.info or 'lemonade' in z.info, 'made for the OnePlus 9')
    for n in ('boot', 'dtbo', 'vbmeta', 'vendor_boot'):
        say(z.parts[n][1] == sums[n + '.img'], f'{n}.img is the one inside the zip')
    print('\n' + '\n'.join(l for l in z.info.splitlines() if l.startswith(('pre-device', 'post-build', 'post-sdk', 'post-security'))))
    print('installs:', ' '.join(sorted(z.parts)))
    stock = json.loads((HERE.parent / 'restore/checksums-14.0.0.1902.json').read_text())
    same = [n for n in FIRMWARE if n in z.parts and z.parts[n][1] == stock[n][1]]
    print(f'firmware identical to stock 14.0.0.1902: {len(same)} of {len(FIRMWARE)}; '
          f'different: {[n for n in FIRMWARE if n in z.parts and n not in same]}; '
          f'not included: {[n for n in FIRMWARE if n not in z.parts]}')
    with tempfile.TemporaryDirectory() as t:
        found = {}
        for n in FIRMWARE:
            if n in z.parts:
                z.extract(n, os.path.join(t, n))
                if (v := rollback_version(os.path.join(t, n))) is not None:
                    found[n] = v
        print('anti-rollback versions:', found)
    if bad:
        sys.exit(f'{len(bad)} PROBLEMS. Do not install this build.')
    print('ALL GOOD')


if __name__ == '__main__':
    main(sys.argv[1])
