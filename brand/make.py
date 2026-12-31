#!/usr/bin/env python3
"""Draws the Dumbify logo: a drop on still water, whose rings are the letter D. Writes the SVGs next to this file and, with Google
Chrome installed, the PNGs too.      python3 brand/make.py"""
import base64, os, subprocess, tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
CHROME = os.environ.get('CHROME', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')
FONT = HERE.parent / 'vendor-extra/apps/DumbifyLook/res/font/figtree.ttf'


def d(half, left, r):
    """A D around the drop: `half` its half height, `left` how far its straight side is, `r` its two corners."""
    return f'M{-left + r} {-half}H0A{half} {half} 0 0 1 0 {half}H{-left + r}A{r} {r} 0 0 1 {-left} {half - r}V{-half + r}A{r} {r} 0 0 1 {-left + r} {-half}Z'


def mark(rings, drop):
    """The rings get thinner and fainter on their way out, as on water."""
    out = ''.join(f'<path d="{d(*s)}" fill="none" stroke="{rings}" stroke-width="{w}" opacity="{o}"/>' for s, w, o in
                  (((78, 62, 22), 26, 1), ((136, 112, 40), 19, .62), ((188, 156, 56), 13, .32)))
    return f'<g transform="translate(-16 0)">{out}<circle r="27" fill="{drop}"/></g>'


ROUND = 'M512 256C512 448 448 512 256 512S0 448 0 256 64 0 256 0 512 64 512 256Z'
WATER = '''<defs><radialGradient id="w" cx=".3" cy=".16" r="1.05"><stop offset="0" stop-color="#1C8797"/><stop offset=".5" stop-color="#0B4F62"/><stop offset="1" stop-color="#04141B"/></radialGradient>
<linearGradient id="e" x1="0" y1="0" x2=".7" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".55"/><stop offset=".4" stop-color="#fff" stop-opacity=".05"/><stop offset="1" stop-color="#fff" stop-opacity=".22"/></linearGradient></defs>'''


def icon(shape):
    edge = f'<path d="{ROUND}" transform="translate(256 256) scale(.99) translate(-256 -256)" fill="none" stroke="url(#e)" stroke-width="5"/>' if shape == ROUND else ''
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">{WATER}<path d="{shape}" fill="url(#w)"/>{edge}<g transform="translate(256 256)">{mark("#E6FBFA", "#FF8A66")}</g></svg>\n'


files = {'logo.svg': icon(ROUND), 'avatar.svg': icon('M0 0H512V512H0Z'),
         'mark-dark.svg': f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="-200 -204 400 408">{mark("#0B4F62", "#EE6C4C")}</svg>\n',
         'mark-light.svg': f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="-200 -204 400 408">{mark("#E6FBFA", "#FF8A66")}</svg>\n'}
for name, svg in files.items(): (HERE / name).write_text(svg)


def shot(html, out, w, h):
    with tempfile.TemporaryDirectory() as t:
        (Path(t) / 'p.html').write_text(f'<meta charset=utf-8><style>html,body{{margin:0;background:transparent;width:{w}px;height:{h}px;overflow:hidden}}</style>{html}')
        subprocess.run([CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars', '--default-background-color=00000000', f'--user-data-dir={t}/c', f'--window-size={w},{h}', f'--screenshot={out}', f'{t}/p.html'], check=True, capture_output=True, timeout=60)


if Path(CHROME).exists():
    at = lambda svg, px, more='': svg.replace('<svg ', f'<svg width="{px}" height="{px}" style="display:block;{more}" ', 1)
    shot(at(files['logo.svg'], 512), HERE / 'logo.png', 512, 512)
    shot(at(files['avatar.svg'], 1024), HERE / 'avatar.png', 1024, 1024)
    font = base64.b64encode(FONT.read_bytes()).decode(); wall = base64.b64encode((HERE.parent / 'launcher/app/src/main/res/drawable-nodpi/wall_ripple.jpg').read_bytes()).decode()
    shot(f'''<style>@font-face{{font-family:F;src:url(data:font/ttf;base64,{font});font-weight:300 900}}
      .b{{width:1280px;height:640px;display:flex;align-items:center;gap:64px;padding-left:120px;box-sizing:border-box;color:#fff;font-family:F;background:linear-gradient(90deg,#04141bd9,#04141b55),url(data:image/jpeg;base64,{wall}) 50% 52%/1280px}}
      h1{{font-size:118px;font-weight:650;margin:0;letter-spacing:-3px;line-height:1}} p{{font-size:38px;margin:22px 0 0;opacity:.88;font-weight:450;line-height:1.3}}</style>
      <div class=b>{at(files['logo.svg'], 260, 'flex:none')}<div><h1>Dumbify OS</h1><p>A calm phone that is still yours.</p></div></div>''', HERE / 'banner.png', 1280, 640)
