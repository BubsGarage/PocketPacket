#!/usr/bin/env bash
# Compile the core code and run every off-phone test. Stops at the first failure.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
javac -d build app/src/main/java/com/bubsgarage/pocketpacket/core/*.java tools/*.java
for t in tools/*Test.java; do
    t=$(basename "$t" .java)
    if java -cp build "$t" > "build/$t.log" 2>&1; then echo "  ok    $t"
    else echo "  FAIL  $t"; grep -i fail "build/$t.log" || tail -5 "build/$t.log"; exit 1; fi
done
echo "== All tests passed"
