#!/bin/bash
# Reminders: that plain words become a day and a time, that it says so to the minute, that Done and Later do what they say, that one that
# repeats comes back, and that a restart loses nothing. Needs an emulator with adb root and the app on it, moves its clock and restarts the
# app, not the phone. A minute and a half. Empties the app's own reminders. when.sh tries the words themselves.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.reminders
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
# Something about the reminder called $1, as python: i is it, d everything
of() { $adb exec-out cat /data/data/$app/files/reminders.json | python3 -c '
import json, sys
d = json.load(sys.stdin); i = next((x for x in d["reminders"] if x["title"] == sys.argv[1] and not x["done"]), None)
print(eval(sys.argv[2]))' "$1" "$2" 2>/dev/null; }
up() { a "dumpsys notification --noredact" | awk -v a="pkg=$app" '/NotificationRecord\(/ { on = index($0, a) } on && /android.title=/' | sed 's/.*String (\(.*\))/\1/' | sort | tr '\n' ','; }
alarm() { a "dumpsys alarm" | grep -A3 "RTC_WAKEUP.*$app" | grep -o 'origWhen=[0-9-]* [0-9:]*' | head -1 | cut -d= -f2; }
until_is() { for _ in $(seq "$3"); do [ "$($1)" = "$2" ] && break; sleep .5; done; $1; }
add() { a "input text '$(echo "$1" | sed 's/ /%s/g')'; sleep .5; input keyevent 66; sleep .7"; }
press() { a "am broadcast --user 0 -n $app/.Remind -a $1 --el id $(of "$2" 'i["id"]'); sleep .8" >/dev/null; }
clock() { a "date $1; sleep .8" >/dev/null; }                      # MMDDhhmmYYYY
open() { a "am start -n $app/.MainActivity; sleep ${1:-1.5}" >/dev/null; }
trap 'a "settings put global auto_time 1; am force-stop '$app'"' EXIT

a "input keyevent 224; wm dismiss-keyguard; pm clear $app; pm grant $app android.permission.POST_NOTIFICATIONS; settings put global auto_time 0; logcat -b crash -c" >/dev/null
clock 010610002027                                                  # Wednesday, 6 January 2027, 10 in the morning
is "it has no way to the internet"             "$(a "dumpsys package $app" | grep -c 'permission.INTERNET')" 0
open 2; is "it begins empty"                   "$(says 'Nothing for today')" 1
a "input tap 400 2050; sleep .6"
add "Oven in 20 minutes"; is "in 20 minutes"   "$(of Oven 'i["day"], i["time"]' | grep -c "2027-01-06.*10:2")" 1
add "Call mom tomorrow at 5pm"; is "tomorrow at 5" "$(of 'Call mom' 'i["day"] + " " + i["time"]')" "2027-01-07 17:00"
a "input keyevent 4; sleep .8"                                       # what says where it went
add "Water plants every other day at 8"; is "every other day" "$(of 'Water plants' 'i["day"], i["repeat"], i["every"]')" "('2027-01-07', 'DAYS', 2)"
a "input keyevent 4; sleep .8"; add "Read a book"; is "and just today" "$(of 'Read a book' 'i["day"], i.get("time")')" "('2027-01-06', None)"
is "the next alarm is set for the first of them" "$(alarm | cut -c1-15)" "2027-01-06 10:2"
a "input keyevent 3"; is "nothing is said early" "$(up)" ""
clock 010610212027; is "it says so in time"    "$(until_is up "Oven," 8)" "Oven,"
is "loud enough to pass the launcher's digest" "$(a "dumpsys notification --noredact" | grep "pkg=$app" | grep -c 'category=alarm\|channel=reminders')" 1
press hour Oven; is "in an hour: it goes away" "$(up)" ""
is "and is set for then"                       "$(alarm | cut -c1-15)" "2027-01-06 11:2"
clock 010611222027; is "and says so again"     "$(until_is up "Oven," 8)" "Oven,"
press done Oven; is "Done takes it off"        "$(up) $(of Oven 'i')" " None"
clock 010708012027; is "the next morning"      "$(until_is up "Water plants," 8)" "Water plants,"
a "kill -9 \$(pidof $app); sleep .5; am broadcast --user 0 -n $app/.Remind -a android.intent.action.TIME_SET; sleep 1" >/dev/null
is "nothing is said twice, or forgotten"       "$(up)" "Water plants,"
press done "Water plants"; is "one that repeats comes back" "$(of 'Water plants' 'i["day"] + " " + i["time"]')" "2027-01-09 08:00"
is "and what was done is kept"                 "$(of x 'sum(1 for r in d["reminders"] if r["done"])')" 2
clock 010717012027; is "at 5 the next"         "$(until_is up "Call mom," 8)" "Call mom,"
press tomorrow "Call mom"; is "tomorrow is tomorrow, at 5" "$(alarm)" "2027-01-08 17:00:00"
clock 011512002027; is "a week without the phone: each once" "$(until_is up "Call mom,Water plants," 8)" "Call mom,Water plants,"
press done "Water plants"; is "and on it goes, not through every day missed" "$(of 'Water plants' 'i["day"]')" "2027-01-17"
open; is "what is late is on the page for today" "$(says 'Late$') $(says '[0-9] Call mom$') $(says '[0-9] Read a book$')" "1 1 1"
set -- $("$here/tap.py" -l | grep "Tick Read a book"); a "input tap $1 $2; sleep .4; input tap $1 $2; sleep 2.2"; is "a slip can be taken back" "$(of 'Read a book' 'i is not None')" True
tap "Tick Read a book@2.2"; is "ticking does it" "$(of 'Read a book' 'i')" None
tap Done@1.2; is "it is under Done"            "$(says '[0-9] Read a book$')" 1
tap Lists@1.2 "New list@1.5"; a "input text House; sleep .4"; tap Save@1.3 House@1.5
a "input tap 400 2250; sleep .6"; add "Fix the tap next friday"; is "written in a list, it is in that list" "$(of 'Fix the tap' 'i["day"], i["list"] == d["lists"][0]["id"]')" "('2027-01-22', True)"
a "input keyevent 4; sleep .4; input keyevent 4; sleep 1; am start -a android.intent.action.SEND -t text/plain -n $app/.EditActivity --es android.intent.extra.TEXT 'Dentist on monday at 9am'; sleep 2" >/dev/null; tap Save@1
is "another app can hand one over"             "$(of Dentist 'i["day"] + " " + i["time"]')" "2027-01-18 09:00"
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "Process: $app")" 0
exit $bad
