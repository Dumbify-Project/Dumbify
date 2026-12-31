#!/bin/bash
# The lock screen: that the PIN holds, that our clock comes and goes when it should, and that nothing that rings needs a PIN.
# Needs a running emulator that has finished setup. Takes about a minute.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
clock() { a 'dumpsys window windows | grep -c "Window #.*Dumbify lock"'; }
front() { a 'dumpsys window | grep -m1 mCurrentFocus' | sed 's/.*u0 //; s/}//; s/.*\.//'; }
locked() { a 'dumpsys trust | grep -m1 -oE "deviceLocked=[01]"'; }
swipe() { a "input swipe 540 1900 540 900 200; sleep 1.6"; }
dark() { a "input keyevent 223; sleep 1.7"; }
wake() { a "input keyevent 224; sleep 1.5"; }

a "cmd role add-role-holder android.app.role.DIALER com.android.dialer" >/dev/null       # with Android's phone app. calls.sh is for ours
a "input keyevent 224; wm dismiss-keyguard; am force-stop org.dumbify.clock; pm clear org.dumbify.clock; input keyevent 3; locksettings set-pin 1234; sleep 1" >/dev/null
a 'for p in android.permission.POST_NOTIFICATIONS org.codeaurora.permission.POWER_OFF_ALARM; do pm grant org.dumbify.clock $p; done' >/dev/null
dark; wake
is "our clock is over the lock"            "$(clock)" 1
swipe; is "a swipe shows the PIN pad"      "$(clock)$(front)" "0NotificationShade"
a "input keyevent 4; sleep 1.8"
is "backing out brings the clock back"     "$(clock)" 1
swipe; a "input text 9999; input keyevent 66; sleep 1.5"
is "a wrong PIN stays locked"              "$(locked)" deviceLocked=1
a "input keyevent 4; sleep 1.5"
$adb emu gsm call 5553333 >/dev/null; sleep 2.5
is "a call shows with no PIN"              "$(clock)$(front)" 0InCallActivity
$adb emu gsm cancel 5553333 >/dev/null; sleep 3
is "then the clock is back"                "$(clock)" 1
dark; $adb emu gsm call 5553333 >/dev/null; sleep 3
is "so does a call with the screen off"    "$(clock)$(front)" 0InCallActivity
$adb emu gsm cancel 5553333 >/dev/null; sleep 1
a "am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 7 --ez android.intent.extra.alarm.SKIP_UI true; sleep .5; input keyevent 223; sleep 9" >/dev/null
is "so does a timer"                       "$(clock)$(front)" 0RingActivity
is "and the phone is still locked"         "$(locked)" deviceLocked=1
a "am force-stop org.dumbify.clock"; dark; wake; swipe; a "input text 1234; input keyevent 66; sleep 1.6"
is "the right PIN unlocks"                 "$(clock)$(locked)" 0deviceLocked=0
a "locksettings clear --old 1234; pm clear org.dumbify.clock; input keyevent 3" >/dev/null
exit $bad
