#!/bin/bash
# Calls with Dumbify as the phone app: that they show wherever the phone is, can be answered, and that Android's own call screen is
# still there to fall back on. lock.sh and shade.sh do the same with Android's. Needs a running emulator that has finished setup.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; us=org.dumbify.launcher
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
front() { a 'dumpsys window | grep -m1 mCurrentFocus' | sed 's/.*u0 //; s/}//; s/.*\.//'; }
clock() { a 'dumpsys window windows | grep -c "Window #.*Dumbify lock"'; }
state() { a "dumpsys telephony.registry | grep -m1 -oE 'mCallState=[0-9]'"; }
ring() { $adb emu gsm call "$1" >/dev/null; sleep "$2"; }
stop() { $adb emu gsm cancel "$1" >/dev/null; sleep 2; }

a "input keyevent 224; wm dismiss-keyguard; cmd role add-role-holder android.app.role.DIALER $us; appops set $us SYSTEM_ALERT_WINDOW allow; input keyevent 3; sleep 1.5" >/dev/null
is "Android's own call screen is the fallback" "$(a 'dumpsys telecom' | grep -c 'System Dialer: ComponentInfo{com.android.dialer/')" 1
ring 5551001 2.5
is "at home, a call opens the call screen"     "$(front)" CallActivity
stop 5551001
a "am start -n org.dumbify.clock/.MainActivity >/dev/null; sleep 2"
ring 5551002 3
is "in an app, it comes as a banner"           "$(front) $(a 'dumpsys window windows' | grep -c 'Window #.*Dumbify call')" "MainActivity 1"
a "input tap 954 230; sleep 2.5"
is "Answer answers, and opens the call"        "$(state) $(front)" "mCallState=2 CallActivity"
stop 5551002
is "hanging up ends it"                        "$(state)" mCallState=0
a "input keyevent 3; locksettings set-pin 1234; input keyevent 223; sleep 1.7; input keyevent 224; sleep 1.5" >/dev/null
is "locked: our clock is up"                   "$(clock)" 1
ring 5551003 2.5
is "locked: a call shows with no PIN"          "$(clock)$(front)" 0CallActivity
stop 5551003
is "then the clock is back"                    "$(clock)" 1
a "input keyevent 223; sleep 1.7"
ring 5551004 3
is "screen off: a call wakes it and shows"     "$(clock)$(front)" 0CallActivity
stop 5551004
a "input keyevent 224; sleep 1; locksettings clear --old 1234; wm dismiss-keyguard; input keyevent 3" >/dev/null
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "Process: $us")" 0
exit $bad
