#!/bin/bash
# The gallery's vault: that what goes in is encrypted and gone from outside, that only the PIN opens it, that it locks itself, and
# that what comes out is the same to the last byte. Needs a running emulator with adb root. Empties its pictures and its vault. About a minute.
here=$(cd "$(dirname "$0")" && pwd); adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.gallery
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
# Looks the keys up once, then types them all in one go.
pin() { [ -n "${keys:-}" ] || keys=$("$here/tap.py" -l); a "$(for k in $(echo "$1" | sed 's/./& /g') Enter; do echo "$keys" | awk -v k="$k" '$3 == k && NF == 3 { print "input tap " $1 " " $2 "; sleep .1;" }'; done) sleep ${wait:-2}" >/dev/null; }
# Where the pictures are on the screen, newest first, once that many are there. $1: tap or hold, the rest: which ones
photo() { local how=$1 all n; shift; for _ in 1 2 3 4 5; do all=$("$here/tap.py" -l | grep -E '^[0-9]+ [0-9]+ (Photo|Video), '); [ "$(echo "$all" | grep -c .)" -ge "${@: -1}" ] && break; sleep .6; done; for n in "$@"; do set -- $(echo "$all" | sed -n "${n}p"); if [ $how = hold ]; then a "input swipe $1 $2 $1 $2 700; sleep .7"; else a "input tap $1 $2; sleep ${pause:-.8}"; fi; done >/dev/null; }
V=/data/data/$app/no_backup/vault

work=$(mktemp -d); trap 'rm -r "${work:?}"' EXIT
python3 - "$work" <<'P'
import subprocess, sys
for c, rgb in (('red', (200, 60, 50)), ('blue', (50, 90, 180))):
    f = f'{sys.argv[1]}/p.ppm'; open(f, 'wb').write(b'P6 1600 1200 255\n' + b''.join(bytes((rgb[0], (rgb[1] + x * y // 700) % 256, rgb[2])) for y in range(1200) for x in range(1600)))
    subprocess.run(['sips', '-s', 'format', 'jpeg', '-s', 'formatOptions', '100', f, '--out', f'{sys.argv[1]}/{c}.jpg'], check=True, capture_output=True)
P
a "input keyevent 224; wm dismiss-keyguard; pm clear $app; for p in READ_MEDIA_IMAGES READ_MEDIA_VIDEO READ_MEDIA_VISUAL_USER_SELECTED ACCESS_MEDIA_LOCATION; do pm grant $app android.permission.\$p; done; content delete --uri content://media/external/images/media; content delete --uri 'content://media/external/images/media?includeTrashed=1'; rm -rf /sdcard/DCIM/Camera; mkdir -p /sdcard/DCIM/Camera; logcat -b crash -c" >/dev/null
for c in red blue; do $adb push -q "$work/$c.jpg" /sdcard/DCIM/Camera/ >/dev/null; done
a "for c in red blue; do am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/DCIM/Camera/\$c.jpg; done; sleep 2; am start -a android.intent.action.MAIN -c android.intent.category.APP_GALLERY; sleep 2" >/dev/null
sum=$(shasum -a 256 "$work/red.jpg" "$work/blue.jpg" | cut -c1-64 | sort | tr '\n' ' ')

photo hold 1; photo tap 2
tap Hide@1.5; is "without a PIN, it asks for one"  "$(says 'Choose a PIN')" 1
wait=1 pin 2580; wait=1 pin 2581; is "two different ones won't do" "$(says 'the same')" 1
wait=1 pin 2580; wait=5 pin 2580
is "both hidden"                               "$(says 'Photo, ') $(a "ls $V | grep -c '\.v'")" "2 2"
is "and gone from outside"                     "$(a "find /data/media/0 -name '*.jpg' -not -path '*/Android/*' -not -path '*/.thumbnails/*' | wc -l" | tr -d ' ')" 0
$adb pull -q "$V" "$work/v" >/dev/null 2>&1 || $adb pull "$V" "$work/v" >/dev/null
is "nor in Android's store of small ones"      "$(a "ls /data/media/0/DCIM/.thumbnails /data/media/0/Pictures/.thumbnails 2>/dev/null | grep -c '^[0-9]*\\.jpg'")" 0
is "nothing readable in the files"             "$(grep -laE 'JFIF|image/jpeg|red\.jpg|DCIM' "$work"/v/* | wc -l | tr -d ' ')" 0
is "no screenshots of it"                      "$(a "dumpsys window windows" | grep -A12 'VaultActivity' | grep -c 'SECURE')" 1
pause=2 photo tap 1; is "one opens" "$(a "dumpsys window | grep -m1 mCurrentFocus" | grep -c ViewActivity) $(says 'Take out')" "1 1"
a "input keyevent 3; sleep 1.5; am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $app/.MainActivity; sleep 2" >/dev/null
is "leaving locks it"                          "$(says 'Photo, ')" 0
a "am force-stop $app; am start -a android.intent.action.MAIN -c android.intent.category.APP_GALLERY; sleep 2" >/dev/null
tap Vault@1.5; wait=2 pin 1111; is "a wrong PIN" "$(says 'Wrong PIN') $(says 'Photo, ')" "1 0"
for i in 1 2 3 4; do wait=1.6 pin 1111; done; is "after five, it makes one wait" "$(says 'Try again in')" 1
a "am force-stop $app; am start -a android.intent.action.MAIN -c android.intent.category.APP_GALLERY; sleep 2" >/dev/null; tap Vault@1.5
is "starting it again doesn't help"            "$(says 'Try again in')" 1
sleep 30; wait=2.5 pin 2580; is "the right one" "$(says 'Photo, ')" 2
photo hold 1; photo tap 2; tap "Take out@4"
is "out again, the same to the last byte"      "$(a "cat /dev/null; for f in /data/media/0/DCIM/Camera/*.jpg; do sha256sum \$f; done" | cut -c1-64 | sort | tr '\n' ' ')" "$sum"
is "and nothing left behind"                   "$(a "ls $V | wc -l" | tr -d ' ')" 0
is "no crashes"                                "$(a "logcat -b crash -d | grep -c 'Process: org.dumbify'")" 0
exit $bad
