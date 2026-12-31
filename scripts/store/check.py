#!/usr/bin/env python3
"""Asks every source in the Store's list what it has now, and reads the key each file is signed with, without fetching the file.
It must be a key the list allows. Run this before adding or changing an app in DumbifyStore/res/raw/apps.json, and before a release.
Takes under a minute and a few hundred kilobytes. Usage: check.py [part of a name]"""
import concurrent.futures, hashlib, json, struct, sys, urllib.request
from pathlib import Path

LIST = Path(__file__).resolve().parents[2] / 'vendor-extra/apps/DumbifyStore/res/raw/apps.json'


def ask(url, part=None):
    head = {'User-Agent': 'Dumbify'} | ({'Range': 'bytes=%d-%d' % part} if part else {})
    return urllib.request.urlopen(urllib.request.Request(url, headers=head), timeout=30)


def piece(b, at=0):
    n = struct.unpack_from('<I', b, at)[0]
    return b[at + 4:at + 4 + n], at + 4 + n


def keys(url):
    """The signing block of an APK lies just before its table of contents, near the end."""
    with ask(url, (0, 0)) as r:
        url, size = r.geturl(), int(r.headers['Content-Range'].split('/')[1])
    tail = ask(url, (size - 66000, size - 1)).read()
    toc = struct.unpack_from('<I', tail, tail.rfind(b'PK\5\6') + 16)[0]
    foot = ask(url, (toc - 24, toc - 1)).read()
    if foot[8:] != b'APK Sig Block 42':
        raise ValueError('no signing block')
    block = ask(url, (toc - struct.unpack('<Q', foot[:8])[0] - 8, toc - 1)).read()
    at, out = 8, set()
    while at < len(block) - 24:
        n, kind = struct.unpack_from('<QI', block, at)
        value = block[at + 12:at + 8 + n]
        at += 8 + n
        if kind in (0x7109871a, 0xf05368c0, 0x1b93ad61):            # versions 2, 3 and 3.1
            signed = piece(piece(piece(value)[0])[0])[0]
            certs = piece(signed, piece(signed)[1])[0]
            out.add(hashlib.sha256(piece(certs)[0]).hexdigest())
    return size, out


def address(a):
    """The same choice as Shop.offer in the Store."""
    if a['from'] == 'signal':
        d = json.load(ask('https://updates.signal.org/android/latest.json'))
        return d['versionName'], d['url']
    if a['from'] != 'fdroid':
        return 'newest', a['from']
    d = json.load(ask('https://f-droid.org/api/v1/packages/' + a['id']))
    name = next(p['versionName'] for p in d['packages'] if p['versionCode'] == d['suggestedVersionCode'])
    codes = sorted((p['versionCode'] for p in d['packages'] if p['versionName'] == name), reverse=True)
    return name, f'https://f-droid.org/repo/{a["id"]}_{codes[min(a["rank"], len(codes) - 1)]}.apk'


def check(a):
    try:
        name, url = address(a)
        size, got = keys(url)
        return got and got <= set(a['keys']), f'{a["name"]} {name}, {size / 1e6:.0f} MB' + ('' if got <= set(a['keys']) else f': signed with {got}, which the list does not allow')
    except Exception as e:                                        # one source being down must not hide the others
        return False, f'{a["name"]}: {e!r}'


apps = [a for a in json.loads(LIST.read_text()) if len(sys.argv) < 2 or sys.argv[1].lower() in a['name'].lower()]
with concurrent.futures.ThreadPoolExecutor(5) as pool:
    results = list(pool.map(check, apps))
for good, words in results:
    print('ok      ' if good else 'PROBLEM ', words)
sys.exit(not all(g for g, _ in results))
