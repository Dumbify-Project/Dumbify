#!/bin/bash
# Look inside a finished build and confirm the Dumbify layer really got in. Usage: check_build.sh $OUT
set -uo pipefail
OUT=${1:?the build output folder, usually ~/android/out/target/product/lemonade}; bad=0
ok() { if eval "$2" >/dev/null 2>&1; then echo "ok       $1"; else echo "PROBLEM  $1"; bad=1; fi; }
P=$OUT/product; X=$OUT/system_ext

ok "launcher is in"                    "[ -f $P/priv-app/DumbifyLauncher/DumbifyLauncher.apk ]"
ok "Settings, Dumbify is in"           "[ -f $P/priv-app/DumbifySystem/DumbifySystem.apk ]"
ok "Clock is in"                       "[ -f $P/priv-app/DumbifyClock/DumbifyClock.apk ]"
ok "Calculator is in"                  "[ -f $P/priv-app/DumbifyCalculator/DumbifyCalculator.apk ]"
ok "Calendar is in"                    "[ -f $P/priv-app/DumbifyCalendar/DumbifyCalendar.apk ]"
ok "Contacts is in"                    "[ -f $P/priv-app/DumbifyContacts/DumbifyContacts.apk ]"
ok "Gallery is in"                     "[ -f $P/priv-app/DumbifyGallery/DumbifyGallery.apk ]"
ok "Camera is in"                      "[ -f $P/priv-app/DumbifyCamera/DumbifyCamera.apk ]"
ok "Files is in"                       "[ -f $P/priv-app/DumbifyFiles/DumbifyFiles.apk ]"
ok "Store is in"                       "[ -f $P/priv-app/DumbifyStore/DumbifyStore.apk ]"
ok "Music is in"                       "[ -f $P/priv-app/DumbifyMusic/DumbifyMusic.apk ]"
ok "Notes is in"                       "[ -f $P/priv-app/DumbifyNotes/DumbifyNotes.apk ]"
ok "Reminders is in"                   "[ -f $P/priv-app/DumbifyReminders/DumbifyReminders.apk ]"
ok "Torrents is in"                    "[ -f $P/priv-app/DumbifyTorrents/DumbifyTorrents.apk ]"
ok "8 overlays"                        "[ \$(find $P/overlay -name 'Dumbify*.apk' | wc -l) = 8 ]"
ok "domain lists and their service"    "[ -s $P/etc/dumbify/blocklists/ads.txt ] && [ -x $P/bin/dumbify-hosts ] && [ -f $P/etc/init/dumbify-hosts.rc ]"
ok "security rules for the lists"      "grep -q dumbify_hosts $P/etc/selinux/product_sepolicy.cil"
ok "ad blocking on, social off"        "grep -q '^persist.dumbify.block.ads=1' $P/etc/build.prop && grep -q '^persist.dumbify.block.social=0' $P/etc/build.prop"
ok "named DumbifyOS"                   "grep -q '^ro.lineage.version=.*DumbifyOS' $P/etc/build.prop"
ok "our boot animation"                "unzip -l $P/media/bootanimation.zip | grep -q 'part0/0000.jpg'"
ok "root over USB"                     "[ -f $OUT/system/xbin/su ]"
ok "recents still there (Launcher3)"   "[ -d $X/priv-app/Launcher3QuickStep ]"
ok "WebView still there"               "[ -d $P/app/webview ]"
for app in Glimpse Contacts Etar DeskClock ExactCalculator Twelve Jelly Camelot Profiles Updater PhotoTable PrintRecommendationService HotwordEnrollmentOKGoogle HotwordEnrollmentXGoogle; do
    ok "$app left out" "[ -z \"\$(find $OUT/system $P $X -type d -name $app)\" ]"
done
[ $bad = 0 ] && echo "ALL GOOD" || { echo "Do not install this build."; exit 1; }
