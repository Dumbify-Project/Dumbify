#!/usr/bin/env python3
"""Refresh the shipped blocked-domain lists from StevenBlack/hosts (MIT licence), at a fixed release.

    python3 scripts/build/update_blocklists.py 3.16.140

ads.txt gets ad, tracker and malware domains. social.txt gets social media. The upstream main list also holds some social
domains, so those are moved out of ads.txt: social media blocking is off by default, and "ads" must not break it.
"""
import re, sys, urllib.request
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / 'vendor-extra/blocklists'
BASE = 'https://raw.githubusercontent.com/StevenBlack/hosts/{}/{}'


def domains(tag, path):
    text = urllib.request.urlopen(BASE.format(tag, path), timeout=30).read().decode()
    found = {m[1].lower() for m in re.finditer(r'^0\.0\.0\.0\s+(\S+)', text, re.M)}
    return {d for d in found if re.fullmatch(r'[a-z0-9_-]+(\.[a-z0-9_-]+)+', d) and not re.fullmatch(r'[\d.]+', d)}


def main(tag):
    everything_social = domains(tag, 'alternates/social-only/hosts')
    ads = domains(tag, 'hosts') - everything_social
    social = {d for d in everything_social if 'whatsapp' not in d}      # messaging, not a feed
    for name, what, found in (('ads', 'Ads, trackers and malware', ads), ('social', 'Social media', social)):
        head = (f'# {what}: {len(found)} domains. Switch: Settings, Dumbify.\n'
                f'# From StevenBlack/hosts {tag}, MIT licence, Copyright (c) Steven Black. Made by scripts/build/update_blocklists.py.\n')
        (OUT / f'{name}.txt').write_text(head + '\n'.join(sorted(found, key=lambda d: d.split('.')[::-1])) + '\n')
        print(name, len(found))


if __name__ == '__main__':
    main(sys.argv[1])
