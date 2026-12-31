"""Runs the restore tool against a simulated phone. Needs zstd; touches no real device.

    python3 -m unittest discover -s scripts/restore/tests
"""
import contextlib, hashlib, io, json, os, shutil, struct, subprocess, sys, tempfile, unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..'))
import restore_stock as r

FAKE = '''#!%s
import json, os, sys
state = os.environ['FAKE_STATE']
with open(state) as f: s = json.load(f)
a = sys.argv[1:]
def done(code=0, text=''):
    with open(state, 'w') as f: json.dump(s, f)
    print(text, file=sys.stderr); sys.exit(code)
if a[0] == 'devices': print('SERIAL\\tfastboot'); sys.exit()
if a[:2] == ['getvar', 'all']: done(0, '\\n'.join('(bootloader) is-logical:%%s:yes' %% n for n in s['super']))
if a[0] == 'getvar':
    if a[1].startswith('partition-size:'):
        ok = a[1][15:] in s['parts']; done(0 if ok else 1, a[1] + ': 0x10000000' if ok else 'FAILED')
    done(0, a[1] + ': ' + s['vars'].get(a[1], ''))
s['log'].append(a)
if a[0] == 'delete-logical-partition': del s['super'][a[1]]
if a[0] == 'create-logical-partition': s['super'][a[1]] = int(a[2])
if a[0] == 'flash':
    if s['fail'].get(a[1], 0): s['fail'][a[1]] -= 1; done(1, 'usb error')
    if a[1] in s['super']:
        if s['super'][a[1]] < os.path.getsize(a[2]): done(1, 'too small')
    elif a[1] not in s['parts']: done(1, 'no such partition')
done(1 if a[0] == 'snapshot-update' else 0)
''' % sys.executable


def carrier():
    d = bytearray(8192)
    struct.pack_into('<III', d, 1024, 0xE0F5E1E2, 0, 1)
    d[1036] = 12
    d[1500:1536] = b'ro.oplus.image.my_carrier.type=empty'
    struct.pack_into('<I', d, 1028, r.erofs_checksum(d))
    return bytes(d)


def content(name):
    return carrier() if name == 'my_carrier' else name.encode() * 50


class Restore(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        t = tempfile.TemporaryDirectory(); cls.addClassCleanup(t.cleanup)
        cls.packed = t.name                          # compressed once, copied by each test
        for n in r.FIRMWARE + r.BOOT + r.LOGICAL:
            Path(t.name, n + '.img').write_bytes(content(n))
        subprocess.run(['zstd', '-q', '--rm', *map(str, Path(t.name).iterdir())], check=True)

    def setUp(self):
        t = tempfile.TemporaryDirectory(); self.addCleanup(t.cleanup)
        self.dir = t.name
        self.state = os.path.join(t.name, 'state.json')
        self.tool = os.path.join(t.name, 'fastboot')
        with open(self.tool, 'w') as f: f.write(FAKE)
        os.chmod(self.tool, 0o755)
        parts = [f'{n}_{s}' for n in r.FIRMWARE + r.BOOT for s in 'ab']
        self.phone = {'vars': {'is-userspace': 'yes', 'product': 'lahaina', 'unlocked': 'yes', 'current-slot': 'b'},
                      'parts': parts, 'super': {'system_b': 1, 'vendor_dlkm_b': 1, 'system_b-cow': 1}, 'fail': {}, 'log': []}
        env = mock.patch.dict(os.environ, FAKE_STATE=self.state); env.start(); self.addCleanup(env.stop)
        nap = mock.patch.object(r.time, 'sleep'); nap.start(); self.addCleanup(nap.stop)

    def go(self, *mode, build='14.0.0.1902', damage=None):
        images = Path(self.dir, 'LE2115_' + build)
        shutil.copytree(self.packed, images, dirs_exist_ok=True)
        if damage:                                   # and forget the good copy unpacked by an earlier run
            subprocess.run(['zstd', '-qf', '-o', images / f'{damage}.img.zst'], input=b'damaged', check=True)
            shutil.rmtree(f'{images}-unpacked', ignore_errors=True)
        sums = Path(self.dir, 'sums.json')
        sums.write_text(json.dumps({n: [len(content(n)), hashlib.sha256(content(n)).hexdigest()]
                                    for n in r.FIRMWARE + r.BOOT + r.LOGICAL}))
        Path(self.state).write_text(json.dumps(self.phone))
        with contextlib.redirect_stdout(io.StringIO()) as out, mock.patch('builtins.input', return_value='ERASE'):
            try: r.main(['--images', str(images), '--checksums', str(sums), '--fastboot', self.tool, *mode])
            finally: self.after = json.loads(Path(self.state).read_text())
        return out.getvalue()

    def test_dry_runs_change_nothing(self):
        self.assertIn('no phone read', self.go())
        self.assertIn('delete-logical-partition vendor_dlkm_b', self.go('--phone'))
        self.assertEqual(self.after, self.phone)

    def test_flash(self):
        self.phone['fail'] = {'my_stock_b': 2}      # two USB errors, then it works
        self.go('--flash')
        self.assertEqual(set(self.after['super']), {n + '_b' for n in r.LOGICAL + r.MISSING})
        flashed = [a[1] for a in self.after['log'] if a[0] == 'flash']
        self.assertEqual(set(flashed), set(self.phone['parts']) | set(self.after['super']))
        self.assertLess(max(flashed.index(n + '_a') for n in r.FIRMWARE), min(flashed.index(n + '_b') for n in r.FIRMWARE))
        self.assertEqual(self.after['log'][-3:], [['set_active', 'b'], ['erase', 'metadata'], ['erase', 'userdata']])

    def test_stops_at_the_first_failure(self):
        self.phone['fail'] = {'tz_a': 9}
        with self.assertRaises(r.Stop): self.go('--flash')
        self.assertEqual(self.after['log'][-1][1], 'tz_a')
        self.assertEqual(self.after['super'], self.phone['super'])

    def test_refuses_before_touching_the_phone(self):
        for change in ({'product': 'other'}, {'is-userspace': 'no'}, {'unlocked': 'no'}, {'current-slot': ''}):
            before = dict(self.phone['vars']); self.phone['vars'].update(change)
            with self.subTest(change), self.assertRaises(r.Stop): self.go('--flash')
            self.assertEqual(self.after['log'], []); self.phone['vars'] = before
        with self.assertRaises(r.Stop): self.go('--flash', damage='xbl')
        with self.assertRaises(r.Stop): self.go('--flash', build='14.0.0.730')
        self.phone['parts'].remove('modem_a')
        with self.assertRaises(r.Stop): self.go('--flash')
        self.assertEqual(self.after['log'], [])

    def test_stub(self):
        self.assertEqual(r.crc32c(b'123456789') ^ 0xFFFFFFFF, 0xE3069283)   # published CRC-32C check value
        d = r.make_stub(carrier(), 'my_company')
        self.assertNotIn(b'my_carrier', d); self.assertEqual(len(d), len(carrier()))
        with self.assertRaises(r.Stop): r.make_stub(carrier().replace(b'empty', b'other'), 'my_company')


if __name__ == '__main__':
    unittest.main()
