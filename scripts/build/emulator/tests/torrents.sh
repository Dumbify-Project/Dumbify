#!/bin/bash
# Torrents: that a link shows what is in it before anything is fetched, that only what was ticked comes, that it can pause, survives being
# killed, puts what is finished where Music finds it, and leaves nothing behind when it is removed. No strangers are involved: this
# computer shares a made-up folder, with the same engine (Seed.java). Needs ffmpeg, Java, and an emulator with adb root and the app on it.
# ENGINE is a folder with jlibtorrent-2.1.3.5.jar and jlibtorrent-macosx-arm64-2.1.3.5.jar, from where engine/fetch.py gets its files.
# Two minutes. Empties the app's own list. What it downloads has a name of its own, and is deleted again.
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.torrents; D=/sdcard/Download/Torrents; E=${ENGINE:-$HOME/Projects/Dumbify-engine}
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
here=$(cd "$(dirname "$0")" && pwd); tap() { "$here/tap.py" "$@" || bad=1; }
says() { "$here/tap.py" -l | grep -c "$1"; }
until_says() { for _ in $(seq "$2"); do [ "$(says "$1")" -gt 0 ] && { echo yes; return; }; sleep .3; done; }
open() { a "am start -n $app/.MainActivity; sleep ${1:-1.5}" >/dev/null; }
java=${JAVA_HOME:+$JAVA_HOME/bin/}; cp=$E/jlibtorrent-2.1.3.5.jar:$E/jlibtorrent-macosx-arm64-2.1.3.5.jar; port=6999; N="Night Drive $RANDOM"      # Android remembers the names of files that were deleted behind its back
[ -f "$E/jlibtorrent-macosx-arm64-2.1.3.5.jar" ] || { echo "Set ENGINE. See the top of this file."; exit 1; }
work=$(mktemp -d); trap 'exec 9>&-; { kill $slow; wait $slow; } 2>/dev/null; $adb reverse --remove tcp:$port >/dev/null 2>&1; a "am force-stop $app; rm -rf '\''$D/$N'\''; content call --method scan_volume --uri content://media --arg external_primary" >/dev/null; rm -r "${work:?}"' EXIT

mkdir -p "$work/x" "$work/$N"; python3 "$here/make_music.py" "$work/x" 1 && mv "$work/x/Album 01"/0*.mp3 "$work/$N/"
head -c 14000000 /dev/urandom > "$work/$N/film.bin"; head -c 3000000 /dev/urandom > "$work/$N/extra.bin"
"${java}javac" -cp "$cp" -d "$work" "$here/Seed.java" || exit 1
mkfifo "$work/in"; "${java}java" --enable-native-access=ALL-UNNAMED -cp "$cp:$work" Seed "$work/$N" $port "$work/t.torrent" 450 < "$work/in" > "$work/link" 2>/dev/null & exec 9> "$work/in"
for _ in $(seq 40); do grep -q magnet "$work/link" && break; sleep .3; done; link=$(grep magnet "$work/link")
# This computer is far too fast to pause anything. So the line between the two is made as slow as a real one: 700 KB a second.
python3 - $((port + 1)) $port <<'P' &
import socket, sys, threading, time
def pump(a, b, rate):
    try:
        while d := a.recv(16384):
            b.sendall(d)
            if rate: time.sleep(len(d) / rate)
    except OSError: pass
    for s in (a, b):
        try: s.shutdown(2)
        except OSError: pass
l = socket.create_server(('127.0.0.1', int(sys.argv[1])))
while True:
    c, _ = l.accept(); s = socket.create_connection(('127.0.0.1', int(sys.argv[2])))
    threading.Thread(target=pump, args=(c, s, 0), daemon=True).start(); threading.Thread(target=pump, args=(s, c, 700_000), daemon=True).start()
P
slow=$!; $adb reverse tcp:$port tcp:$((port + 1)) >/dev/null
a "input keyevent 224; wm dismiss-keyguard; am force-stop $app; pm clear $app; pm grant $app android.permission.POST_NOTIFICATIONS; rm -rf '$D/$N' $D/.unfinished; logcat -b crash -c; logcat -b events -c" >/dev/null

is "it may read nobody else's files"           "$(a "dumpsys package $app" | grep -cE '(STORAGE|READ_MEDIA|LOCAL_NETWORK|CONTACTS|LOCATION).*granted=true')" 0
open 3; is "it begins empty"                   "$(says 'Nothing here yet')" 1
a "sleep 2"; is "and then talks to nobody"     "$(a "cat /proc/net/udp /proc/net/udp6 | grep -c ' $(a "pm list packages -U $app" | sed 's/.*uid://') '" | awk '{ print ($1 <= 4) ? "quiet" : $1 }')" quiet
a "am start -a android.intent.action.VIEW -d '$link'" >/dev/null
is "a link says what is in it"                 "$(until_says 'film.bin' 40) $(says 'Lantern Song')" "yes 1"
is "before anything is fetched"                "$(a "ls '$D/.unfinished' | wc -l")" 0
set -- $("$here/tap.py" -l | grep 'extra.bin$'); a "input tap $1 $2; sleep .8"
size=$("$here/tap.py" -l | sed -n 's/^[0-9]* [0-9]* \(Download .*\)/\1/p'); tap "$size@2.5"
# The page moves as long as something comes, and Android doesn't read out a page that moves. The notification says the same.
speed() { a "dumpsys notification --noredact" | grep -A40 "pkg=$app" | grep -c 'android.text=String (.*B/s'; }
for _ in $(seq 20); do [ "$(speed)" -gt 0 ] && break; sleep .3; done
is "it comes, with how fast"                   "$([ "$(speed)" -gt 0 ] && echo yes)" yes
is "under a name that Music doesn't see"       "$(a "ls -R $D/.unfinished | grep -c 'film.bin'") $(a "ls '$D/$N' 2>/dev/null | wc -l")" "1 0"
a "input tap 768 234; sleep 2"; far() { "$here/tap.py" -l | grep -oE '[0-9.]+ [kM]B / [0-9.]+ [kM]B' | head -1; }; one=$(far); a "sleep 2.5"        # Pause
is "paused, nothing more comes"                "$(says '^[0-9]* [0-9]* Paused') $([ -n "$one" ] && [ "$(far)" = "$one" ] && echo still)" "1 still"
a "kill -9 \$(pidof $app); sleep 1"; open 3
is "killed and opened again, it is still there, paused" "$(says "$N\$") $(says 'Paused')" "1 1"
tap "Go on@2"; a "input keyevent 3"
is "in the background it says how far it is"   "$(a "dumpsys notification --noredact" | grep -A40 "pkg=$app" | grep -c "android.title=String ($N)" | awk '{ print ($1 > 0) }')" 1
for _ in $(seq 80); do [ "$(a "ls '$D/$N' 2>/dev/null | wc -l")" -ge 6 ] && break; sleep .5; done; sleep 2.5
is "all that was ticked is there, and no more" "$(a "ls '$D/$N'" | sort | tr '\n' ',')" "01 Amber Light.mp3,02 Lantern Song.mp3,03 Winter Weather.mp3,04 Island Road.mp3,05 Tidal Harbor.mp3,film.bin,"
is "the same to the last byte"                 "$(a "sha256sum '$D/$N/film.bin'" | cut -c1-64)" "$(shasum -a 256 "$work/$N/film.bin" | cut -c1-64)"
is "Music knows it"                            "$(a "content query --uri content://media/external/audio/media --projection title --where \"relative_path='Download/Torrents/$N/' and is_music=1\"" | grep -c Row)" 5
is "it says that it is ready"                  "$(a "logcat -b events -d | grep 'notification_enqueue.*$app' | grep -c channel=ready" | awk '{ print ($1 > 0) }')" 1       # the launcher may keep it for the digest
a "sleep 2"; is "and stops: nothing is shared without asking" "$(a "dumpsys activity services $app" | grep -c 'isForeground=true')" 0
open; tap "$N@1.8" "extra.bin"; tap "Change what is downloaded@1"; for _ in $(seq 40); do [ "$(a "ls '$D/$N' | grep -c extra")" = 1 ] && break; sleep .5; done; sleep 2
is "what was left out can still be had"        "$(a "sha256sum '$D/$N/extra.bin'" | cut -c1-64)" "$(shasum -a 256 "$work/$N/extra.bin" | cut -c1-64)"
tap More@1 "Delete with its files@1.2" Delete@2.5; is "deleted, it is gone with its files" "$(a "ls '$D/$N' '$D/.unfinished' 2>/dev/null | grep -cE 'mp3|bin'") $(says 'Nothing here yet')" "0 1"
$adb push "$work/t.torrent" /sdcard/Download/try.torrent >/dev/null 2>&1; open; tap Add@1 "Pick a torrent file@2.5"; [ "$(says "try.torrent$")" -gt 0 ] || tap "Show roots@1" Downloads@1.5; tap try.torrent@3
is "a torrent file says it at once"            "$(says 'film.bin$')" 1; tap More@1 Remove@1.2 Delete@1.5; a "rm /sdcard/Download/try.torrent"
a "am start -a android.intent.action.VIEW -d 'http://example.com/x.torrent' -n $app/.TorrentActivity; sleep 2" >/dev/null; is "nonsense is told apart" "$(says "That isn't a torrent\|That isn&apos;t a torrent\|isn.*t a torrent")" 1
is "none of it crashed"                        "$(a 'logcat -b crash -d' | grep -c "$app")" 0
exit $bad
