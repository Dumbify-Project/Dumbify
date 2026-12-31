#!/bin/bash
# What Music plays in which order: shuffle, repeat, moving and taking out. Needs only Java, no emulator.
here=$(cd "$(dirname "$0")" && pwd); out=$(mktemp -d); trap 'rm -r "${out:?}"' EXIT
java=${JAVA_HOME:+$JAVA_HOME/bin/}
"${java}javac" -d "$out" "$here/../../../../vendor-extra/apps/DumbifyMusic/src/org/dumbify/music/Queue.java" "$here/TryQueue.java" && "${java}java" -cp "$out" org.dumbify.music.TryQueue
