#!/bin/bash
# A focus session: that it quiets the phone and gives the sound back, that its music tastes, plays on, pauses for a call and stops when
# headphones come off, and that a session ends by itself. The emulator is silent, so this reads what Android's sound service was told.
# Needs a running emulator with adb root, and moves its clock for a moment. About a minute.
# LineageOS's media server is a 32-bit program, which an Apple silicon Mac can't run, so there it checks everything but the music. For that,
# install the launcher on an emulator with plain Android 17 and point PORT at it.
# focus.sh loop   also waits for a track to reach its end and begin again. Two minutes more.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; us=org.dumbify.launcher
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
zen() { a settings get global zen_mode; }
music() { a "dumpsys activity services $us" | grep -c 'ServiceRecord.*FocusMusic'; }
players() { a "dumpsys audio" | sed -n '/PlaybackActivityMonitor/,/ducked players/p' | grep "u/pid:$uid/" | grep "$1"; }
sounds() { players 'state:started' | grep -c .; }
which() { players 'state:started' | sed -n 's/.*piid:\([0-9]*\).*/\1/p' | tail -1; }
pick() { local at; a "input swipe 250 1620 1000 1620 150; sleep 1.2" >/dev/null; at=$("$here/tap.py" -l | grep " $1\$" | head -1); set -- $at; a "input tap $1 $(($2 - 160)); sleep 3" >/dev/null; }      # the row back to its start, then the picture over its name
page() { a "am start -n $us/.MainActivity --es page Focus; sleep 2" >/dev/null; }
until_is() { for _ in $(seq "$3"); do [ "$($1)" = "$2" ] && break; sleep .5; done; $1; }      # what it is once it is right, or after a while
trap 'a "settings put global auto_time 1; cmd notification set_dnd off"; $adb emu gsm cancel 5556660 >/dev/null 2>&1' EXIT

plays=$(a pidof mediaserver); [ -n "$plays" ] || echo "skipped  the music: this emulator has no media server"
uid=$(a "pm list packages -U $us" | sed -n 's/.*uid://p' | head -1)
a "input keyevent 224; wm dismiss-keyguard; logcat -b crash -c; cmd notification set_dnd off; cmd notification allow_dnd $us; cmd role add-role-holder android.app.role.DIALER com.android.dialer; input keyevent 3; sleep 1" >/dev/null
page
[ "$(says 'End early')" = 0 ] || tap "End early@2"                     # one was left running
pick "No music"
is "nothing plays to begin with"               "$(music) $(sounds)" "0 0"
if [ -n "$plays" ]; then
pick Forest
is "picking a track lets you taste it"         "$(music) $(sounds) $(zen)" "1 1 0"
is "the taste ends by itself"                  "$(until_is music 0 40)" 0
pick Rain
fi
tap Start@2.5; began=$SECONDS
is "a session makes the phone quiet"           "$(zen)" 1
is "it says how long is left"                  "$(says 'minutes left')" 1
if [ -n "$plays" ]; then
is "and plays what was picked"                 "$(music) $(sounds)" "1 1"
$adb emu gsm call 5556660 >/dev/null; sleep 3.5
is "a stranger's call doesn't disturb it"      "$(music) $(sounds)" "1 1"
a "input keyevent 5; sleep 2.5"
is "answering it pauses the music"             "$(music) $(sounds)" "1 0"
$adb emu gsm cancel 5556660 >/dev/null
is "and it goes on afterward"                  "$(until_is sounds 1 16)" 1
page; wait=$((17 - SECONDS + began)); [ $wait -le 0 ] || sleep $wait
is "it is still playing after a taste's time"  "$(sounds)" 1
if [ "${1:-}" = loop ]; then
    last=$(which)
    for _ in $(seq 80); do now=$(which); [ -n "$now" ] && [ "$now" != "$last" ] && break; sleep 2; done
    is "at its end it begins again"            "$([ -n "$now" ] && [ "$now" != "$last" ] && echo yes)" yes
    sleep 8; is "and the first round is let go" "$(sounds)" 1
fi
pick Lo-fi
is "another track takes over, only one is left" "$(music) $(sounds)" "1 1"
a "am broadcast -a android.media.AUDIO_BECOMING_NOISY" >/dev/null
is "headphones off: the music stops"           "$(until_is music 0 12)" 0
fi
is "but the session goes on"                   "$(zen) $(says 'End early')" "1 1"
left() { "$here/tap.py" -l | sed -n 's/^[0-9]* [0-9]* \([0-9]*\)$/\1/p' | head -1; }; had=$(left)
tap "Add 5 minutes@1.5"; more=$(($(left) - had))
is "five more minutes are five more"           "$([ $more = 5 ] || [ $more = 4 ] && echo yes)" yes      # 4: a minute may have passed just then
tap "End early@2.5"
is "End early gives the sound back"            "$(zen) $(until_is music 0 12) $(sounds)" "0 0 0"
tap Start@2.5
is "a new one is quiet again"                  "$(zen)" 1
[ -z "$plays" ] || is "and starts what was picked last"    "$(music) $(sounds)" "1 1"
a "input keyevent 3; settings put global auto_time 0; sleep 1; date @\$((\$(date +%s) + 1560))" >/dev/null       # 26 minutes on
is "when the time is up, it ends by itself"    "$(until_is zen 0 40)" 0
is "with its music"                            "$(until_is music 0 16) $(sounds)" "0 0"
page; is "and the page is ready for the next"  "$(says '^[0-9]* [0-9]* Start$')" 1
pick "No music"
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "Process: $us")" 0
exit $bad
