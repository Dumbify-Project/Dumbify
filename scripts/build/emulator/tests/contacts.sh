#!/bin/bash
# Contacts: that people come in from a file once, and that changing one thing leaves the rest alone.
# Needs a running emulator that has finished setup, with adb root. Empties the emulator's contacts. A little over a minute.
here=$(cd "$(dirname "$0")" && pwd); adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s emulator-${PORT:-5582}"; bad=0; app=org.dumbify.contacts
a() { $adb shell "$@" 2>/dev/null | tr -d '\r'; }
is() { if [ "$2" = "$3" ]; then echo "ok       $1"; else echo "PROBLEM  $1: got '$2', wanted '$3'"; bad=1; fi; }
tap() { "$here/tap.py" "$@" || bad=1; }
sees() { "$here/tap.py" -l | grep -cF "$1"; }
count() { a "content query --uri content://com.android.contacts/contacts --projection _id | grep -c Row"; }
# every detail of whoever has this name, sorted: numbers, addresses, notes
has() { a "content query --uri content://com.android.contacts/data --projection data1:mimetype --where \"display_name='$1'\"" | sed -nE 's/^Row: [0-9]+ data1=(.*), mimetype=vnd\.[a-z.]+\/([a-z_0-9-]+)$/\2=\1/p' | grep -vE '^(name|photo|group)' | sort | tr '\n' ' '; }
bring() { a "am start -n $app/.MoveActivity; sleep 1.5" >/dev/null; tap "Bring in from a file@2"; "$here/tap.py" dumbify-test.vcf@2.2 2>/dev/null || tap "Show roots@1" Downloads@1.8 dumbify-test.vcf@2.2; tap Add@3; }

$adb shell 'cat > /sdcard/Download/dumbify-test.vcf' <<'V'
BEGIN:VCARD
VERSION:3.0
N:Rivers;Sam;;;
FN:Sam Rivers
TEL;type=CELL:+15550100001
TEL;type=WORK:(555) 020-0099
EMAIL;type=HOME:sam@example.com
NOTE:Likes rye bread
END:VCARD
BEGIN:VCARD
VERSION:3.0
N:Núñez;Zoë;;;
FN:Zoë Núñez
TEL;type=CELL:+15550100002
END:VCARD
V
a "input keyevent 224; wm dismiss-keyguard; pm clear com.android.providers.contacts; am force-stop $app; for p in READ_CONTACTS WRITE_CONTACTS CALL_PHONE; do pm grant $app android.permission.\$p; done; logcat -b crash -c; sleep 1" >/dev/null
whole="email_v2=sam@example.com note=Likes rye bread phone_v2=(555) 020-0099 phone_v2=+15550100001 "
bring; is "two people come in from a file"     "$(count)" 2
is "with everything in it"                     "$(has 'Sam Rivers')" "$whole"
bring; is "bringing them in again adds nobody" "$(count)" 2

a "am start -a android.intent.action.MAIN -c android.intent.category.APP_CONTACTS; sleep 1.8" >/dev/null
tap Search@.6; a "input text 0200099; sleep 1"
is "a number finds its owner, and only them"   "$(sees 'Sam Rivers')$(sees 'Zo')" 10
a "input keyevent 111; sleep .4" >/dev/null; tap "Sam Rivers@1.6" Favorite@1
is "Favorite makes a favorite"               "$(a "content query --uri content://com.android.contacts/contacts --projection display_name --where starred=1")" "Row: 0 display_name=Sam Rivers"
tap Edit@1.6; tap "Sam Rivers@.4"; a "input keyevent 123; input text Jr; input keyevent 111; sleep .5"; tap Save@2
is "a new name keeps the rest as it was"       "$(has 'Sam RiversJr')" "$whole"
a "am start -a android.intent.action.INSERT_OR_EDIT -t vnd.android.cursor.item/contact --es phone 5550300003; sleep 1.8" >/dev/null; tap "Zoë Núñez@1.6" Save@2
is "another app's number goes to who you pick" "$(has 'Zoë Núñez')" "phone_v2=+15550100002 phone_v2=5550300003 "
a "am start -a com.android.contacts.action.SHOW_OR_CREATE_CONTACT -d tel:5550300003; sleep 2" >/dev/null
is "asking who has a number shows them"        "$(sees 'Zoë Núñez')" 1
a "am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact --es name Newton --es phone 5550400004; sleep 1.8; input keyevent 111; sleep .4" >/dev/null; tap Save@2
is "a new contact"                             "$(has Newton)" "phone_v2=5550400004 "
tap Edit@1.6 Delete@.8 Delete@2
is "deleting one deletes only that one"        "$(count) $(has Newton)" "2 "
a "am force-stop $app; am start -n $app/.MoveActivity; sleep 1.8" >/dev/null; tap "Save all to a file@2.5"; "$here/tap.py" SAVE@3 2>/dev/null || tap Save@3
is "everyone fits in one file"                 "$(a "cat /sdcard/Download/contacts-*.vcf | grep -cE '^(BEGIN:VCARD|TEL)'")" 6
is "no crashes"                                "$(a "logcat -b crash -d | grep -c 'Process: org.dumbify'")" 0
a "rm /sdcard/Download/dumbify-test.vcf /sdcard/Download/contacts-*.vcf; pm clear com.android.providers.contacts; am force-stop $app; input keyevent 3" >/dev/null
exit $bad
