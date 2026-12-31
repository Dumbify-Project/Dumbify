#!/bin/bash
# Notes: writing, lists to tick, undo, that everything is saved by itself, searching, Trash, what other apps share, and files out and in.
# Needs an emulator with adb root and the app on it. A minute and a half. Empties the app's own notes.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.notes; N=/data/data/$app/files/notes
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
files() { a "ls $N 2>/dev/null | grep -c json"; }
# The words of the only note, or of the one that says $1, with / for a new line
note() { $adb exec-out "cat $N/*.json" | python3 -c '
import json, sys
d, s, i = json.JSONDecoder(), sys.stdin.read(), 0
while i < len(s):
    o, i = d.raw_decode(s, i)
    if sys.argv[1] in o["text"]: print(o["text"].replace("\n", "/"))' "${1:-}"; }
open() { a "am start -n $app/.MainActivity; sleep ${1:-1.5}" >/dev/null; }
trap 'a "rm -f /sdcard/Download/Notes.zip; am force-stop '$app'"' EXIT

a "input keyevent 224; wm dismiss-keyguard; pm clear $app; logcat -b crash -c" >/dev/null
is "it has no way to the internet"             "$(a "dumpsys package $app" | grep -c 'permission.INTERNET')" 0
open 2; is "it begins empty"                   "$(says 'Nothing here yet')" 1
tap New@2 Back@1; is "an empty note was never there" "$(files)" 0
tap New@2; a "input text Weekend; input keyevent 66; sleep .3"; tap Checklist@.5
a "input text milk; input keyevent 66; input text stamps; input keyevent 66; input keyevent 66; input text later; sleep 1"
is "a list goes on by itself, and ends"        "$(note)" "Weekend/☐milk/☐stamps/later"
a "input tap 82 520; sleep .9"; is "a tap ticks a box"  "$(note)" "Weekend/☑milk/☐stamps/later"
is "without a keyboard or a cursor there"      "$("$here/tap.py" -l | grep -c 'Weekend')" 1
tap Undo@.9; is "undo"                         "$(note)" "Weekend/☐milk/☐stamps/later"
tap Redo@.9; is "and redo"                     "$(note)" "Weekend/☑milk/☐stamps/later"
a "input text ' x'; sleep .1; kill -9 \$(pidof $app); sleep 1"; open 2
is "killed while writing, only the last half second is lost" "$(note | grep -c '^Weekend/☑milk/☐stamps/later')" 1
is "the overview says how far it is"           "$(says '1 of 2 done')" 1
tap "New@2"; a "input text 'Wifi cabin'; sleep .9"; tap "Pin to the top@.6" Back@1.2
is "a pinned one is first"                     "$("$here/tap.py" -l | grep -E '[0-9] (Wifi cabin|Weekend)$' | head -1 | cut -d' ' -f3-)" "Wifi cabin"
tap Search@.8; a "input text MILK; sleep .8"; is "it finds what a note says" "$(says '[0-9] Weekend$') $(says '[0-9] Wifi cabin$')" "1 0"
a "am force-stop $app"; open 2
set -- $("$here/tap.py" -l | grep '[0-9] Weekend$'); a "input swipe $1 $2 $1 $2 700; sleep .8"; tap "Move to Trash@1.2"
is "holding one offers Trash"                  "$(says '[0-9] Weekend$')" 0
tap More@1 Trash@1.5; is "it is in there"      "$(says '[0-9] Weekend$')" 1
tap Weekend@1 Restore@1; a "input keyevent 4; sleep 1.2"; is "and comes back" "$(says '[0-9] Weekend$')" 1
a "am start -a android.intent.action.SEND -t text/plain -n $app/.EditActivity --es android.intent.extra.SUBJECT Recipe --es android.intent.extra.TEXT '- [ ] flour'; sleep 2" >/dev/null
is "another app can share something into it"   "$(note Recipe)" "Recipe/☐flour"
tap Back@1; open; was=$(note | sort); a "rm -f /sdcard/Download/Notes*.zip"
tap More@1 "Save all as files@2.5" SAVE@2.5; is "all of them go into one file" "$(says 'notes are saved') $(a 'ls /sdcard/Download | grep -c Notes.zip')" "1 1"
is "as text anyone can read"                   "$($adb exec-out cat /sdcard/Download/Notes.zip > /tmp/notes.$$; unzip -p /tmp/notes.$$ Weekend.txt | head -2 | tr '\n' '/'; rm /tmp/notes.$$)" "Weekend/- [x] milk/"
tap OK@.6; a "pm clear $app" >/dev/null; open 2; is "gone"  "$(files)" 0
tap More@1 "Bring in files@2.5" Notes.zip@2.5; is "and back again, the same" "$(note | sort)" "$was"
tap OK@.6
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "Process: $app")" 0
exit $bad
