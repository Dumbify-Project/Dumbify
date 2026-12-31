#!/usr/bin/env python3
"""Fetches the engine behind Torrents, and checks that it is exactly the one we tried: jlibtorrent (MIT) around libtorrent (BSD).

It isn't kept in this repository, because it is large and already compiled. Its source is at
https://github.com/frostwire/frostwire-jlibtorrent and https://github.com/arvidn/libtorrent, for anyone who wants to build it
themself: put the two files next to this one. NOTICE.txt has the licenses, and ships with the app."""
import hashlib, sys, urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
FROM = 'https://github.com/frostwire/frostwire-jlibtorrent/releases/download/release%2F2.1.3.5/'
FILES = {'jlibtorrent-2.1.3.5.jar': 'fab28d84e88b8b691c9aaa1d2a19e1d12eea7dabd9b7644ca323a8319a818a9d', 'jlibtorrent-android-arm64-2.1.3.5.jar': 'fc67dc5870aacf47b61247f17b89f908d347de369feb172f42b1c58a4a558889'}


def good(f, want):
    return f.exists() and hashlib.sha256(f.read_bytes()).hexdigest() == want


def main():
    for name, want in FILES.items():
        f = HERE / name
        if good(f, want):
            continue
        part = f.with_suffix('.part')
        part.write_bytes(urllib.request.urlopen(urllib.request.Request(FROM + name, headers={'User-Agent': 'Dumbify'}), timeout=120).read())
        if not good(part, want):
            part.unlink()
            sys.exit(f'{name} is not the file it should be. Nothing was kept.')
        part.replace(f)
        print('fetched', name)


if __name__ == '__main__':
    main()
