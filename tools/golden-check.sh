#!/bin/bash
# Release check: the scripted golden check. The same made-up server (edition.GoldenDump) goes through
# 1.0.3 and through this tree: the daily and weekly facts, every voice's prompt, the plain paper, the kinds prompts and the
# rendered pages. edition.GoldenCheck then confirms every key and line keeps its exact value, except the intended changes
# it lists, each tied to its test. Exit 1 on any other change.
#
#   tools/golden-check.sh [BASE]     BASE = the 1.0.3 commit to compare with (default 31930c3, Masthead 1.0.3)
#
# Needs ./build.sh test first (build/classes and build/test). Writes build/golden/{base,new}; the report goes to stdout.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
J=${JAVA_HOME:-/usr/lib/jvm/temurin-25-jdk-amd64}/bin
BASE=${1:-31930c3}
[ -d build/test ] || { echo "golden-check: run ./build.sh test first"; exit 1; }
CP=$(ls "$ROOT"/lib/compile/*.jar | paste -sd:)
TCP=$(ls "$ROOT"/lib/test/*.jar | paste -sd:)
G="$ROOT/build/golden"
rm -rf "$G" && mkdir -p "$G/old"
T=$(mktemp -d)   # the dumper's made-up server folders
trap 'rm -rf "$T"' EXIT
# 1.0.3's sources with this tree's dumper beside its GoldenTool
git archive "$BASE" src | tar -x -C "$G/old"
cp src/test/java/io/github/eastmadc/masthead/edition/GoldenDump.java "$G/old/src/test/java/io/github/eastmadc/masthead/edition/"
"$J/javac" --release 21 -nowarn -Xlint:-options -encoding UTF-8 -cp "$CP" -d "$G/old/classes" $(find "$G/old/src/main/java" -name '*.java')
cp -r "$G/old/src/main/resources/." "$G/old/classes/"
"$J/javac" --release 21 -nowarn -Xlint:-options -encoding UTF-8 -cp "$G/old/classes:$CP:$TCP" -d "$G/old/test" $(find "$G/old/src/test/java" -name '*.java')
D=io.github.eastmadc.masthead.edition.GoldenDump
(cd "$G/old" && env -u ANTHROPIC_API_KEY -u MASTHEAD_AI_KEY "$J/java" -Djava.io.tmpdir="$T" -cp "classes:test:$CP:$TCP" $D "$G/base" "$ROOT/src/test/golden/kinds" > /dev/null)
env -u ANTHROPIC_API_KEY -u MASTHEAD_AI_KEY "$J/java" -Djava.io.tmpdir="$T" -cp "build/classes:build/test:$CP:$TCP" $D "$G/new" src/test/golden/kinds > /dev/null
echo "golden-check: 1.0.3 = $(git rev-parse --short "$BASE"), this tree = $(git rev-parse --short HEAD)$([ -z "$(git status --porcelain -- src tools)" ] || echo ' with uncommitted changes')"
"$J/java" -cp "build/classes:build/test:$CP:$TCP" io.github.eastmadc.masthead.edition.GoldenCheck "$G/base" "$G/new"
