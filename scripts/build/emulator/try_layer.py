#!/usr/bin/env python3
"""Compile the Dumbify layer with the Android SDK and put it on a running LineageOS emulator (see README.md).

    try_layer.py [--check] [--serial emulator-5582]

For the phone itself there is scripts/install/make_phone_images.py, which uses the same parts.

--check only compiles, which catches broken overlays and Java mistakes in a few seconds.
What this can't do: build patches/, sign as system, or check Android.bp and the .te files. Those need a compiled build.
"""
import argparse, os, re, shutil, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
LAYER = ROOT / 'vendor-extra'
SDK = Path(os.environ.get('ANDROID_HOME', Path.home() / 'Library/Android/sdk'))
TOOLS = max((SDK / 'build-tools').iterdir(), key=lambda p: [int(n) for n in re.findall(r'\d+', p.name)])
JAR = max((SDK / 'platforms').iterdir(), key=lambda p: [int(n) for n in re.findall(r'\d+', p.name)]) / 'android.jar'
APPS = {n: 'priv-app' for n in ('DumbifySystem', 'DumbifyClock', 'DumbifyCalculator', 'DumbifyCalendar', 'DumbifyContacts', 'DumbifyGallery', 'DumbifyCamera', 'DumbifyFiles', 'DumbifyStore', 'DumbifyMusic', 'DumbifyNotes', 'DumbifyReminders', 'DumbifyTorrents')}
KEY = Path.home() / '.android/debug.keystore'
REMOVED = {'Aperture': 'product/app', 'ApertureLensLauncher': 'product/app', 'ApertureFrameworksBaseOverlay.apk': 'product/overlay', 'Glimpse': 'product/app', 'GlimpseFrameworksBaseOverlay.apk': 'product/overlay', 'Contacts': 'product/priv-app', 'Etar': 'product/app', 'DeskClock': 'product/app', 'ExactCalculator': 'product/app', 'Twelve': 'product/app', 'Jelly': 'product/app', 'Camelot': 'product/app', 'PhotoTable': 'product/app',
           'Profiles': 'system_ext/app', 'Updater': 'system_ext/priv-app', 'PrintRecommendationService': 'system/app',
           'HotwordEnrollmentOKGoogle': 'product/priv-app', 'HotwordEnrollmentXGoogle': 'product/priv-app'}


def run(*cmd, **kw):
    r = subprocess.run([str(c) for c in cmd], capture_output=True, text=True, **kw)
    if r.returncode:
        raise SystemExit(f'{" ".join(map(str, cmd))[:300]}\n{r.stdout}{r.stderr}')
    return r.stdout


def package(source, out, manifest=None, library=None):
    """Resources and manifest to an unsigned APK. A library's resources go in too, and it gets its own R class."""
    flat = [out.with_suffix('.zip')]
    run(TOOLS / 'aapt2', 'compile', '--dir', source / 'res', '-o', flat[0])
    if library:
        flat.insert(0, out.with_suffix('.library.zip'))
        run(TOOLS / 'aapt2', 'compile', '--dir', library / 'res', '-o', flat[0])
        flat = ['--auto-add-overlay', '--extra-packages', 'org.dumbify.look', *flat]
    run(TOOLS / 'aapt2', 'link', '--no-resource-deduping', '-I', JAR, '--manifest', manifest or source / 'AndroidManifest.xml', '--min-sdk-version', 37,
        '--target-sdk-version', 37, '--java', out.parent / (out.stem + '-gen'), '-o', out, *flat)


def sign(apk, done):
    run(TOOLS / 'zipalign', '-f', '-P', 16, 4, apk, done)
    run(TOOLS / 'apksigner', 'sign', '--ks', KEY, '--ks-pass', 'pass:android', done)
    return done


def overlay(folder, work):
    raw = work / f'{folder.name}-raw.apk'
    package(folder, raw)
    return sign(raw, work / f'{folder.name}.apk')


def java(name, sources, stubs, work, jars=()):
    """Java to one dex file or jar, with every warning an error. [jars] are put in as well."""
    home, classes = Path(os.environ.get('JAVA_HOME', '/usr')) / 'bin', work / f'{name}-classes'
    run(home / 'javac', '--release', 17, '-Xlint:all,-options,-serial', '-Werror', '-cp', ':'.join(map(str, (stubs, JAR, *jars))), '-d', classes, *sources)
    out = work / f'{name}.jar'
    run(TOOLS / 'd8', '--lib', JAR, '--classpath', stubs, '--min-api', 37, '--output', out, *classes.rglob('*.class'), *jars)
    return out


def app(name, stubs, work):
    source, library, raw = LAYER / 'apps' / name, LAYER / 'apps/DumbifyLook', work / f'{name}-raw.apk'
    manifest = work / f'{name}.xml'                          # only the platform key may share the system user
    manifest.write_text((source / 'AndroidManifest.xml').read_text().replace('android:sharedUserId="android.uid.system"', ''))
    package(source, raw, manifest, library)
    sources = [*(source / 'src').rglob('*.java'), *(library / 'src').rglob('*.java'), *(library / 'moving').rglob('*.java'), *(work / f'{name}-raw-gen').rglob('*.java')]
    # What an app is built with but doesn't come from us, such as the engine of Torrents: its fetch.py gets and checks it.
    engine, jars, natives = source / 'engine', [], []
    if (engine / 'fetch.py').exists():
        run(sys.executable, engine / 'fetch.py')
        jars, natives = [j for j in engine.glob('*.jar') if 'android' not in j.name], [j for j in engine.glob('*android*.jar')]
    jar = java(name, sources, stubs, work, jars)
    (work / name).mkdir()
    run('unzip', '-q', jar, 'classes.dex', '-d', work / name)
    run('zip', '-qj', raw, work / name / 'classes.dex')
    for n in natives:                                        # as they are, so that Android can use them where they lie
        run('unzip', '-qo', n, 'lib/*', '-d', work / name)
        run('zip', '-q0r', raw, 'lib', cwd=work / name)
    if name == 'DumbifySystem':
        java('try-home-role', [*sources, HERE / 'tests/TryHomeRole.java'], stubs, work)
    return sign(raw, work / f'{name}.apk')


def allowed(adb):
    """Android won't start with a privileged app that asks for something nobody wrote down, so find that out before writing anything."""
    special, name = set(), None
    for line in adb('shell', 'pm', 'list', 'permissions', '-f').splitlines():
        if line.startswith('+ permission:'):
            name = line.split(':', 1)[1].strip()
        elif 'protectionLevel:' in line and 'privileged' in line:
            special.add(name)
    if len(special) < 100:
        raise SystemExit('Could not read which permissions are privileged, so nothing was installed.')
    listed = (LAYER / 'permissions/privapp-permissions-dumbify.xml').read_text()
    for app in (*APPS, 'DumbifyLauncher'):
        ours = app != 'DumbifyLauncher'
        manifest = (LAYER / 'apps' / app / 'AndroidManifest.xml' if ours else ROOT / 'launcher/app/src/main/AndroidManifest.xml').read_text()
        package = re.search(r'package="([\w.]+)"', manifest)[1] if ours else 'org.dumbify.launcher'
        block = re.search(rf'package="{re.escape(package)}">(.*?)</privapp', listed, re.S)
        missing = (set(re.findall(r'uses-permission android:name="([\w.]+)"', manifest)) & special) - set(re.findall(r'name="([\w.]+)"', block[1] if block else ''))
        if missing:
            raise SystemExit(f'{package} asks for {", ".join(sorted(missing))}, which is not in privapp-permissions-dumbify.xml. The phone would not start. Nothing was installed.')


def compiled(work, pool):
    """Every overlay and app, built and signed."""
    overlays = [pool.submit(overlay, p.parent, work) for p in sorted((LAYER / 'overlay').glob('*/AndroidManifest.xml'))]
    stubs = work / 'stubs'
    run(Path(os.environ.get('JAVA_HOME', '/usr')) / 'bin/javac', '--release', 17, '-d', stubs, *(HERE / 'stubs').rglob('*.java'), '-cp', JAR)
    apps = [pool.submit(app, n, stubs, work) for n in APPS]
    overlays, apps = [o.result() for o in overlays], [o.result() for o in apps]
    print(f'compiled {len(overlays)} overlays and {len(apps)} apps')
    return overlays, apps


def staged(work, overlays, apps, tests):
    """Everything that goes into the product partition, laid out as it will be there. @param tests also what only the tests need"""
    if not (LAYER / 'bootanimation/bootanimation.zip').exists():
        run(sys.executable, LAYER / 'bootanimation/make.py')
    stage = work / 'stage'
    put = lambda src, dst: (os.makedirs((stage / dst).parent, exist_ok=True), shutil.copy(src, stage / dst))
    for o in overlays:
        put(o, f'overlay/{o.stem}/{o.name}')
    for p in apps:
        put(p, f'{APPS[p.stem]}/{p.stem}/{p.name}')
    if tests:
        put(work / 'try-home-role.jar', 'etc/dumbify/try-home-role.jar')
    put(LAYER / 'launcher/DumbifyLauncher.apk', 'priv-app/DumbifyLauncher/DumbifyLauncher.apk')
    put(LAYER / 'permissions/default-permissions-dumbify.xml', 'etc/default-permissions/default-permissions-dumbify.xml')
    put(LAYER / 'permissions/dumbify-component-overrides.xml', 'etc/sysconfig/dumbify-component-overrides.xml')
    put(LAYER / 'hosts/dumbify-hosts.sh', 'bin/dumbify-hosts')
    put(LAYER / 'hosts/dumbify-hosts.rc', 'etc/init/dumbify-hosts.rc')
    put(LAYER / 'helper/dumbify-do.sh', 'bin/dumbify-do')
    put(LAYER / 'helper/dumbify-do.rc', 'etc/init/dumbify-do.rc')
    put(LAYER / 'bootanimation/bootanimation.zip', 'media/bootanimation.zip')
    for f in (LAYER / 'blocklists').glob('*.txt'):
        put(f, f'etc/dumbify/blocklists/{f.name}')
    put(LAYER / 'sepolicy/dumbify.cil', 'dumbify.cil')
    put(LAYER / 'sepolicy/file_contexts', 'dumbify.fc')
    put(LAYER / 'sepolicy/property_contexts', 'dumbify.pc')
    put(LAYER / 'permissions/privapp-permissions-dumbify.xml', 'etc/permissions/privapp-permissions-dumbify.xml')
    # Emulator only: allow `adb root` from the first start, so a reset doesn't need a trip to Developer options.
    if tests:
        (stage / 'etc/init/dumbify-test.rc').write_text('on post-fs-data\n    mkdir /data/adbroot 0700 root root\n    write /data/adbroot/enabled 1\n')
    props = re.findall(r'^\s+((?:ro|persist)\.dumbify\.[\w.]+)\??=(\S+)', (LAYER / 'product.mk').read_text(), re.M)
    (stage / 'dumbify.prop').write_text('\n'.join(['# dumbify'] + [f'{k}={v}' for k, v in props]) + '\n')
    return stage


# Runs on Android, as root. $R is where the partitions are: nothing for the running system, or a folder they are mounted in.
WRITE = r'''set -e; D=/data/local/tmp/dumbify; P=$R/product; S=$P/etc/selinux
            strip() { if grep -q "$2" $1; then sed "/$2/,\$d" $1 > $D/old; else cat $1 > $D/old; fi; }
            merge() { strip $1 "$3 dumbify"; { cat $D/old; echo "$3 dumbify"; cat $D/$2; } > $D/new; cat $D/new > $1; }
            merge $S/product_sepolicy.cil dumbify.cil ";"
            merge $S/product_file_contexts dumbify.fc "#"
            merge $S/product_property_contexts dumbify.pc "#"
            merge $P/etc/build.prop dumbify.prop "#"
            rm -f $D/dumbify.* $D/old $D/new
            cp -r $D/. $P/
            chown -R root:root $P/etc/dumbify $P/overlay $P/bin/dumbify-hosts $P/bin/dumbify-do
            chmod 755 $P/bin/dumbify-hosts $P/bin/dumbify-do
            for d in overlay priv-app/Dumbify* etc/dumbify etc/default-permissions; do
                find $P/$d -type d -exec chmod 755 {} +; find $P/$d -type f -exec chmod 644 {} +; done
            chmod 644 $P/etc/sysconfig/dumbify-component-overrides.xml $P/etc/init/dumbify-*.rc $P/etc/permissions/privapp-permissions-dumbify.xml $P/media/bootanimation.zip
            chcon -R u:object_r:system_file:s0 $P/etc/dumbify $P/etc/init/dumbify-*.rc \
                $P/priv-app/Dumbify* $P/etc/default-permissions $P/etc/permissions $P/etc/sysconfig $P/media
            chcon -R u:object_r:vendor_overlay_file:s0 $P/overlay/Dumbify*
            { chcon u:object_r:dumbify_hosts_exec:s0 $P/bin/dumbify-hosts && chcon u:object_r:dumbify_do_exec:s0 $P/bin/dumbify-do; } 2>/dev/null || echo "first install: run this again after a restart"
            rm -rf $D $P/etc/permissions/privapp-dumbify-test.xml $P/app/Dumbify{Launcher,Calculator,Calendar,Contacts,Gallery,Camera,Files}
            [ -n "$R" ] || rm -rf /data/system/package_cache        # or Android keeps its cached reading of the old apps
            '''


def written(adb, stage, at=''):
    """Puts it in place, and takes out what we replace or leave out."""
    adb('push', f'{stage}/.', '/data/local/tmp/dumbify')
    gone = ' '.join(f'$R/{p}/{n}' for n, p in REMOVED.items())
    return adb('shell', f'R={at}; {WRITE}\nrm -rf {gone}; sync; echo installed')


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('--check', action='store_true')
    a.add_argument('--serial', default='emulator-5582')
    a = a.parse_args()
    with tempfile.TemporaryDirectory() as t, ThreadPoolExecutor() as pool:
        work = Path(t)
        overlays, apps = compiled(work, pool)
        if a.check:
            return
        if not a.serial.startswith('emulator-'):
            raise SystemExit('This tool only writes to emulators. For the phone: scripts/install/make_phone_images.py')
        adb = lambda *c: run(SDK / 'platform-tools/adb', '-s', a.serial, *c, timeout=60)
        if adb('shell', 'id', '-un').strip() != 'root' or 'lineage' not in adb('shell', 'getprop', 'ro.build.flavor'):
            raise SystemExit('Needs the LineageOS emulator with `adb root` and `adb remount` done. See README.md.')
        allowed(adb)
        print(written(adb, staged(work, overlays, apps, True)))


if __name__ == '__main__':
    main()
