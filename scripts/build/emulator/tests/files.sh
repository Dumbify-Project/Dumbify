#!/bin/bash
# Files: that nothing is written over, that what is moved arrives whole, that Trash gives things back, and that a zip can't write
# outside its own folder. Needs a running emulator with adb root. Uses a folder of its own, "Try", in the emulator. About a minute.
here=$(cd "$(dirname "$0")" && pwd); adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.files
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
hold() { set -- $("$here/tap.py" -l | grep " $1\$" | tail -1); a "input swipe $1 $2 $1 $2 700; sleep .7" >/dev/null; }
T=/data/media/0/Try; S=/sdcard/Try
work=$(mktemp -d); trap 'rm -r "${work:?}"' EXIT
python3 - "$work" <<'P'
import sys, zipfile
w = sys.argv[1]
with zipfile.ZipFile(f'{w}/good.zip', 'w') as z: z.writestr('in/one.txt', 'one'); z.writestr('two.txt', 'two')
with zipfile.ZipFile(f'{w}/bad.zip', 'w') as z: z.writestr('../../out.txt', 'out')
P
a "input keyevent 224; wm dismiss-keyguard; pm clear $app; appops set $app MANAGE_EXTERNAL_STORAGE allow; rm -rf $S; mkdir -p $S/A $S/B; echo hello > $S/a.txt; echo other > $S/B/a.txt; head -c 3000000 /dev/urandom > $S/A/big.bin; logcat -b crash -c" >/dev/null
$adb push "$work/good.zip" "$work/bad.zip" $S/ >/dev/null 2>&1; sum=$(a "sha256sum $T/A/big.bin" | cut -c1-64)
a "am start -a android.intent.action.MAIN -c android.intent.category.APP_FILES; sleep 2" >/dev/null
tap "This phone@1.5"; a "input swipe 540 1900 540 300 250; sleep 1.2" >/dev/null; tap Try@1.5; is "a folder, folders first" "$("$here/tap.py" -l | grep -oE ' (A|B|a.txt|good.zip)$' | tr -d '\n')" " A B a.txt good.zip"
hold a.txt; tap Copy@1 B@1.5 "Copy here@2"
is "copied next to its namesake, not over it"  "$(a "cat $T/B/a.txt '$T/B/a (2).txt'" | tr '\n' ' ')" "other hello "
a "input keyevent 4; sleep 1.2"; hold A; tap Move@1 B@1.5 "Move here@2.5"
is "a folder moved, whole"                     "$(a "ls $T | grep -c '^A$'; sha256sum $T/B/A/big.bin" | cut -c1-64 | tr '\n' ' ')" "0 $sum "
a "input keyevent 4; sleep 1.2"; hold B; tap Move@1 B@1.5 "Move here@1"
is "not into itself"                           "$(says 'go into itself') $(a "ls $T/B | wc -l" | tr -d ' ')" "1 3"
tap Cancel@1; a "input keyevent 4; sleep 1.2"; tap good.zip@1 Unpack@2.5
is "unpacked"                                  "$(a "cat $T/good/in/one.txt $T/good/two.txt")" onetwo
tap bad.zip@1 Unpack@2.5; is "a zip that reaches outside gets nothing" "$(a "ls $T | grep -c '^bad$'; find /data/media/0 -name out.txt | wc -l" | tr -d ' ' | tr '\n' ' ')" "0 0 "
hold B; tap Delete@.8 Delete@3; is "a folder to Trash" "$(a "ls $T | grep -c '^B$'")" 0
a "input keyevent 4; sleep 1; input keyevent 4; sleep 1.2"; tap Trash@2 big.bin@.8 Restore@2.5
is "and one file back in its place"            "$(a "sha256sum $T/B/A/big.bin" | cut -c1-64)" "$sum"
a "input keyevent 4; sleep 1.2"; tap "This phone@1.5"; a "input swipe 540 1900 540 300 250; sleep 1.2" >/dev/null; tap Try@1.2 "New folder@1"; a "input text New; sleep .4"; tap "Make it@1.5"
is "a new folder"                              "$(a "ls $T | grep -c '^New$'")" 1
is "opened for downloads"                      "$(a "am start -a android.intent.action.VIEW_DOWNLOADS >/dev/null; sleep 2"; "$here/tap.py" -l | grep -c ' Downloads$')" 1
is "no crashes"                                "$(a "logcat -b crash -d | grep -c 'Process: org.dumbify'")" 0
a "am force-stop $app; rm -rf $S; input keyevent 3" >/dev/null
exit $bad
