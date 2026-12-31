#!/usr/bin/env python3
"""Turn the SVG icons in this folder into what the apps use: NAME.svg becomes res/drawable/glyph_NAME.xml, and the ones
the launcher shows go into its Glyphs.kt, under the names it knows them by.

    make.py [--check] [--sheet FILE.html]

--check changes nothing and fails if a drawable is missing or out of date. --sheet writes a page showing them all.
Understands path, circle and rect, which is all the icons use.
"""
import argparse, sys
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = HERE.parent / 'res/drawable'
LAUNCHER = HERE.parents[3] / 'launcher/app/src/main/java/org/dumbify/launcher/Glyphs.kt'
# The launcher's own names. It also remembers them for the apps the owner put on the home screen, so they can't change.
NAMES = {'cloud-rain': 'rain', 'grid-3x3': 'grid', 'image': 'photo', 'layout-grid': 'apps', 'lock-keyhole': 'lock', 'message-circle': 'message', 'notebook-pen': 'notebook',
         'square-stack': 'stack', 'user-plus': 'person_plus', 'users': 'people', 'volume-2': 'volume', 'volume-off': 'volume_off',
         **{n: n.replace('-', '_') for n in ('arrow-up', 'backspace', 'bluetooth', 'calculator', 'calendar', 'camera', 'check', 'chevron-left', 'clock', 'close', 'crown', 'dialpad', 'flashlight', 'folder', 'hourglass',
            'keyboard', 'list', 'mic', 'mic-off', 'moon', 'music', 'pause', 'phone', 'phone-off', 'plane', 'plus', 'search', 'settings', 'sim', 'spade', 'store', 'sun', 'voice', 'wifi')}}


def n(v):
    return f'{v:.3f}'.rstrip('0').rstrip('.')


def path(e):
    kind = e.tag.split('}')[1]
    if kind == 'path':
        return e.get('d')
    if kind == 'circle':
        x, y, r = (float(e.get(k)) for k in ('cx', 'cy', 'r'))
        return f'M{n(x - r)} {n(y)}a{n(r)} {n(r)} 0 1 0 {n(2 * r)} 0a{n(r)} {n(r)} 0 1 0 {n(-2 * r)} 0z'
    if kind == 'rect':
        x, y, w, h, r = (float(e.get(k, 0)) for k in ('x', 'y', 'width', 'height', 'rx'))
        arc = lambda dx, dy: f'a{n(r)} {n(r)} 0 0 1 {n(dx)} {n(dy)}'
        return f'M{n(x + r)} {n(y)}h{n(w - 2 * r)}{arc(r, r)}v{n(h - 2 * r)}{arc(-r, r)}h{n(2 * r - w)}{arc(-r, -r)}v{n(2 * r - h)}{arc(r, -r)}z'
    raise SystemExit(f'{kind}: not something this tool understands')


def drawable(svg):
    root = ET.parse(svg).getroot()
    lines = []
    for e in root:
        look = ''
        if e.get('fill'):
            look += ' android:fillColor="#FFFFFFFF"' + (f' android:fillAlpha="{e.get("fill-opacity")}"' if e.get('fill-opacity') else '')
        if e.get('stroke') != 'none':
            look += f' android:strokeColor="#FFFFFFFF" android:strokeWidth="{root.get("stroke-width")}" android:strokeLineCap="round" android:strokeLineJoin="round"'
        lines.append(f'    <path{look} android:pathData="{path(e)}" />')
    return ('<!-- Made from icons/' + svg.name + ' by icons/make.py. Change that one. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
            + '\n'.join(lines) + '\n</vector>\n')


# The picture on each app's own icon, and the small one on its notifications.
APPS = {'DumbifyCalculator/ic_keys': 'calculator', 'DumbifyClock/ic_hands': 'clock', 'DumbifyCalendar/ic_page': 'calendar', 'DumbifyContacts/ic_people': 'people',
        'DumbifyGallery/ic_frame': 'photo', 'DumbifyCamera/ic_body': 'camera', 'DumbifyFiles/ic_folder': 'folder', 'DumbifyStore/ic_bag': 'store', 'DumbifyMusic/ic_note': 'music',
        'DumbifyNotes/ic_sheet': 'notebook', 'DumbifyReminders/ic_tick': 'reminder', 'DumbifyTorrents/ic_magnet': 'magnet'}
SMALL = {'DumbifyClock/ic_small': 'clock', 'DumbifyCalendar/ic_small': 'calendar', 'DumbifySystem/ic_settings': 'settings', 'DumbifyStore/ic_small': 'store', 'DumbifyMusic/ic_small': 'music', 'DumbifyReminders/ic_small': 'reminder', 'DumbifyTorrents/ic_small': 'magnet'}


def face(svg):
    """As large as Android wants the middle of an app icon."""
    note, vector, *shapes, end, last = drawable(svg).split('\n')
    return '\n'.join([note, vector.replace('24dp', '108dp').replace('"24"', '"108"'), '    <group android:translateX="33" android:translateY="33" android:scaleX="1.75" android:scaleY="1.75">',
                      *('    ' + x for x in shapes), '    </group>', end, last])


def kotlin():
    out = ['package org.dumbify.launcher', '', "// Made from the SVG icons in vendor-extra/apps/DumbifyLook/icons by make.py there. Change those.", '',
           '/** One line of an icon: how much of it is filled, from 0 to 1, whether its edge is drawn, and its shape. */',
           'class Stroke24(val fill: Float, val edge: Boolean, val path: String)', '', 'val Glyphs: Map<String, List<Stroke24>> = mapOf(']
    for name in sorted(NAMES):
        parts = [f'Stroke24({float(e.get("fill-opacity", 1)) if e.get("fill") else 0}f, {"false" if e.get("stroke") == "none" else "true"}, "{path(e)}")'
                 for e in ET.parse(HERE / f'{NAMES[name]}.svg').getroot()]
        out.append(f'    "{name}" to listOf({", ".join(parts)}),')
    return '\n'.join(out + [')', ''])


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('--check', action='store_true')
    a.add_argument('--sheet', type=Path)
    a = a.parse_args()
    svgs = sorted(HERE.glob('*.svg'))
    want = {OUT / f'glyph_{s.stem}.xml': drawable(s) for s in svgs}
    for where, name in (APPS | SMALL).items():
        app, file = where.split('/')
        want[HERE.parents[1] / app / 'res/drawable' / f'{file}.xml'] = (face if where in APPS else drawable)(HERE / f'{name}.svg')
    if LAUNCHER.exists():
        want[LAUNCHER] = kotlin()
    if a.check:
        bad = [f.name for f, t in want.items() if not f.exists() or f.read_text() != t] + [f.name for f in OUT.glob('glyph_*.xml') if f not in want]
        if bad:
            sys.exit('out of date, run icons/make.py: ' + ', '.join(bad))
    else:
        for f in OUT.glob('glyph_*.xml'):
            if f not in want:
                f.unlink()
        for f, t in want.items():
            f.write_text(t)
    if a.sheet:
        a.sheet.write_text('<meta charset="utf-8"><style>body{margin:0;padding:32px;background:linear-gradient(140deg,#0d3b45,#1b7585 55%,#d98f73);font:12px Figtree,system-ui;color:#fffc;display:grid;grid-template-columns:repeat(10,1fr);gap:14px 6px;width:1136px}'
                           'div{text-align:center;overflow:hidden}svg{width:44px;height:44px;display:block;margin:0 auto 6px}</style>'
                           + ''.join(f'<div>{s.read_text()}{s.stem.replace("_", " ")}</div>' for s in svgs))
    print(f'{len(svgs)} icons')


if __name__ == '__main__':
    main()
