#!/bin/bash
# The calendar: that events are saved as typed, that repeating ones change and go as asked, and that reminders come on time.
# Needs a running emulator that has finished setup, with adb root. Empties the emulator's calendar. A little over a minute.
here=$(cd "$(dirname "$0")" && pwd); adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
tap() { "$here/tap.py" "$@" || bad=1; }
zone=$(a getprop persist.sys.timezone); at() { TZ=$zone date -j -f '%Y-%m-%d %H:%M:%S' "$1:00" +%s000; }       # a time on the phone, in milliseconds
rows() { a "content query --uri content://com.android.calendar/$1 --projection $2 ${3:+--where \"$3\"}" | sed 's/^Row: [0-9]* //'; }
# which days and times an event with this name falls on, from 4 January 2027 for four weeks
falls() { a "content query --uri content://com.android.calendar/instances/when/$(at '2027-01-04 00:00')/$(at '2027-02-01 00:00') --projection begin:title --sort begin" | sed -nE "s/.*begin=([0-9]+)000, title=$1\$/\1/p" | while read -r s; do TZ=$zone date -r "$s" '+%d %H:%M'; done | tr '\n' ' '; }
make() { a "am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/event --es title $1 --el beginTime $2 --el endTime $3 $4; sleep 2; input keyevent 111; sleep .5" >/dev/null; }
see() { a "am start -a android.intent.action.VIEW -d content://com.android.calendar/events/$1 --el beginTime $2; sleep 1.8" >/dev/null; }

a "input keyevent 224; wm dismiss-keyguard; pm clear com.android.providers.calendar; am force-stop org.dumbify.calendar; for p in READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do pm grant org.dumbify.calendar android.permission.\$p; done; logcat -b crash -c; sleep 1" >/dev/null

make Choir "$(at '2027-01-05 19:00')" "$(at '2027-01-05 20:30')" "--es rrule FREQ=WEEKLY"; tap Save@1.5
is "a weekly event is saved"             "$(falls Choir)" "05 19:00 12 19:00 19 19:00 26 19:00 "
is "with its length and a reminder"      "$(rows events duration:rrule:dtend "title='Choir'") $(rows reminders minutes)" "duration=P5400S, rrule=FREQ=WEEKLY, dtend=NULL minutes=10"
id=$(rows events _id "title='Choir'" | cut -d= -f2)
see "$id" "$(at '2027-01-12 19:01')"; tap Choir@.5; a "input keyevent 123; input text Concert; input keyevent 111; sleep .6"; tap Save "Only this one@1.5"
is "changing one leaves the others"      "$(falls Choir)/ $(falls ChoirConcert)" "05 19:00 19 19:00 26 19:00 / 12 19:00 "
see "$id" "$(at '2027-01-19 19:00')"; tap "7:00 PM"; a "input tap 235 1268; sleep .8"; tap Save "All of them@1.5"
is "moving all of them moves every one"  "$(falls Choir | wc -w | tr -d ' ') $(falls Choir | cut -c1-8)" "6 05 18:00"
is "and the one that was changed is still there once" "$(falls ChoirConcert)" "12 19:00 "
see "$id" "$(at '2027-01-26 18:00')"; tap Delete "Only this one@1.5"
is "deleting one leaves the others"      "$(falls Choir)" "05 18:00 19 18:00 "
see "$id" "$(at '2027-01-19 18:00')"; tap Delete "All of them@1.5"
is "deleting all of them"                "$(falls Choir)$(rows events _id "title='Choir'")" "No result found."

make Holiday 1799712000000 1799884800000 "--ez allDay true"; tap Save@1.5                              # 12 and 13 January, whole days
is "whole days stay whole days"          "$(rows events allDay:dtstart:dtend:eventTimezone "title='Holiday'")" "allDay=1, dtstart=1799712000000, dtend=1799884800000, eventTimezone=UTC"
soon=$(( $(a date +%s) + 612 ))
make Tea "${soon}000" "$((soon + 1800))000"; tap Save@1; a "input keyevent 3; sleep 11"
is "the reminder comes on time, and stays" "$(a "dumpsys notification --noredact | grep -A60 'NotificationRecord.*org.dumbify.calendar' | grep -m1 -oE 'android.title=String \([A-Za-z]+\)'")" "android.title=String (Tea)"
a "am start -a android.intent.action.VIEW -d content://com.android.calendar/events/$(rows events _id "title='Tea'" | cut -d= -f2); sleep 1.8" >/dev/null; tap Delete Delete@2
is "deleting it takes the reminder away" "$(a "dumpsys notification | grep -c 'NotificationRecord.*org.dumbify.calendar'")" 0
is "no crashes"                          "$(a "logcat -b crash -d | grep -c 'Process: org.dumbify'")" 0
a "pm clear com.android.providers.calendar; input keyevent 3" >/dev/null
exit $bad
