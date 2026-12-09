#!/bin/bash
# Build build/Masthead.jar (javac + jar; no Maven/Gradle needed). First run tools/fetch-libs.sh once.
#   ./build.sh          compile + jar
#   ./build.sh test     also compile and run the tests
set -euo pipefail
cd "$(dirname "$0")"
J=${JAVA_HOME:-/usr/lib/jvm/temurin-25-jdk-amd64}/bin
[ -d lib/compile ] || { echo "run tools/fetch-libs.sh first"; exit 1; }
CP=$(ls lib/compile/*.jar | paste -sd:)
rm -rf build && mkdir -p build/classes build/test
"$J/javac" --release 21 -nowarn -Xlint:-options -encoding UTF-8 -cp "$CP" -d build/classes $(find src/main/java -name '*.java')
cp -r src/main/resources/. build/classes/
VER=$(grep -m1 '^version:' src/main/resources/plugin.yml | tr -d "' " | cut -d: -f2)
# our own Created-By line: the jar tool would write its exact JDK build there, and the hash would change with every JDK patch
printf 'Created-By: Masthead build.sh\n' > build/manifest.txt
"$J/jar" --create --manifest build/manifest.txt --date="$(git log -1 --format=%cI 2>/dev/null || echo 2026-01-01T00:00:00Z)" --file "build/Masthead-$VER.jar" -C build/classes .
echo "built build/Masthead-$VER.jar"
if [ "${1:-}" = test ]; then
  TCP=$(ls lib/test/*.jar 2>/dev/null | paste -sd: || true)
  "$J/javac" --release 21 -nowarn -Xlint:-options -encoding UTF-8 -cp "build/classes:$CP:$TCP" -d build/test $(find src/test/java -name '*.java')
  R="build/classes:build/test:$CP:$TCP"
  # J1(e2): the plugin must link and compile against the newest server's API (lib/link). The compile goes to its own
  # folder, so the shipped classes stay Java 21. A deprecation is listed for the reader; any other warning fails.
  [ -d lib/link ] || { echo "run tools/fetch-libs.sh first (lib/link)"; exit 1; }
  LCP=$( (ls lib/link/*.jar; ls lib/compile/*.jar | grep -v -e /paper-api- -e /adventure- -e /examination- -e /option-) | paste -sd:)
  if "$J/javac" --release 25 -Xlint:removal,deprecation -Xlint:-options -encoding UTF-8 -cp "$LCP" -d build/link $(find src/main/java -name '*.java') > build/test-link-javac.log 2>&1 \
      && ! grep 'warning:' build/test-link-javac.log | grep -qv '\[deprecation\]'; then
    echo "PASS javac --release 25 against lib/link"; grep '\[deprecation\]' build/test-link-javac.log | sed 's/^/  /' || true
  else cat build/test-link-javac.log; echo "FAIL javac against lib/link (build/test-link-javac.log)"; exit 1; fi
  "$J/java" -cp "$R" io.github.eastmadc.masthead.content.LinkCheck build/classes lib/link > build/test-LinkCheck.log 2>&1 \
    && echo "PASS content.LinkCheck against lib/link" || { cat build/test-LinkCheck.log; echo "FAIL content.LinkCheck (build/test-LinkCheck.log)"; exit 1; }
  TT=$(mktemp -d)  # every suite makes temp folders and keeps them; they can fill /tmp with GBs
  trap 'rm -rf "$TT"' EXIT
  # every *Test.java with a main runs, so a new suite cannot be left out; GoldenTest needs arguments, QrBitmapTest has its own line
  for f in $(find src/test/java -name '*Test.java' | sort); do
    grep -q 'static void main' "$f" || continue
    c=${f#src/test/java/}; c=${c%.java}; c=${c//\//.}; t=${c#io.github.eastmadc.masthead.}
    case $t in facts.GoldenTest|qr.QrBitmapTest) continue ;; esac
    "$J/java" -Djava.io.tmpdir="$TT" -cp "$R" "$c" > "build/test-$t.log" 2>&1 && echo "PASS $t" || { echo "FAIL $t (build/test-$t.log)"; exit 1; }
  done
  "$J/java" -Djava.io.tmpdir="$TT" -cp "$R" io.github.eastmadc.masthead.qr.QrBitmapTest build/qr > build/test-qr.log 2>&1 && echo "PASS qr.QrBitmapTest" || { echo "FAIL qr"; exit 1; }
fi
