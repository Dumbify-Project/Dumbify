#!/usr/bin/env python3
"""Put the Dumbify layer into the official LineageOS partitions for the OnePlus 9, on a Mac, and check the result.

    make_phone_images.py LINEAGE_ZIP FOLDER [--serial emulator-5582]

FOLDER gets product.img, system.img, system_ext.img and SHA256SUMS. Nothing here touches a phone.

A Mac can't write Android's file system, so the running LineageOS emulator does: the partitions are mounted there, changed, checked
and brought back. Its own system isn't changed. It needs `adb root` and about 9 GB free inside.

What is checked, because each of these could leave a phone that doesn't start:
  - the partitions are exactly LineageOS's before we begin, and the same size afterwards, so they fit where they came from
  - every right our apps ask for is written down (Android refuses to start otherwise)
  - the security rules compile together with this phone's own vendor and odm rules, the way the phone will do it
  - the phone won't use its ready-made copy of the rules, which doesn't know ours
  - every file has a security label the rules know, and the file system is whole
"""
import argparse, hashlib, os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / 'scripts' / d) for d in ('install', 'restore', 'build/emulator')]
sys.dont_write_bytecode = True
import make_image, try_layer
from check_lineage import Payload

OURS = 'product', 'system', 'system_ext'
AT = '/data/local/tmp/phone'
RULES = 31                              # what the phone's kernel, 5.4, understands: /sys/fs/selinux/policyvers


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('zip', type=Path)
    a.add_argument('folder', type=Path)
    a.add_argument('--serial', default='emulator-5582')
    a = a.parse_args()
    if not a.serial.startswith('emulator-'):
        raise SystemExit('This works inside the emulator, never on a phone.')
    a.folder.mkdir(parents=True, exist_ok=True)

    def adb(*c, limit=300):
        r = subprocess.run([try_layer.SDK / 'platform-tools/adb', '-s', a.serial, *map(str, c)], capture_output=True, text=True, timeout=limit)
        if r.returncode:
            raise SystemExit(f'{" ".join(map(str, c))[:400]}\n{r.stdout[-3000:]}{r.stderr[-3000:]}')
        return r.stdout.strip()

    sh = lambda script, **k: adb('shell', 'set -e; ' + script, **k)
    if adb('shell', 'id', '-un') != 'root':
        raise SystemExit('Needs the LineageOS emulator with `adb root`.')
    try_layer.allowed(adb)

    with tempfile.TemporaryDirectory(dir=a.folder) as t, ThreadPoolExecutor() as pool:
        work = Path(t)
        payload = Payload(str(a.zip))
        images = {n: make_image.unpack(payload, n, work, pool) for n in (*OURS, 'vendor', 'odm')}
        print('unpacked, and exactly what LineageOS published')
        stage = try_layer.staged(work, *try_layer.compiled(work, pool), False)

        clean = f'for m in product system_ext sysroot vendor odm; do umount {AT}/$m 2>/dev/null || true; done; rm -rf {AT}'
        sh(clean + f'; mkdir -p {AT}/product {AT}/system_ext {AT}/sysroot {AT}/vendor {AT}/odm')
        try:
            for n, image in images.items():
                adb('push', image, f'{AT}/{n}.img', limit=600)
            # LineageOS may store equal blocks once. Such a file system can't be written to until they are apart again.
            for n in OURS:
                if 'shared_blocks' in sh(f'tune2fs -l {AT}/{n}.img | grep features'):
                    sh(f'e2fsck -fy -E unshare_blocks {AT}/{n}.img >/dev/null || [ $? -le 1 ]', limit=600)
            sh(f'''cd {AT}; mount -t ext4 -o loop,rw product.img product; mount -t ext4 -o loop,rw system_ext.img system_ext; mount -t ext4 -o loop,rw system.img sysroot
                   mount -t erofs -o loop,ro vendor.img vendor; mount -t erofs -o loop,ro odm.img odm; ln -s sysroot/system system''')
            before = sh(f'cd {AT}; find product system_ext sysroot | sort').splitlines()
            print(try_layer.written(adb, stage, AT))
            checked(sh)
            after = sh(f'cd {AT}; find product system_ext sysroot | sort').splitlines()
            gone, new = sorted(set(before) - set(after)), sorted(set(after) - set(before))
            (a.folder / 'changes.txt').write_text('Taken out\n' + '\n'.join(gone) + '\n\nPut in\n' + '\n'.join(new) + '\n')
            print(f'{len(gone)} files and folders out, {len(new)} in: see changes.txt')
            sh(f'cd {AT}; sync; umount product system_ext sysroot vendor odm')
            sums = []
            for n in OURS:
                sh(f'e2fsck -fn {AT}/{n}.img >/dev/null')                    # whole, without mending anything
                there = sh(f'sha256sum {AT}/{n}.img').split()[0]
                out = a.folder / f'{n}.img'
                adb('pull', f'{AT}/{n}.img', out, limit=600)
                here = hashlib.file_digest(open(out, 'rb'), 'sha256').hexdigest()
                if here != there or out.stat().st_size != images[n].stat().st_size:
                    raise SystemExit(f'{n}: not the same after copying, or another size')
                sums.append(f'{here}  {n}.img\n')
            (a.folder / 'SHA256SUMS').write_text(''.join(sums))
        finally:
            sh(clean)
    print('ALL GOOD')


def checked(sh):
    v = sh(f'cat {AT}/vendor/etc/selinux/plat_sepolicy_vers.txt')
    # The phone keeps a ready-made copy of the rules and uses it while the fingerprints match. Ours have changed, so must the fingerprint.
    S = f'{AT}/product/etc/selinux'
    sh(f'''f={S}/product_sepolicy_and_mapping.sha256; [ -f $f ]; cat {S}/product_sepolicy.cil $(ls {S}/mapping/{v}.cil 2>/dev/null) | sha256sum | cut -d" " -f1 > /data/local/tmp/sum; cat /data/local/tmp/sum > $f; rm /data/local/tmp/sum
           for p in {AT}/odm {AT}/vendor; do for r in $p/etc/selinux/precompiled_sepolicy.product_sepolicy_and_mapping.sha256; do [ -f $r ] || continue; seen=1; if cmp -s $r $f; then echo "the phone would ignore our rules" >&2; exit 1; fi; done; done
           [ -n "$seen" ] || echo "no ready-made copy found: the phone always puts its rules together itself"''')
    # Put together exactly as Android's init does when it starts.
    files = f'''{AT}/system/etc/selinux/plat_sepolicy.cil {AT}/system/etc/selinux/mapping/{v}.cil
        $(ls {AT}/system/etc/selinux/mapping/{v}.compat.cil {AT}/system_ext/etc/selinux/system_ext_sepolicy.cil {AT}/system_ext/etc/selinux/mapping/{v}.cil {AT}/system_ext/etc/selinux/mapping/{v}.compat.cil {S}/product_sepolicy.cil {S}/mapping/{v}.cil 2>/dev/null)
        {AT}/vendor/etc/selinux/plat_pub_versioned.cil {AT}/vendor/etc/selinux/vendor_sepolicy.cil $(ls {AT}/odm/etc/selinux/odm_sepolicy.cil 2>/dev/null)'''.replace('\n', ' ')
    sh(f'secilc -m -M true -G -N -c {RULES} -o {AT}/rules -f /dev/null {files} 2>&1; [ -s {AT}/rules ]')
    print(f"the security rules fit this phone's own (vendor {v}, format {RULES})")
    labels = sh(f'''cd {AT}; ls -Zd product/bin/dumbify-hosts product/bin/dumbify-do product/etc/init/dumbify-hosts.rc product/etc/init/dumbify-do.rc product/priv-app/DumbifySystem/DumbifySystem.apk product/priv-app/DumbifyLauncher/DumbifyLauncher.apk product/etc/permissions/privapp-permissions-dumbify.xml product/etc/selinux/product_sepolicy.cil product/overlay/Dumbify*''')
    for line in labels.splitlines():
        label, path = line.split()
        want = 'dumbify_hosts_exec' if path.endswith('bin/dumbify-hosts') else 'dumbify_do_exec' if path.endswith('dumbify-do') else 'vendor_overlay_file' if '/overlay/' in path else 'system_file'
        if label != f'u:object_r:{want}:s0' and not (path.endswith('.cil') and ':object_r:' in label):
            raise SystemExit(f'{path} is labeled {label}, not {want}')
    print('every file is labeled')


if __name__ == '__main__':
    main()
