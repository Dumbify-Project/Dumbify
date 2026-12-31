#!/bin/bash
# The gallery: that nothing leaves without being asked for, that Trash gives things back, and that a locked phone shows no more
# than the camera hands over. Pictures only: the emulator has no media service, so it can't take in a video.
# Needs a running emulator that has finished setup, with adb root. Empties the emulator's pictures. About a minute and a half.
here=$(cd "$(dirname "$0")" && pwd); adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.gallery
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
files() { a "find /data/media/0 -name '*.jpg' -not -path '*/Android/*' -not -path '*/.thumbnails/*' | grep -c $1"; }              # the real storage: the usual way in hides Trash
open_() { a "am force-stop $app; am start -a android.intent.action.MAIN -c android.intent.category.APP_GALLERY; sleep 2.5" >/dev/null; }
# Where the pictures are on the screen, newest first. $1: tap or hold, the rest: which ones
photo() { local how=$1 all n; shift; all=$("$here/tap.py" -l | grep -E '^[0-9]+ [0-9]+ (Photo|Video), '); for n in "$@"; do set -- $(echo "$all" | sed -n "${n}p"); if [ $how = hold ]; then a "input swipe $1 $2 $1 $2 700; sleep .7"; else a "input tap $1 $2; sleep ${pause:-.8}"; fi; done >/dev/null; }
front() { a "dumpsys window | grep -m1 mCurrentFocus" | sed 's/.*u0 //; s/}//; s/.*\.//'; }

work=$(mktemp -d); trap 'rm -r "${work:?}"' EXIT
python3 - "$work" <<'P'
import struct, subprocess, sys
# Four small pictures. The last says it was taken in August 2025, without saying in which time zone.
def exif(date):
    d = date.encode() + b'\0'; tiff = b'MM\0*' + struct.pack('>I', 8) + struct.pack('>H', 1) + struct.pack('>HHII', 0x0132, 2, len(d), 26) + struct.pack('>I', 0) + d
    return b'\xff\xe1' + struct.pack('>H', len(tiff) + 8) + b'Exif\0\0' + tiff
for i, c in enumerate(('red', 'green', 'blue', 'white')):
    f = f'{sys.argv[1]}/p{i}.ppm'; rgb = {'red': (200, 60, 50), 'green': (60, 150, 80), 'blue': (50, 90, 180), 'white': (240, 240, 235)}[c]
    open(f, 'wb').write(b'P6 640 480 255\n' + bytes(rgb) * (640 * 480))
    subprocess.run(['sips', '-s', 'format', 'jpeg', f, '--out', f'{sys.argv[1]}/{c}.jpg'], check=True, capture_output=True)
    b = open(f'{sys.argv[1]}/{c}.jpg', 'rb').read()
    if c == 'white': open(f'{sys.argv[1]}/{c}.jpg', 'wb').write(b[:2] + exif('2025:08:14 19:45:00') + b[2:])
P
a "input keyevent 224; wm dismiss-keyguard; pm clear $app; for p in READ_MEDIA_IMAGES READ_MEDIA_VIDEO READ_MEDIA_VISUAL_USER_SELECTED; do pm grant $app android.permission.\$p; done; content delete --uri content://media/external/images/media; content delete --uri 'content://media/external/images/media?includeTrashed=1'; rm -rf /sdcard/DCIM/Camera; mkdir -p /sdcard/DCIM/Camera; logcat -b crash -c" >/dev/null
for c in red green blue white; do $adb push -q "$work/$c.jpg" /sdcard/DCIM/Camera/ >/dev/null; done
a "for c in red green blue white; do am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/DCIM/Camera/\$c.jpg; done; sleep 2" >/dev/null

open_
is "four pictures"                             "$(says '^[0-9]* [0-9]* Photo, ')" 4
is "an old one is with its own month"          "$(says 'August 2025$')" 1
pause=1.5 photo tap 1; tap Delete@.8 Cancel@.8
is "deleting asks first"                       "$(files /Camera/[a-z]) $(files trashed)" "4 0"
tap Delete@.8 Delete@1.5; a "input keyevent 4; sleep 1.5"
is "deleted: in Trash, not gone"             "$(files /Camera/[a-z]) $(files trashed) $(says 'Photo, ')" "3 1 3"
tap Trash@1.5; photo tap 1; tap "Restore@2"
is "put back"                                  "$(files trashed)" 0
tap Photos@1.5; is "and in its place again"    "$(says 'Photo, ')" 4
photo hold 1; photo tap 2; is "holding one chooses several" "$(says '2 chosen')" 1
tap Delete@.6 Delete@2 Trash@1.5; photo tap 1 2; tap "Delete for good@.6" "Delete for good@2"
is "for good is for good"                      "$(files /Camera/[a-z]) $(files trashed)" "2 0"

id=$(a "content query --uri content://media/external/images/media --projection _id --sort _id" | sed -n '1s/.*=//p'); one=content://media/external/images/media/$id
a "am force-stop $app; locksettings set-pin 1234; input keyevent 223; sleep 1.5; input keyevent 224; sleep 1; am start -a android.provider.action.REVIEW_SECURE -d $one -t image/jpeg; sleep 2" >/dev/null
is "from the camera, over the lock"            "$(front) $(says 'Photo')" "ViewActivity 1"
is "with no way to share"                      "$(says '^[0-9]* [0-9]* Share')" 0
a "input swipe 900 1200 200 1200 150; sleep 1.2"; is "and nothing beside it" "$(front) $(says 'Photo')" "ViewActivity 1"
a "am force-stop $app; am start -n $app/.ViewActivity -a android.provider.action.REVIEW_SECURE; sleep 1.5" >/dev/null
is "asked for nothing, it shows nothing"       "$(front | grep -c ViewActivity)" 0
a "am start -n $app/.MainActivity; sleep 1.5" >/dev/null; is "the gallery stays behind the lock" "$(a "dumpsys window | grep -m1 mCurrentFocus" | grep -c gallery)" 0
a "input keyevent 223; sleep 1.2; input keyevent 224; sleep 1.2; input swipe 540 1900 540 900 200; sleep 1.5; input text 1234; input keyevent 66; sleep 1.2; locksettings clear --old 1234" >/dev/null
is "no crashes"                                "$(a "logcat -b crash -d | grep -c 'Process: org.dumbify'")" 0
a "content delete --uri content://media/external/images/media; am force-stop $app; input keyevent 3" >/dev/null
exit $bad
