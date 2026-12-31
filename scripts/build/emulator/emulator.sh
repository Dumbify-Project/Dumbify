#!/bin/bash
# Run and reset the LineageOS emulator. Commands can be chained:  emulator.sh start root
#   start   start it and wait until Android is up (about 20 s)
#   root    get root over adb and make the system writable. Turns on "Rooted debugging" in Settings the first time
#   keep    stop it and merge the system changes into the disk, so that they survive `fresh`
#   fresh   start again as a brand-new phone: user data is erased, kept system changes stay
#   stop
# DUMBIFY_EMU is the folder make_image.py filled. WINDOW=1 shows the emulator's window.
set -uo pipefail
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}; DIR=${DUMBIFY_EMU:?set DUMBIFY_EMU to the folder from make_image.py}
NAME=dumbify-lineage PORT=${PORT:-5582}; AVD=$HOME/.android/avd/$NAME.avd
a() { perl -e 'alarm shift; exec @ARGV' "$1" "$SDK/platform-tools/adb" -s emulator-$PORT "${@:2}"; }   # with a time limit
running() { pgrep -f "qemu.*-avd $NAME( |$)" >/dev/null; }

avd() {
    [ -d "$AVD" ] && return
    mkdir -p "$AVD"
    printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-37.0\n' "$AVD" > "$HOME/.android/avd/$NAME.ini"
    # Same screen as the OnePlus 9, so text is cut off here if it would be there.
    cat > "$AVD/config.ini" <<C
abi.type=arm64-v8a
hw.cpu.arch=arm64
hw.cpu.ncore=4
hw.ramSize=4096
hw.lcd.width=1080
hw.lcd.height=2400
hw.lcd.density=480
hw.gpu.enabled=yes
hw.gpu.mode=host
hw.keyboard=yes
hw.mainKeys=no
hw.battery=yes
hw.gsmModem=yes
disk.dataPartition.size=10G
image.sysdir.1=system-images/android-37.0/default/arm64-v8a/
tag.id=default
C
}
# Shuts Android down properly. Cutting the power loses whatever it hasn't saved yet: a new choice of home app takes 10 s.
stop() {
    running || return 0
    a 10 shell svc power shutdown >/dev/null 2>&1
    for _ in $(seq 40); do running || return 0; sleep .5; done
    a 5 emu kill >/dev/null 2>&1; sleep 2; running && pkill -f "qemu.*-avd $NAME( |$)"; sleep 1
}
start() {
    avd; running && return
    local w=-no-window; [ -n "${WINDOW:-}" ] && w=
    (cd "$HOME" && nohup "$SDK/emulator/emulator" -avd $NAME -port $PORT -sysdir "$DIR" -writable-system -no-snapshot -no-audio $w \
        > "$DIR/emulator.log" 2>&1 < /dev/null &) > /dev/null 2>&1      # or a pipe after this script would wait for the emulator
    for _ in $(seq 60); do
        [ "$(a 3 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && { echo started; return; }
        sleep 1
    done
    echo "Android didn't start. See $DIR/emulator.log"; exit 1
}
isroot() { a 6 root >/dev/null 2>&1; sleep 1; a 10 wait-for-device; sleep 1; [ "$(a 4 shell id -un 2>/dev/null)" = root ]; }
root() {
    for _ in 1 2 3; do
        isroot && break
        a 15 shell 'settings put global development_settings_enabled 1; input keyevent 224; wm dismiss-keyguard; settings put global device_provisioned 1
            settings put secure user_setup_complete 1; pm disable-user --user 0 org.lineageos.setupwizard; am force-stop com.android.settings
            am start -W -a com.android.settings.APPLICATION_DEVELOPMENT_SETTINGS --es ":settings:fragment_args_key" enable_adb_root' >/dev/null 2>&1
        sleep 2
        local at; at=$(a 10 shell 'uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml' | tr '>' '\n' |
            sed -nE 's/.*text="Rooted debugging".*bounds="\[([0-9]+),([0-9]+)\].*/\1 \2/p' | head -1)
        [ -n "$at" ] && a 5 shell input tap $at && sleep 1
    done
    isroot || { echo "Couldn't get root. Turn on Settings, Developer options, Rooted debugging, then try again."; exit 1; }
    a 25 remount | tail -1
}
keep() { stop; "$SDK/emulator/qemu-img" commit -q "$AVD/system.img.qcow2" && rm "$AVD/system.img.qcow2" && echo kept; }
fresh() { stop; rm -f "$AVD"/userdata-qemu.img* "$AVD"/encryptionkey.img* "$AVD"/cache.img*; start; }

[ $# -gt 0 ] || { sed -n '2,8s/^# \{0,1\}//p' "$0"; exit 1; }
for c in "$@"; do case $c in start|root|keep|fresh|stop) $c;; *) echo "unknown: $c"; exit 1;; esac; done
