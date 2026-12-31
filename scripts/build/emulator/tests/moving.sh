#!/bin/bash
# Wallpapers that move: that each is there and dark enough for white words, that it moves on the home screen and the lock, that it comes
# to rest, and that battery saver keeps it still. Needs a running, finished-setup emulator with adb root, and ffmpeg. A minute and a half.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; us=org.dumbify.launcher
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
work=$(mktemp -d); trap 'rm -r "${work:?}"; a "cmd power set-mode 0; dumpsys battery reset; locksettings clear --old 1234; wm dismiss-keyguard"' EXIT
frames() { a "dumpsys gfxinfo $us reset >/dev/null; sleep $1; dumpsys gfxinfo $us" | sed -n 's/^Total frames rendered: //p' | head -1; }
# How different two moments are, in the middle of the screen where no clock is. 0 is the same
change() { for i in 1 2; do $adb exec-out screencap -p > "$work/$i.png"; [ $i = 1 ] && sleep 3; done
    for i in 1 2; do ffmpeg -v error -y -i "$work/$i.png" -vf crop=1080:260:0:1420 -f rawvideo -pix_fmt gray "$work/$i"; done
    python3 -c 'import sys; a, b = (open(f, "rb").read() for f in sys.argv[1:]); print(sum(abs(x - y) for x, y in zip(a, b)) // 1000)' "$work/1" "$work/2"; }
light() { for _ in 1 2 3 4; do a "sleep 1.5"; $adb exec-out cat /data/system/users/0/wallpaper > "$work/w"; ffmpeg -v quiet -i "$work/w" -f null - && break; done     # it may still be being written
    ffmpeg -v error -i "$work/w" -vf scale=16:30:flags=area,format=rgb24 -f rawvideo - | python3 -c '
import sys; b = sys.stdin.buffer.read(); f = lambda v: ((v / 255 + .055) / 1.055) ** 2.4 if v > 10 else v / 3294
l = [.2126 * f(b[i]) + .7152 * f(b[i + 1]) + .0722 * f(b[i + 2]) for i in range(0, len(b), 3)]; print("dark enough" if l and sum(l) / len(l) < .15 and max(l) < .35 else "too bright", )'; }

a "input keyevent 224; wm dismiss-keyguard; sleep 1; logcat -b crash -c; logcat -c" >/dev/null
for w in Silk Lanterns Drift Snow Dusk Aurora; do
    a "am start -n $us/.MainActivity --es page Wallpaper; sleep 1.2" >/dev/null; tap $w@2.5
    [ $w = Silk ] && is "the page stays where it is" "$("$here/tap.py" -l | grep -c 'Lanterns$')" 1
    is "$w: chosen, and white words can be read on it" "$(a settings get secure dumbify_wall) $(light)" "$(echo $w | tr A-Z a-z) dark enough"
done
a "input keyevent 3; sleep 1.5"
is "it moves on the home screen"               "$([ "$(change)" -gt 60 ] && echo yes)" yes
a "input tap 540 1500"; n=$(frames 3); is "no more often than it needs to" "$([ "$n" -gt 45 ] && [ "$n" -lt 260 ] && echo yes)" yes
a "input keyevent 3; sleep 34"; is "left alone, it rests, and nothing is drawn" "$(frames 3)" 0
a "input tap 540 1500; sleep 4.5"; is "a touch wakes it" "$([ "$(frames 2)" -gt 30 ] && echo yes)" yes
a "locksettings set-pin 1234; input keyevent 223; sleep 2; input keyevent 224; sleep 4.5" >/dev/null
is "it moves on the lock screen"               "$([ "$(change)" -gt 60 ] && echo yes)" yes
a "input swipe 540 1900 540 900 200; sleep 1.2; input text 1234; input keyevent 66; sleep 1.5; locksettings clear --old 1234; dumpsys battery unplug; sleep 1; cmd power set-mode 1; input keyevent 223; sleep 1.5; input keyevent 224; wm dismiss-keyguard; sleep 1; input keyevent 3; sleep 6" >/dev/null
a "sleep 3"; is "with battery saver on, it stands still"    "$(frames 3)" 0
a "cmd power set-mode 0; dumpsys battery reset; am start -n $us/.MainActivity --es page Wallpaper; sleep 1.2; input swipe 540 2000 540 500 200; sleep 1.2" >/dev/null; tap Ripple@2.5
is "a picture again, everywhere"               "$(a settings get secure dumbify_wall)" ""
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "Process: org.dumbify") $(a 'logcat -d' | grep -c 'DumbifyMoving')" "0 0"
exit $bad
