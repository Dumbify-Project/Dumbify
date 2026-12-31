#!/bin/bash
# The reader of contact files. Needs only Java, no emulator.
here=$(cd "$(dirname "$0")" && pwd); out=$(mktemp -d); trap 'rm -r "${out:?}"' EXIT
java=${JAVA_HOME:+$JAVA_HOME/bin/}
"${java}javac" -d "$out" "$here/../../../../vendor-extra/apps/DumbifyContacts/src/org/dumbify/contacts/Vcard.java" "$here/TryCards.java" && "${java}java" -cp "$out" org.dumbify.contacts.TryCards
