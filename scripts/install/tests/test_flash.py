"""flash.py against a pretend phone: it must refuse everything that isn't exactly right, and write only the three partitions."""
import hashlib, json, os, subprocess, sys, tempfile, unittest
from pathlib import Path

TOOL = Path(__file__).resolve().parents[1] / 'flash.py'
FAKE = '''#!%s
import json, os, sys
c = sys.argv[1:]; v = json.load(open(os.environ['FAKE']))
if c == ['devices']: print(''.join(p + '\\tfastboot\\n' for p in v['phones'])); sys.exit()
c = c[2:]
if c[0] == 'getvar': sys.stderr.write(f"{c[1]}: {v['vars'].get(c[1], '')}\\nFinished.\\n")
elif c[0] == 'flash': open(os.environ['FAKE'] + '.log', 'a').write(c[1] + '\\n'); sys.exit(1 if c[1] == v.get('breaks') else 0)
else: sys.exit('unexpected ' + ' '.join(c))
''' % sys.executable


class Flash(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.TemporaryDirectory(); self.d = Path(self.t.name); self.addCleanup(self.t.cleanup)
        (self.d / 'fastboot').write_text(FAKE); (self.d / 'fastboot').chmod(0o755)
        sums = ''
        for i, p in enumerate(('product', 'system', 'system_ext')):
            b = bytes([i]) * 4096 * (i + 1); (self.d / f'{p}.img').write_bytes(b); sums += f'{hashlib.sha256(b).hexdigest()}  {p}.img\n'
        (self.d / 'SHA256SUMS').write_text(sums)
        self.v = {'phones': ['x'], 'vars': {'is-userspace': 'yes', 'product': 'lemonade', 'unlocked': 'yes', 'snapshot-update-status': 'none', 'current-slot': 'a',
                                            'partition-size:product_a': '0x1000', 'partition-size:system_a': '0x2000', 'partition-size:system_ext_a': '0x3000'}}

    def go(self, *more):
        (self.d / 'v.json').write_text(json.dumps(self.v))
        r = subprocess.run([sys.executable, TOOL, self.d, *more], capture_output=True, text=True, env={**os.environ, 'FASTBOOT': str(self.d / 'fastboot'), 'FAKE': str(self.d / 'v.json')})
        log = self.d / 'v.json.log'
        return r.returncode, r.stdout + r.stderr, log.read_text().split() if log.exists() else []

    def test_only_looks_without_flash(self):
        self.assertEqual(self.go()[::2], (0, []))

    def test_writes_the_three(self):
        code, _, wrote = self.go('--flash')
        self.assertEqual((code, sorted(wrote)), (0, ['product_a', 'system_a', 'system_ext_a']))

    def test_refuses(self):
        for name, value in (('is-userspace', 'no'), ('product', 'cheetah'), ('unlocked', 'no'), ('snapshot-update-status', 'merging'), ('snapshot-update-status', 'snapshotted'),
                            ('current-slot', ''), ('partition-size:product_a', '0x2000'), ('partition-size:system_a', '')):
            with self.subTest(name, value=value):
                old = dict(self.v['vars']); self.v['vars'][name] = value
                code, said, wrote = self.go('--flash')
                self.assertEqual((code, wrote), (1, []), said); self.assertIn('nothing was changed', said)
                self.v['vars'] = old

    def test_refuses_two_phones_or_none(self):
        for phones in ([], ['x', 'y']):
            self.v['phones'] = phones; self.assertEqual(self.go('--flash')[::2], (1, []))

    def test_refuses_a_damaged_image(self):
        (self.d / 'system.img').write_bytes(b'x' * 8192); self.assertEqual(self.go('--flash')[::2], (1, []))

    def test_stops_where_it_breaks(self):
        self.v['breaks'] = 'system_a'
        code, said, wrote = self.go('--flash')
        self.assertEqual((code, wrote), (1, ['system_ext_a', 'system_a'])); self.assertIn('run the same command again', said)


if __name__ == '__main__':
    unittest.main()
