#!/usr/bin/env python3
"""Fetches each app's own logo and gives them all one shape, for the Store: DumbifyStore/res/drawable-nodpi/logo_*.webp.
They ship with the Store, so that looking through it asks nobody for pictures. Needs Pillow. Run it after adding an app."""
import io, json, re, sys, urllib.request
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw

STORE = Path(__file__).resolve().parents[2] / 'vendor-extra/apps/DumbifyStore/res'
OUT = STORE / 'drawable-nodpi'
SIZE = 168
# Not on F-Droid's page, or only a stand-in there.
FROM = {'org.thoughtcrime.securesms': 'https://raw.githubusercontent.com/signalapp/Signal-Android/main/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png',
        'com.whatsapp': 'https://web.whatsapp.com/apple-touch-icon.png',
        'net.programmierecke.radiodroid2': 'https://raw.githubusercontent.com/segler-alex/RadioDroid/master/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png'}
# Round logos get a tile in their own color. The rest of what has no background of its own lies on white.
TILE = {'org.thoughtcrime.securesms': '#3b45fd', 'com.nextcloud.client': '#0a8ed9', 'com.github.catfriend1.syncthingfork': '#1f9fd0', 'com.unicornsonlsd.finamp': None}

# A lot of air around the sign.
LARGER = {'com.whatsapp': 1.45, 'io.element.android.x': 1.14}


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 Dumbify'}), timeout=30).read()


def source(app):
    if app in FROM:
        return FROM[app]
    page = get(f'https://f-droid.org/en/packages/{app}/').decode()
    tag = next(t for t in re.findall(r'<img[^>]*>', page) if 'package-icon' in t)
    return 'https://f-droid.org' + re.search(r'src="(?:https://f-droid.org)?([^"]+)"', tag)[1]


def shape(app, raw):
    logo = Image.open(io.BytesIO(raw)).convert('RGBA')
    logo = logo.crop(logo.getchannel('A').point(lambda a: 255 if a > 200 else 0).getbbox())
    wide = max(logo.size)
    solid = sum(logo.getchannel('A').histogram()[200:]) / (logo.width * logo.height)
    square = solid > .93 and min(logo.size) > wide * .96
    color = TILE.get(app) or '#ffffff'
    tile = Image.new('RGBA', (SIZE * 4, SIZE * 4), color)
    part = 1.03 if square else 1 if TILE.get(app) else .74           # a square one fills it to the edge
    n = round(SIZE * 4 * part * LARGER.get(app, 1))
    fit = logo.resize((round(logo.width * n / wide), round(logo.height * n / wide)), Image.LANCZOS)
    layer = Image.new('RGBA', tile.size)
    layer.paste(fit, ((tile.width - fit.width) // 2, (tile.height - fit.height) // 2))
    tile = Image.alpha_composite(tile, layer)
    mask = Image.new('L', tile.size)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, tile.width - 1, tile.height - 1), tile.width * .3, fill=255)
    tile.putalpha(ImageChops.multiply(tile.getchannel('A'), mask))
    return tile.resize((SIZE, SIZE), Image.LANCZOS)


OUT.mkdir(exist_ok=True)
bad = 0
for a in json.loads((STORE / 'raw/apps.json').read_text()):
    if len(sys.argv) > 1 and sys.argv[1].lower() not in a['name'].lower():
        continue
    try:
        shape(a['id'], get(source(a['id']))).save(OUT / ('logo_' + a['id'].replace('.', '_').lower() + '.webp'), quality=92)
    except Exception as e:
        bad = 1
        print('PROBLEM ', a['name'], repr(e))
sys.exit(bad)
