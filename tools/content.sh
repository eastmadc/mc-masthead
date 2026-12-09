#!/bin/bash
# Build one content fixture from Mojang's server jar and Paper's API jar, with no server boot, and merge its ids into the
# reviewed lists in src/main/resources (DESIGN.md, 'New game content and Minecraft updates'). Read the report it prints,
# then clear every "?" line (J3).
# When the jar is the newest, it also runs the jar's own stats fixer over the older fixtures and the fixer files (FixProbe).
#   tools/content.sh <ver> <server.jar> <paper-api classpath>
# The classpath is paper-api and its own libraries (26.x needs Adventure 5, not the 4.24 Masthead compiles with), all for
# the same Minecraft version: Capture stops when its entities or blocks differ. A Paper server's libraries/ holds them:
# Example: tools/content.sh 26.4 server.jar "$(find <paper 26.4 server>/libraries -name '*.jar' | paste -sd:)"
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: tools/content.sh <ver> <server.jar> <paper-api classpath>"; exit 1; }
VER=$1
JAR=$(realpath "$2")
API=$(echo "$3" | tr ':' '\n' | xargs -r realpath | paste -sd:)
cd "$(dirname "$0")/.."
J=${JAVA_HOME:-/usr/lib/jvm/temurin-25-jdk-amd64}/bin
[ -d lib/compile ] || { echo "run tools/fetch-libs.sh first"; exit 1; }
W=$PWD/build/content-$VER
rm -rf "$W" && mkdir -p "$W/gen/tmp" "$W/classes"
trap 'rm -rf "$W"' EXIT   # the generator output is about 130 MB
# 1. the data generator, from its own empty folder (the bundler unpacks its libraries into the current folder)
(cd "$W/gen" && "$J/java" -Djava.io.tmpdir="$W/gen/tmp" -DbundlerMainClass=net.minecraft.data.Main -jar "$JAR" --reports --server > gen.log 2>&1) \
  || { tail -20 "$W/gen/gen.log"; echo "content.sh: the data generator failed"; exit 1; }
# Capture and FixClassify, compiled against the paper-api Masthead builds with and run against the given one
LIBS=$(ls lib/compile/*.jar | grep -v '/paper-api-' | paste -sd:)
"$J/javac" --release 21 -nowarn -Xlint:-options -encoding UTF-8 -cp "$(ls lib/compile/*.jar | paste -sd:)" -d "$W/classes" \
  $(find src/main/java -name '*.java') src/test/java/io/github/eastmadc/masthead/content/{Capture,Fixtures,FixClassify}.java
# src/main/resources on the classpath: the report's Stats.unit reads custom-stats.txt and stat-renames.txt from it
run() { local c=$1; shift; "$J/java" -Djava.io.tmpdir="$W/gen/tmp" -cp "$W/classes:$PWD/src/main/resources:$API:$LIBS" "io.github.eastmadc.masthead.content.$c" "$@"; }
# 2. the fixer probe, only when this jar is above every other committed fixture: the jar's own stats loader, from an empty folder
P=$W/probe
mkdir -p "$P/run/tmp" "$P/classes"
run FixClassify "$VER" "$JAR" "$P/inputs.json"
if [ -s "$P/inputs.json" ]; then
  SCP=$(find "$W/gen/versions" "$W/gen/libraries" -name '*.jar' | sort | paste -sd:)
  "$J/javac" --release 25 -nowarn -encoding UTF-8 -cp "$SCP" -d "$P/classes" tools/FixProbe.java
  (cd "$P/run" && "$J/java" -Djava.io.tmpdir="$P/run/tmp" -cp "$P/classes:$SCP" FixProbe "$P/inputs.json" "$W/gen/generated/reports/registries.json" "$P" > probe.log 2>&1) \
    || { tail -20 "$P/run/probe.log"; echo "content.sh: the fixer probe failed"; exit 1; }
  PROBE=$P
fi
# 3. Capture
run Capture "$VER" "$JAR" "$W/gen" "src/test/content/$VER/content.json" ${PROBE:+"$PROBE"}
echo "content.sh: wrote src/test/content/$VER/content.json; see git diff"
