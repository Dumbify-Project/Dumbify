#!/bin/bash
# The owner's choice of launcher must stick. Needs a running emulator with adb root, and restarts it once.
cd "$(dirname "$0")/.." || exit 1
bad=0; other=com.android.launcher3; ours=org.dumbify.launcher
a() { "${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb" -s "emulator-${PORT:-5582}" shell "$@" 2>/dev/null; }
# Press home from another app, and see what opens.
home() { a 'input keyevent 224; wm dismiss-keyguard; am start -a android.settings.SETTINGS >/dev/null; sleep 1.5; input keyevent 3; sleep 1.5; dumpsys activity activities' | sed -n 's/.*topResumedActivity=.* u0 \([^/]*\).*/\1/p' | head -1; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
pick() { a "CLASSPATH=/product/etc/dumbify/try-home-role.jar app_process / org.dumbify.system.TryHomeRole $1" | tail -1; }      # as the system user

"${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb" -s "emulator-${PORT:-5582}" root >/dev/null; sleep 2
# If setup was skipped rather than finished, its own home screen is still on and would win.
[ -n "$(a "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME" | grep setupwizard)" ] &&
    a pm disable-user --user 0 org.lineageos.setupwizard >/dev/null
is "after setup, home is Dumbify"            "$(home)" $ours
is "it was handed over once"                 "$(a settings get secure dumbify_first_home_done)" 1
is "the real role call works as system"      "$(pick $other)" given
is "another launcher opens on home"          "$(home)" $other
role() { a cmd role get-role-holders android.app.role.HOME; }
is "it is saved"                          "$(sleep 2; a "strings /data/misc_de/0/apexdata/com.android.permission/roles.xml | grep -A1 role.HOME" | sed -n 's/.*holder name="\([^"]*\).*/\1/p')" $other
./emulator.sh stop start >/dev/null
is "the choice is there after a restart"  "$(role)" $other
is "and still does after a restart"          "$(home)" $other
a cmd role add-role-holder android.app.role.HOME $ours
is "choosing Dumbify again works"            "$(home)" $ours
exit $bad
