#!/usr/bin/env bash
# Teste de layout sem Android: usa stubs e os vetores gerados pelo build.
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d); trap 'rm -rf -- "$tmp"' EXIT
python3 tools/build_art.py "$tmp" >/dev/null
javac() { java -m jdk.compiler/com.sun.tools.javac.Main "$@"; }
javac -d "$tmp/classes" -sourcepath src/main/java:tests/stubs \
  "$tmp/NetworkVectors.java" "$tmp/BatteryVectors.java" tests/StatusLayoutTest.java
java -ea -cp "$tmp/classes" dev.saanmyetf.pixelstatusrev.StatusLayoutTest
echo "StatusLayoutTest OK"
