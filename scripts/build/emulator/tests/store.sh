#!/bin/bash
# The Store: that it says so when there is no internet, that an app is fetched, checked, installed, opened and removed, and that it can't
# be made to touch anything not on its list. Fetches one app of 5 MB from F-Droid. Needs a running emulator that has finished setup.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.liberty.android.freeotpplus
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
has() { a "pm list packages $app" | grep -c "$app\$"; }
trap 'a "svc data disable; pm uninstall '$app'" >/dev/null' EXIT

a "input keyevent 224; wm dismiss-keyguard; logcat -b crash -c; svc data disable; pm uninstall $app; pm grant org.dumbify.store android.permission.POST_NOTIFICATIONS; am force-stop org.dumbify.store; am start -n org.dumbify.store/.MainActivity; sleep 2" >/dev/null
a "input swipe 540 1900 540 300 120; input swipe 540 1900 540 300 120; sleep 1.5"
is "browsers are out of sight"                "$(says '[0-9] Browsers$') $(says 'Get DuckDuckGo')" "1 0"
tap Browsers@1.5; is "until someone opens them" "$(says 'Get DuckDuckGo') $(says 'Get Fennec') $(says 'Get Privacy Browser')" "1 1 1"
a "input keyevent 3; sleep 1; am start -n org.dumbify.store/.MainActivity; sleep 1.5" >/dev/null; is "and closed again the next time" "$(says 'Get DuckDuckGo')" 0
a "input swipe 540 500 540 2000 120; input swipe 540 500 540 2000 120; input swipe 540 500 540 2000 120; sleep 1.5"
tap Search@1; a "input text FreeOTP; sleep .8; input keyevent 4; sleep 1"
tap "Get FreeOTP+@2"
is "with no internet it says so"              "$(says 'reach it')" 1
a "svc data enable"; for i in 1 2 3 4 5 6 7 8; do a "ping -c1 -W2 f-droid.org" | grep -q ' 0% packet loss\|bytes from\|PING' && break; sleep 1; done
tap "Get FreeOTP+@1"
for i in $(seq 25); do [ "$(has)" = 1 ] && break; sleep 1; done; sleep 1.5
is "Get gets it"                              "$(has)" 1
is "it is known to come from the Store"       "$(a "pm list packages -i $app" | grep -c 'installer=org.dumbify.store')" 1
is "nothing is left lying around"             "$(a "ls /data/data/org.dumbify.store/cache | grep -c apk")" 0
tap "Open FreeOTP+@3"
is "Open opens it"                            "$(a 'dumpsys window | grep -m1 mCurrentFocus' | grep -c "$app\|permissioncontroller")" 1
a "am force-stop $app; am start -n org.dumbify.store/.MainActivity; sleep 1.5" >/dev/null
tap Yours@2; is "Yours opens"                  "$(says 'Keep them up to date')" 1
is "it is listed as yours"                    "$(says 'FreeOTP+')" 2
for i in 1 2 3 4 5 6 7 8; do now=$(says 'Everything is up to date'); [ "$now" = 1 ] && break; done        # it says so with a fade
is "and is up to date"                        "$now" 1
tap "FreeOTP+@2" Remove@1.5; is "Remove asks first" "$(says 'Remove FreeOTP+?')" 1
tap Keep@1; is "Keep keeps it"                "$(has)" 1
tap Remove@1.5 Remove@3; is "Remove removes it" "$(has)" 0
a "am start-foreground-service -n org.dumbify.store/.GetService --es id com.example.other" >/dev/null 2>&1; is "nobody else can ask it for something" "$(a 'dumpsys activity services org.dumbify.store' | grep -c 'ServiceRecord.*GetService')" 0
is "none of it crashed"                       "$(a 'logcat -b crash -d' | grep -c 'Process: org.dumbify')" 0
exit $bad
