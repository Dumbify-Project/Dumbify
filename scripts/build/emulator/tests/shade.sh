#!/bin/bash
# Presses every control in the panel and checks the phone really changed. Needs a running, finished-setup emulator with adb root.
bad=0; P=${PORT:-5582}; adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-$P"
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd)
up() { a "dumpsys window | grep -m1 mCurrentFocus" | grep -c ControlsActivity; }
pull() { a "input swipe 540 20 540 700 260; sleep 1.6"; }
tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }

trap 'strangers 2>/dev/null' EXIT
a "cmd role add-role-holder android.app.role.DIALER com.android.dialer" >/dev/null       # with Android's phone app. calls.sh is for ours
# Right after a start Android isn't done yet, and doesn't let go of its lock however often it is asked.
for _ in $(seq 40); do [ "$(a am get-started-user-state 0)" = RUNNING_UNLOCKED ] && break; sleep .5; done; sleep 2
a "input keyevent 224; wm dismiss-keyguard; sleep 1; input keyevent 3; cmd media_session volume --stream 3 --set 3; svc wifi disable; svc bluetooth disable; cmd notification set_dnd off; am start -a android.intent.action.SHOW_ALARMS; sleep 2" >/dev/null
is "Controls is closed to begin with"   "$(up)" 0
pull; is "pulling down over an app opens it" "$(up)" 1
is "only that one: Android's panel stays shut" "$(a "dumpsys statusbar | grep -c 'mExpandedVisible=true'")" 0
set -- $("$here/tap.py" -l | grep ' Wi-Fi$' | tail -1)       # one right after the other: the emulator has no Wi-Fi to switch on, so after 4 s the tile says Off again
a "input tap $1 $2; sleep 1.5"; is "Wi-Fi on" "$(a settings get global wifi_on)" 1
a "input tap $1 $2; sleep 2"; is "Wi-Fi off"  "$(a settings get global wifi_on)" 0
tap Airplane@2.5; is "airplane mode on" "$(a settings get global airplane_mode_on)" 1
tap Airplane@2.5; is "airplane mode off" "$(a settings get global airplane_mode_on)" 0
tap Quiet@1; is "Quiet on"              "$(a settings get global zen_mode)" 1
tap Quiet@1; is "Quiet off"             "$(a settings get global zen_mode)" 0
a "input swipe 160 1400 160 980 300; sleep .5"; b=$(a settings get system screen_brightness)
is "brightness slides up"               "$([ "$b" -gt 180 ] && echo yes)" yes
v() { a "cmd media_session volume --stream 3 --get" | sed -n 's/.*volume is \([0-9]*\).*/\1/p'; }; before=$(v)
a "input swipe 411 1400 411 980 300; sleep .5"; is "volume slides up"  "$([ "$(v)" -gt "$before" ] && echo yes)" yes
a "input keyevent 4; sleep 1.2"; is "back closes it, and the app is still there" "$(a "dumpsys window | grep -m1 mCurrentFocus" | grep -c 'dumbify.clock')" 1
pull; "$here/tap.py" Clear@1.2; a "input keyevent 4; sleep 1"; $adb emu gsm call 5557770 >/dev/null; sleep 3; $adb emu gsm cancel 5557770 >/dev/null; sleep 2.5
pull; is "a missed call is listed"      "$(says '555-7770')" 1
set -- $("$here/tap.py" -l | grep '555-7770' | head -1); a "input swipe 300 $2 1000 $2 200; sleep 1.5"
is "sliding it aside clears it"         "$(says '555-7770')" 0
a "input swipe 540 1900 540 700 150; sleep 1; input swipe 540 1900 540 500 150; sleep 1; input swipe 540 1900 540 500 150; sleep 1.2"; is "pushing up past the end closes it" "$(up)" 0
# From the very bottom, where Android's own way home starts too. With gestures on, as on the phone.
a "cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural; am start -n org.dumbify.clock/.MainActivity; sleep 2" >/dev/null
pull; a "input swipe 540 2392 540 1500 120; sleep 1.5"; is "a swipe from the very bottom closes it too, not the app" "$(a "dumpsys window | grep -m1 mCurrentFocus" | grep -c 'dumbify.clock')" 1
a "content call --uri content://org.dumbify.system.door --method wifi --arg 1" >/dev/null; is "nobody but the launcher is let in" "$(a settings get global wifi_on)" 0
banner() { a "dumpsys window windows | grep -c 'u0 Dumbify}'"; }; rest=$(banner)
$adb emu gsm call 5553333 >/dev/null; sleep 7
is "a call shows a banner that stays"   "$([ "$(banner)" -gt "$rest" ] && echo yes)" yes
$adb emu gsm cancel 5553333 >/dev/null; sleep 1.5
is "it leaves when they hang up"        "$(banner)" "$rest"
a "input keyevent 3"; sleep 2
$adb emu gsm call 5554444 >/dev/null; sleep 3; a "input tap 770 365; sleep 2"
is "Answer answers"                     "$(a "dumpsys telephony.registry | grep -m1 -oE 'mCallState=[0-9]'")" mCallState=2
is "and the banner leaves"              "$(banner)" "$rest"
$adb emu gsm cancel 5554444 >/dev/null; sleep 1.5
a "input keyevent 3; sleep 1; input keyevent 223; sleep 1.3; input keyevent 224; sleep 1.5"
is "after a call, our lock screen shows" "$(a "dumpsys window windows" | grep -c "Window #.*Dumbify lock")" 1
a "wm dismiss-keyguard; sleep 1; input keyevent 3; sleep .5"
held() { a "dumpsys notification" | sed -n '/Pending snoozed/,$d; s/^ *key: \(0|com.android.messaging|.*sms::.*\)/\1/p' | sort; }
before=$(held); $adb emu sms send 555$((RANDOM % 8000 + 1000)) "From before" >/dev/null; sleep 3
old=$(comm -13 <(echo "$before") <(held) | head -1); is "a stranger's text is held" "$([ -n "$old" ] && echo yes)" yes
# Favorites come through while everyone else is held, so they are who a banner is for.
me=555$((RANDOM % 8000 + 1000)); C=content://com.android.contacts
favorite() {        # name, number
    a "content insert --uri $C/raw_contacts --bind account_type:n: --bind account_name:n: --bind starred:i:1"
    local id; id=$(a "content query --uri $C/raw_contacts --projection _id --sort '_id DESC'" | sed -n 's/^Row: 0 _id=//p')
    a "content insert --uri $C/data --bind raw_contact_id:i:$id --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'$1'
        content insert --uri $C/data --bind raw_contact_id:i:$id --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:$2 --bind data2:i:2"
}
strangers() { a "content delete --uri $C/raw_contacts --where \"display_name LIKE 'Shade try%'\""; }; strangers
favorite "Shade try 1" ${me}1; favorite "Shade try 2" ${me}2; favorite "Shade try" $me; a "input keyevent 3; sleep 2"
for n in ${me}1 ${me}2; do $adb emu sms send $n "Older" >/dev/null; sleep 1; done; sleep 6         # others are waiting too
$adb emu sms send $me "Lunch?" >/dev/null; sleep 1.2; a "cmd notification unsnooze '$old'" >/dev/null; sleep 1.2        # one from before is let go while the banner is up. It must not take its place
a "input tap 540 365; sleep 3.5; input text Yes; sleep .8"; "$here/tap.py" Send@2.5        # the banner is no app, so tap.py can't see it
is "a reply typed from a banner is sent, to the right person" "$(a 'content query --uri content://sms --projection address:body:type --sort "date DESC limit 1"' | sed 's/^Row: 0 //')" "address=$me, body=Yes, type=2"
strangers
a "input keyevent 4; sleep 1"
bar() { a "dumpsys statusbar | grep -m1 -oE 'mDisabled1=0x[0-9a-f]*'"; }
page() { a "am start -f 0x18000000 -n org.dumbify.system/.MainActivity --es page screen >/dev/null; sleep 1.8; input swipe 540 2000 540 300 200; sleep .3; input swipe 540 2000 540 300 200; sleep 1"; a "input tap 890 2222; sleep 2"; }
page
is "turned off, Android's bar is back"  "$(bar)" "mDisabled1=0x0"
page
is "and ours returns when turned on"    "$(bar)" "mDisabled1=0x4930000"
a "locksettings set-pin 1234 >/dev/null; input keyevent 223; sleep 1.2; input keyevent 224; sleep 1"
pull; is "it stays shut while locked"   "$(up)" 0
# Unlock the way a person would. Removing the PIN while locked leaves Android showing its old PIN pad.
open_() { a "dumpsys window | grep -m1 mCurrentFocus" | grep -c 'org.dumbify'; }
for _ in 1 2 3 4; do [ "$(open_)" = 1 ] && break; a "input keyevent 224; input swipe 540 1900 540 900 200; sleep 1.2; input text 1234; input keyevent 66; sleep 1.5"; done
is "the PIN opens it"                   "$(open_)" 1
a "locksettings clear --old 1234 >/dev/null; settings put system screen_brightness 102; input keyevent 3"
exit $bad
