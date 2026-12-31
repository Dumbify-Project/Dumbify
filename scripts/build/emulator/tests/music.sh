#!/bin/bash
# Music: that it finds what is on the phone, plays one song after another without stopping, skips what is broken, waits for a call, stops
# when headphones come off, remembers where it was, and keeps the playlists. Works with a made-up library, in a folder of its own.
# Needs ffmpeg, and an emulator with adb root that can play sound: plain Android 17, not LineageOS (its media server is a 32-bit program,
# which an Apple silicon Mac can't run). First: one_app.py DumbifyMusic, then PORT=5584 music.sh. A minute and a half. Empties the app's own data.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.music; D=/sdcard/Music/Test
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
session() { a "dumpsys media_session" | awk -v a="$app" '/^ *[^ ].*'$app'\/music/ { on = 1 } on' | head -40; }
state() { session | sed -n 's/.*state=PlaybackState {state=\([A-Z]*\).*/\1/p' | head -1; }
song() { session | sed -n 's/.*description=\(.*\), [^,]*, [^,]*$/\1/p' | head -1; }
until_is() { for _ in $(seq "$3"); do [ "$($1)" = "$2" ] && break; sleep .4; done; $1; }
key() { a "input keyevent $1"; sleep "${2:-1}"; }
open() { a "am start -n $app/.MainActivity; sleep ${1:-2}" >/dev/null; }
[ -n "$(a pidof mediaserver)" ] || { echo "This emulator can't play anything. See the top of this file."; exit 1; }
work=$(mktemp -d); trap 'rm -r "${work:?}"; $adb emu gsm cancel 5558880 >/dev/null 2>&1; a "am force-stop '$app'"' EXIT

python3 "$here/make_music.py" "$work/m" 4 || exit 1
a "input keyevent 224; wm dismiss-keyguard; am force-stop $app; pm clear $app; pm grant $app android.permission.READ_MEDIA_AUDIO; pm grant $app android.permission.POST_NOTIFICATIONS; rm -rf $D /sdcard/Download/Torrents; logcat -b crash -c" >/dev/null
$adb push "$work/m" $D >/dev/null 2>&1; a "content call --method scan_volume --uri content://media --arg external_primary; sleep 3" >/dev/null

uid=$(a "pm list packages -U $app" | sed -n 's/.*uid://p' | head -1)
is "it has no way to the internet"             "$(a "dumpsys package $app" | grep -c 'permission.INTERNET')" 0
open 3; is "it finds the songs"                "$(says '[0-9] Amber Light$')" 1
tap Albums@1.5 "Amber Light@2"
is "an album, in its own order"                "$("$here/tap.py" -l | grep -E '[0-9] (Amber Light|Lantern Song|Winter Weather)$' | sed 's/^[0-9]* [0-9]* //' | uniq | tr '\n' ',')" "Amber Light,Lantern Song,Winter Weather,"
tap "Lantern Song@1.5"
is "a tap plays that one"                      "$(state) $(song)" "PLAYING Lantern Song"
is "the next is ready before this one ends"    "$(a "dumpsys audio" | sed -n '/PlaybackActivityMonitor/,/ducked players/p' | grep 'MediaPlayer u/pid' | grep -c "/pid:$uid/")" 2
stops=0; for _ in $(seq 45); do s="$(state) $(song)"; case $s in PLAYING*) ;; *) stops=$((stops + 1));; esac; [ "$s" = "PLAYING Winter Weather" ] && break; sleep .2; done
is "then the next one, by itself, never stopping" "$s, $stops" "PLAYING Winter Weather, 0"
key 87; is "Next on the headphones"            "$(state) $([ "$(song)" != "Winter Weather" ] && echo another)" "PLAYING another"
was=$(song); key 85; is "and pause"            "$(state) $(song)" "PAUSED $was"
a "am force-stop $app; sleep .5"; open 3
is "started again, it knows what was on"       "$(says "Playing: $was")" 1
key 126 1.5; is "and goes on with it"          "$(state) $(song)" "PLAYING $was"
key 127; a "kill -9 \$(pidof $app); sleep 1"; key 126 3
is "the headphones wake it, when it was gone"  "$(state) $(song)" "PLAYING $was"

open; a "content query --uri content://media/external/audio/media --projection _id:title --where \"title='Distant Rooms'\"" >/dev/null
$adb emu gsm call 5558880 >/dev/null; sleep 3; a "input keyevent 5"; sleep 2; is "a call pauses it"     "$(state)" PAUSED
$adb emu gsm cancel 5558880 >/dev/null; is "and it goes on afterward"   "$(until_is state PLAYING 15)" PLAYING
a "am broadcast -a android.media.AUDIO_BECOMING_NOISY" >/dev/null
is "headphones off: it stops"                  "$(until_is state PAUSED 8)" PAUSED

open; a "input keyevent 4; sleep 1"; open; tap Songs@1.2
tap "Cedar Light@1"; key 127; a "input tap 350 2058; sleep 1.5; input tap 400 2250; sleep 2" >/dev/null       # the player, and its queue
order() { "$here/tap.py" -l | awk '$2 > 500 && $1 < 600' | grep -E "$1" | head -1 | cut -d' ' -f2; }
rows=$("$here/tap.py" -l | grep ' More for ' | awk '$2 > 500' | head -3); one=$(echo "$rows" | head -1 | cut -d' ' -f2); three=$(echo "$rows" | tail -1 | cut -d' ' -f2); name=$(echo "$rows" | head -1 | sed 's/.* More for //')
a "input motionevent DOWN 972 $one; for i in 1 2 3 4 5 6 7 8 9 10; do input motionevent MOVE 972 \$(($one + ($three - $one) * i / 10 + 20)); done; sleep .5; input motionevent UP 972 $(($three + 20)); sleep 1.5"
is "a song can be carried down the queue"      "$("$here/tap.py" -l | grep ' More for ' | awk '$2 > 500' | sed -n 3p | sed 's/.* More for //')" "$name"
a "input keyevent 4; sleep .8; input keyevent 4; sleep 1.2"; a "input swipe 500 700 500 2000 150; sleep 1.5"
broken=$("$here/tap.py" -l | grep -E '99 Broken$' | head -1); set -- $broken; a "input tap $1 $2; sleep 2"
is "what is broken is passed over"             "$(state) $([ "$(song)" != "99 Broken" ] && echo another)" "PLAYING another"
key 127

id=$(a "content query --uri content://media/external/audio/media --projection _id --where \"title='Winter Weather'\"" | sed -n 's/^Row: 0 _id=//p')
a "am start -a android.intent.action.VIEW -d content://media/external/audio/media/$id -t audio/mpeg -n $app/.NowActivity; sleep 3" >/dev/null
is "another app can have one played"           "$(state) $(song)" "PLAYING Winter Weather"
tap "Sleep timer@1.2" "After this song@1"
is "after this song, it stops"                 "$(until_is state PAUSED 40)" PAUSED
tap "Add to Favorites@1.2"; is "the star makes a favorite" "$(says 'Remove from Favorites')" 1
tap More@1.2 "Add to a playlist@1.5" "New playlist@2"; a "input text Evening; sleep .5"; tap Save@1.5 Close@1.5
open; tap Playlists@1.5
is "both lists have it"                        "$(says '1 song, 1 min')" 2
a "am force-stop $app; sleep .5"; open 3; tap Playlists@1.5; is "also after starting again" "$(says '1 song, 1 min') $(says 'Evening$')" "2 1"
a "rm '$(a "content query --uri content://media/external/audio/media/$id --projection _data" | sed 's/.*_data=//')'; content call --method scan_volume --uri content://media --arg external_primary; sleep 3.5" >/dev/null
is "a song that is gone is gone from them"     "$(says 'Empty$')" 2
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "Process: $app")" 0
exit $bad
