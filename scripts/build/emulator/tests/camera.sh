#!/bin/bash
# The camera, with the emulator's pretend one: photos are saved the right way up, other apps get theirs, and over the lock only what
# was just taken can be seen. Videos can't be tried here: the emulator has no media service. Empties the emulator's pictures. About a minute.
here=$(cd "$(dirname "$0")" && pwd); adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.camera
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
photos() { a "ls /data/media/0/DCIM/Camera | grep -c '^IMG_'"; }
press() { a "input tap 540 2040; sleep ${1:-3}" >/dev/null; }          # the shutter. Finding it by its words takes 10 s: a moving picture is never at rest
front() { a "dumpsys window | grep -m1 mCurrentFocus" | sed 's/.*u0 //; s/}//; s/.*\.//'; }
a "input keyevent 224; wm dismiss-keyguard; pm clear $app; pm grant $app android.permission.CAMERA; pm grant $app android.permission.RECORD_AUDIO; content delete --uri content://media/external/images/media; rm -rf /sdcard/DCIM/Camera; mkdir -p /sdcard/DCIM/Camera; logcat -b crash -c; am start -a android.media.action.STILL_IMAGE_CAMERA; sleep 4" >/dev/null
is "it is the phone's camera"              "$(front)" MainActivity
is "the camera is open"                    "$(a "dumpsys media.camera | grep -c 'Client Package Name: $app'")" 1
press; is "a photo"         "$(photos)" 1
a "input keyevent 25; sleep 3" >/dev/null; is "and one with the volume key" "$(photos)" 2
f=$(a "ls /data/media/0/DCIM/Camera/* | head -1"); work=$(mktemp -d); trap 'rm -r "${work:?}"' EXIT; $adb pull -q "$f" "$work/p.jpg" >/dev/null 2>&1 || $adb pull "$f" "$work/p.jpg" >/dev/null
is "a whole picture, no place in it"       "$(file "$work/p.jpg" | grep -c 'JPEG image') $(sips -g all "$work/p.jpg" | grep -ci gps)" "1 0"
a "input tap 294 174; sleep .8" >/dev/null; press .3; is "the self-timer waits" "$(photos)" 2; sleep 5; is "and then takes it" "$(photos)" 3
a "input tap 180 2040; sleep 2" >/dev/null; is "the last one opens in the Gallery" "$(front)" ViewActivity
a "am force-stop $app; pm clear $app; pm grant $app android.permission.CAMERA; am start -a android.media.action.IMAGE_CAPTURE; sleep 3.5" >/dev/null
tap "Take a photo@3"; is "for another app: asks if it is good" "$(says 'Use it') $(photos)" "1 3"
tap Again@2.5; is "or takes another"       "$(says 'Take a photo')" 1
a "am force-stop $app; locksettings set-pin 1234; input keyevent 223; sleep 1.5; input keyevent 224; sleep 1; am start -a android.media.action.STILL_IMAGE_CAMERA_SECURE; sleep 4" >/dev/null
# No tap.py from here on: it restarts accessibility services, and our lock screen, which is one, then comes back over the camera.
a "input tap 180 2040; sleep 1.2" >/dev/null; is "over the lock, nothing older to see" "$(front)" LockedActivity
press; is "it takes one"    "$(photos)" 4
a "input tap 180 2040; sleep 2" >/dev/null; is "shows that one"    "$(front)" ViewActivity
a "input swipe 900 1200 200 1200 150; sleep 1" >/dev/null; is "alone, with no way to share" "$(front) $(says 'Photo') $(says 'Share')" "ViewActivity 1 0"
a "input keyevent 223; sleep 1; input keyevent 224; sleep 1; input swipe 540 1900 540 900 200; sleep 1.5; input text 1234; input keyevent 66; sleep 1.2; locksettings clear --old 1234; input keyevent 3; sleep 1" >/dev/null
is "closed when nobody looks"              "$(a "dumpsys media.camera | grep -c 'Client Package Name: $app'")" 0
is "no crashes"                            "$(a "logcat -b crash -d | grep -c 'Process: org.dumbify'")" 0
a "content delete --uri content://media/external/images/media; am force-stop $app" >/dev/null
exit $bad
