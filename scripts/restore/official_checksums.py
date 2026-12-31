#!/usr/bin/env python3
"""Read the checksums of all 43 partitions from OnePlus's own update file, without downloading the update.

    official_checksums.py 14.0.0.1902 > checksums-14.0.0.1902.json
"""
import json, struct, sys, urllib.request

BASE = 'https://android.googleapis.com/packages/ota-api/package/'
UPDATES = {'14.0.0.730': 'c54d15864ea2de35eac145b9dba6294d16d01e72.zip',
           '14.0.0.1902': 'ddccec9e99946f37668ae6b1d71394f85c81e9dd.zip'}


def fields(b):
    """Decode one level of a protobuf message."""
    def varint(i):
        n = s = 0
        while True:
            n |= (b[i] & 127) << s
            s += 7
            i += 1
            if b[i - 1] < 128:
                return n, i
    i = 0
    while i < len(b):
        key, i = varint(i)
        if key & 7 == 0:
            v, i = varint(i)
        else:
            n, i = {1: lambda: (8, i), 2: lambda: varint(i), 5: lambda: (4, i)}[key & 7]()
            v, i = b[i:i + n], i + n
        yield key >> 3, v


def main(build):
    def get(a, b):
        r = urllib.request.urlopen(urllib.request.Request(BASE + UPDATES[build], headers={'Range': f'bytes={a}-{b}'}),
                                   timeout=60)
        if r.status != 206:
            raise SystemExit('the server ignored the byte range')
        return r.read(), int(r.headers['Content-Range'].split('/')[1])
    total = get(0, 0)[1]
    tail = get(max(0, total - 66000), total - 1)[0]
    size, start = struct.unpack_from('<II', tail, tail.rindex(b'PK\5\6') + 12)
    index, i, files = get(start, start + size - 1)[0], 0, {}
    while index[i:i + 4] == b'PK\1\2':
        n, x, c = struct.unpack_from('<HHH', index, i + 28)
        files[index[i + 46:i + 46 + n].decode()] = struct.unpack_from('<I', index, i + 42)[0]
        i += 46 + n + x + c
    note = get(files['META-INF/com/android/metadata'], files['META-INF/com/android/metadata'] + 4000)[0].decode('latin1')
    if f'LE2115_{build}' not in note:
        raise SystemExit(f'this update is not LE2115 {build}')
    n, x = struct.unpack_from('<HH', get(files['payload.bin'], files['payload.bin'] + 29)[0], 26)
    p = files['payload.bin'] + 30 + n + x
    head = get(p, p + 23)[0]
    if head[:4] != b'CrAU':
        raise SystemExit('payload not found')
    manifest = get(p + 24, p + 23 + struct.unpack_from('>Q', head, 12)[0])[0]
    out = {}
    for f, v in fields(manifest):
        if f == 13:                       # one partition
            d = dict(fields(v))
            new = dict(fields(d[7]))      # its size and SHA-256 after the update
            out[d[1].decode()] = [new[1], new[2].hex()]
    json.dump(dict(sorted(out.items())), sys.stdout, indent=1)
    print()


if __name__ == '__main__':
    main(sys.argv[1])
