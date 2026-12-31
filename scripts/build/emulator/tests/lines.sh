#!/bin/bash
# The lists inside a note: ticking, going on with a list, and files in and out. Needs only Java, no emulator.
here=$(cd "$(dirname "$0")" && pwd); out=$(mktemp -d); trap 'rm -r "${out:?}"' EXIT
java=${JAVA_HOME:+$JAVA_HOME/bin/}
"${java}javac" -d "$out" "$here/../../../../vendor-extra/apps/DumbifyNotes/src/org/dumbify/notes/Lines.java" "$here/TryLines.java" && "${java}java" -cp "$out" org.dumbify.notes.TryLines
