#!/bin/bash
# Days, times and repeating, as people write them, for Reminders. Needs only Java, no emulator.
here=$(cd "$(dirname "$0")" && pwd); out=$(mktemp -d); trap 'rm -r "${out:?}"' EXIT
java=${JAVA_HOME:+$JAVA_HOME/bin/}
"${java}javac" -d "$out" "$here/../../../../vendor-extra/apps/DumbifyReminders/src/org/dumbify/reminders/When.java" "$here/TryWhen.java" && "${java}java" -cp "$out" org.dumbify.reminders.TryWhen
