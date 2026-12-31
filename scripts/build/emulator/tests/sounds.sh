#!/bin/bash
# That what is held is quiet, that everything else isn't, and that Android never mutes all notification sounds for us, which would
# silence even the preview in Settings. The emulator has no sounds of its own, so this reads what Android decided. Under a minute.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
rank() { a "dumpsys notification --noredact" | awk -v who="$1" '/NotificationRecord\(/ { on = index($0, who) } on && /^ *mImportance=/ { sub(/.*mImportance=/, ""); print $1; exit }'; }
a "cmd role add-role-holder android.app.role.DIALER com.android.dialer" >/dev/null       # with Android's phone app. calls.sh is for ours
a "input keyevent 224; wm dismiss-keyguard; input keyevent 3; sleep 1" >/dev/null
is "the launcher is asked before a sound"      "$(a "settings get secure enabled_notification_assistant; cmd notification 2>/dev/null; dumpsys notification" | grep -c 'Allowed notification assistants\|org.dumbify.launcher.Assistant (user: 0 isPrimary: true')" 2
is "Android mutes nothing for us"              "$(a "dumpsys notification" | grep -o 'mListenerHints: [0-9]*')" "mListenerHints: 0"
is "notification sounds may be played"         "$(a "dumpsys appops --op PLAY_AUDIO" | sed '/Historical/,$d' | grep -c 'USAGE_NOTIFICATION.*ignore')" 0
$adb emu gsm call 5552468 >/dev/null; sleep 3; $adb emu gsm cancel 5552468 >/dev/null; sleep 2
is "a missed call sounds as it should"         "$(rank com.android.dialer)" DEFAULT
$adb emu sms send 555$((RANDOM % 8000 + 1000)) "Later" >/dev/null; sleep 2.5
is "a text from a stranger is held"            "$([ "$(a "dumpsys notification" | grep -c 'com.android.messaging.*:sms:')" -gt 0 ] && echo yes)" yes
is "home and lock share one wallpaper"         "$(a "dumpsys wallpaper" | grep -A2 'Lock wallpaper state' | grep -c 'mWhich=2')" 0
exit $bad
