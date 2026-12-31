#!/bin/bash
# The clock: that alarms and timers ring when they should, and only then. Moves the emulator's time around and puts it back.
#   clock.sh           about a minute
#   clock.sh restart   an alarm after a restart, before anyone has unlocked the phone. About a minute more
# Needs a running emulator that has finished setup, with adb root.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.clock
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
next() { a "dumpsys alarm | grep -A1 'Next alarm clock information' | tail -1" | sed -nE 's/.* = ([0-9-]+ [0-9:]+)\.[0-9]+ = .*/\1/p'; }
ringing() { a "dumpsys window | grep -c 'mCurrentFocus.*RingActivity'; dumpsys audio | grep -cE 'state:started.*USAGE_ALARM'" | tr '\n' ' '; }
to() { a "date $1; sleep ${2:-4}" >/dev/null; }                                   # MMDDhhmmYYYY.ss
alarm() { a "am start -a android.intent.action.SET_ALARM --ei android.intent.extra.alarm.HOUR $1 --ei android.intent.extra.alarm.MINUTES $2 --ez android.intent.extra.alarm.SKIP_UI true $3; sleep .7" >/dev/null; }
timer() { a "am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH $1 --ez android.intent.extra.alarm.SKIP_UI true; sleep .7" >/dev/null; }
dark() { a "input keyevent 223; sleep 1.2"; }
clean() { a "pm clear $app; for p in android.permission.POST_NOTIFICATIONS org.codeaurora.permission.POWER_OFF_ALARM; do pm grant $app \$p; done" >/dev/null; }
home() { a "input keyevent 224; wm dismiss-keyguard; input keyevent 3; sleep .8"; }
back() { a "setprop persist.sys.timezone $zone; date $(TZ=$zone date +%m%d%H%M%Y.%S); settings put global auto_time 1" >/dev/null; }
zone=$(a getprop persist.sys.timezone)
days="--eial android.intent.extra.alarm.DAYS 2,3,4,5,6"; saved=/data/user_de/0/$app/shared_prefs/clock.xml

home; clean; a "settings put global auto_time 0"
if [ "$1" = restart ]; then
    to 010406552027.00 1; alarm 7 0; a "locksettings set-pin 1234; sync" >/dev/null
    $adb reboot; $adb wait-for-device; for i in $(seq 90); do [ "$(a getprop sys.boot_completed)" = 1 ] && break; sleep 1; done
    $adb root >/dev/null; sleep 2; $adb wait-for-device
    is "nobody has unlocked it"               "$(a "dumpsys activity | grep -m1 -oE 'RUNNING_LOCKED|RUNNING_UNLOCKED'")" RUNNING_LOCKED
    is "the alarm is still set"               "$(next | cut -d' ' -f2)" 07:00:00
    a "settings put global auto_time 0"; dark; to 010406592027.56 9
    is "it rings, screen and sound"           "$(ringing)" "1 1 "
    a "input tap 540 2220; sleep 1.2; locksettings clear --old 1234" >/dev/null; back; a "sleep 1"; home; clean; exit $bad
fi

to 010406002027.00 1                                                               # a Monday
alarm 7 0; alarm 6 30 "$days"
is "the earlier alarm comes first"            "$(next)" "2027-01-04 06:30:00"
is "the phone is told to switch on for it"    "$(a "dumpsys activity broadcasts history | grep -c 'poweroffalarm.action.SET_ALARM'" | sed 's/^[1-9][0-9]*$/yes/')" yes
dark; to 010406292027.58
is "it rings on a dark phone, with sound"     "$(ringing)" "1 1 "
is "and is set again for tomorrow"            "$(next)" "2027-01-04 07:00:00"
a "input tap 540 1945; sleep 1.3"
is "Snooze stops it"                          "$(ringing)" "0 0 "
is "for ten minutes"                          "$(next | cut -c1-16)" "2027-01-04 06:40"
to 010406392027.58 5
is "then it rings again"                      "$(ringing)" "1 1 "
a "input tap 540 2220; sleep 1.3"
is "Stop stops it"                            "$(ringing)" "0 0 "
is "the next one is next"                     "$(next)" "2027-01-04 07:00:00"
to 010406592027.58; a "input tap 540 2220; sleep 1.3"
is "an alarm set for once is off after"       "$(next)" "2027-01-05 06:30:00"
to 010809002027.00 1.5
is "Friday's next is Monday"                  "$(next)" "2027-01-11 06:30:00"
a "cmd alarm set-timezone $([ "$zone" = Asia/Tokyo ] && echo Europe/Paris || echo Asia/Tokyo); sleep 1.5" >/dev/null
is "in another time zone, still half past six" "$(next | cut -d' ' -f2)" 06:30:00
a "cmd alarm set-timezone $zone" >/dev/null; home
timer 9
is "a timer shows as a notification"          "$(a "dumpsys notification --noredact | grep -c 'NotificationRecord.*$app.*tag=run'")" 1
a "am broadcast -n $app/.Wake -a pause --ei id $(a "grep -oE 'timers[^]]*' $saved" | sed -nE 's/.*quot;id&quot;:([0-9]+).*/\1/p')" >/dev/null; a "sleep 8"
is "paused, it doesn't ring"                  "$(a "dumpsys audio | grep -cE 'state:started.*USAGE_ALARM'")" 0
clean; timer 3; a "sleep 4.5"
is "a timer rings while you use the phone"    "$(a "dumpsys audio | grep -cE 'state:started.*USAGE_ALARM'")" 1
a "input tap 770 365; sleep 1.5"
is "Stop in the banner stops it"              "$(a "dumpsys audio | grep -cE 'state:started.*USAGE_ALARM'")" 0
is "no crashes"                               "$(a "logcat -d -b crash | grep -c 'Process: org.dumbify'")" 0
back; clean; home
exit $bad
