#!/bin/bash
# The calculator's arithmetic. Needs only Java, no emulator.
here=$(cd "$(dirname "$0")" && pwd); out=$(mktemp -d); trap 'rm -r "${out:?}"' EXIT
java=${JAVA_HOME:+$JAVA_HOME/bin/}
"${java}javac" -d "$out" "$here/../../../../vendor-extra/apps/DumbifyCalculator/src/org/dumbify/calculator/Sum.java" "$here/TrySums.java" && "${java}java" -cp "$out" org.dumbify.calculator.TrySums
