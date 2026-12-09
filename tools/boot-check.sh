#!/bin/bash
# Release check (J4): boot one server in a fresh folder with the release jar, run one preview edition and check the
# log, /masthead status, LinkCheck and the javac removal check. It never reads or copies a live server.
#
#   tools/boot-check.sh <paper jar> --java <bin> [--allow <name>…] [--offline] [--datapack <dir>] [--world <dir> [--keep]] [--dry-run]
#
#   --java      the server's Java; must match the README row (21 for 1.21.x, 25 for 26.x)
#   --allow     whitelist a test account (an adult's or a test-only one, never a player's); printed as "account 1", …
#               The script then waits while you play: lines you type go to the server console, an empty line goes on.
#   --offline   online-mode=false, so account 2 can be a made-up offline name (the server still binds 127.0.0.1 only)
#   --datapack  copy that folder into the world's datapacks and check it is enabled
#   --world     use that folder instead of a fresh one under build/; --keep keeps it afterwards (first upgrade boot only).
#               The folder must not exist yet, or come from an earlier --keep run (it holds .boot-check): it is deleted after.
#   --dry-run   print what would be written and run; write and start nothing
#
# Run boots when nobody plays on a server on the same machine. Needs ./build.sh test first (the jar, build/classes and, for a version
# with a content fixture, build/expected-start-<ver>.txt). Never rebuild while a boot runs: build.sh deletes build/,
# the boot's folder too.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BJ=${JAVA_HOME:-/usr/lib/jvm/temurin-25-jdk-amd64}/bin   # build.sh's JDK, for LinkCheck and javac
die() { echo "boot-check: $*" >&2; exit 1; }
val() { [ -n "${2:-}" ] || die "$1 needs a value"; }

JAR="" JAVA="" OFFLINE="" DATAPACK="" WORLD="" KEEP="" DRY=""; ALLOW=()
while [ $# -gt 0 ]; do
  case $1 in
    --java) val "$@"; JAVA=$2; shift ;;
    --allow) [[ ${2:-} =~ ^[A-Za-z0-9_]{3,16}$ ]] || die "--allow needs a Minecraft name"; ALLOW+=("$2"); shift ;;
    --offline) OFFLINE=1 ;;
    --datapack) val "$@"; DATAPACK=$2; shift ;;
    --world) val "$@"; WORLD=$2; shift ;;
    --keep) KEEP=1 ;;
    --dry-run) DRY=1 ;;
    -*) die "unknown option $1" ;;
    *) [ -z "$JAR" ] || die "one paper jar only"; JAR=$1 ;;
  esac
  shift
done
[ -f "$JAR" ] || die "usage: tools/boot-check.sh <paper jar> --java <bin> [--allow <name>…] [--offline] [--datapack <dir>] [--world <dir> [--keep]] [--dry-run]"
[ -n "$JAVA" ] || die "--java <bin> is required"
[ -z "$KEEP" ] || [ -n "$WORLD" ] || die "--keep needs --world"
[ -z "$DATAPACK" ] || [ -d "$DATAPACK" ] || die "no folder $DATAPACK"
[ -z "$WORLD" ] || [ ! -e "$WORLD" ] || [ -f "$WORLD/.boot-check" ] || die "refusing: $WORLD exists and was not made by boot-check"
for c in unzip ss mkfifo nice; do command -v $c >/dev/null || die "$c is required"; done
JAR=$(realpath "$JAR")
JAVA=$(command -v "$JAVA") || die "no java at --java"; [[ $JAVA == /* ]] || JAVA=$PWD/$JAVA
RJ=$(ls "$ROOT"/build/Masthead-*.jar 2>/dev/null | head -1 || true)
[ -n "$RJ" ] && [ -d "$ROOT/build/classes" ] || die "no build/Masthead-*.jar: run ./build.sh first"

MC=$(unzip -p "$JAR" version.json 2>/dev/null | sed -nE 's/^ *"id": *"([^"]+)".*/\1/p' | head -1 || true)
[ -n "$MC" ] || die "cannot read the Minecraft version from $JAR"
# checked before anyone plays, so a two-client session is not lost at the end
[ ! -f "$ROOT/src/test/content/$MC/content.json" ] || [ -f "$ROOT/build/expected-start-$MC.txt" ] || die "no build/expected-start-$MC.txt: run ./build.sh test first"
case $MC in 1.*) WANT=21 ;; *) WANT=25 ;; esac
major() { "$1" -version 2>&1 | sed -nE 's/.* version "([0-9]+).*/\1/p' | head -1 || true; }
JM=$(major "$JAVA")
[ "$JM" = "$WANT" ] || die "Minecraft $MC needs Java $WANT, but --java is Java ${JM:-unknown}"
echo "Minecraft $MC"
echo "java $JM"
echo "build JDK $(major "$BJ/java")"

free_port() { local p; while :; do p=$((20000 + RANDOM % 40000)); [ -z "$(ss -Htln "sport = :$p")" ] && { echo $p; return; }; done; }
PORT=$(free_port); QPORT=$(free_port); while [ "$QPORT" = "$PORT" ]; do QPORT=$(free_port); done
PROPS="server-ip=127.0.0.1
server-port=$PORT
query.port=$QPORT
enable-rcon=false
white-list=true
enforce-whitelist=true
online-mode=$([ -n "$OFFLINE" ] && echo false || echo true)"
# the jar's own default config (writer none, blank keys, no alert channels) with three overrides; the edition time is
# 23:59 so the scheduled edition cannot run 20 s after start-up and snapshot the day before anyone plays
CONFIG=$(unzip -p "$RJ" config.yml | awk '
  /^[^ #]/ { sec = $1 }
  sec == "web:" && /^  mode:/ { sub(/mode:.*/, "mode: off") }
  sec == "features:" && /^  construction:/ { sub(/construction:.*/, "construction: true") }
  sec == "schedule:" && /^  time:/ { sub(/time:.*/, "time: \"23:59\"") }
  { print }')
yget() { awk -v s="$1:" -v k="$2:" '/^[^ #]/ { sec = $1 } sec == s && $1 == k { v = $2; gsub(/"/, "", v); print v; exit }'; }

verify() {   # $1 config.yml, $2 server.properties: refuse unless every override is there
  local w b f t
  w=$(yget writer mode <<<"$1"); b=$(yget web mode <<<"$1"); f=$(yget features construction <<<"$1"); t=$(yget schedule time <<<"$1")
  [ "$w" = none ] || die "refusing: writer.mode is $w, not none"
  [ "$b" = off ] || die "refusing: web.mode is $b, not off"
  [ "$f" = true ] || die "refusing: features.construction is $f, not true"
  [ "$t" = 23:59 ] || die "refusing: schedule.time is $t, not 23:59"
  ! grep -qE '^ *api-key(-file)?: *"?[^" #]' <<<"$1" || die "refusing: an api-key value is set"
  for k in server-ip=127.0.0.1 enable-rcon=false white-list=true enforce-whitelist=true; do
    grep -qx "$k" <<<"$2" || die "refusing: server.properties lacks $k"
  done
  echo "config.yml: writer.mode $w"
  echo "config.yml: web.mode $b"
  echo "config.yml: features.construction $f"
  echo "config.yml: schedule.time $t"
  echo "config.yml: no api-key value"
  sed 's/^/server.properties: /' <<<"$2"
}

CMD=(nice -n 10 env -u ANTHROPIC_API_KEY -u MASTHEAD_AI_KEY "$JAVA" -Xms1G -Xmx2G -Djava.io.tmpdir=tmp -jar "$JAR" --nogui)
NAMES=""; for i in "${!ALLOW[@]}"; do NAMES+="${NAMES:+, }account $((i + 1))"; done
echo "folder: ${WORLD:-a new one under build/}$([ -n "$KEEP" ] && echo ", kept" || echo ", deleted after")"
echo "eula.txt: eula=true"
echo "whitelist: ${NAMES:-nobody}"
echo "plugins: $(basename "$RJ")"
[ -z "$DATAPACK" ] || echo "datapack: $(basename "$DATAPACK")"
echo "server: ${CMD[*]}"
echo "then: masthead preview, masthead status, the start line, the log's error lines, LinkCheck and javac --release 25 -Xlint:removal against libraries/"
if [ -n "$DRY" ]; then verify "$CONFIG" "$PROPS"; echo "dry run: nothing written, nothing started"; exit 0; fi

# ---- the boot
# a kept folder still holds the earlier server's libraries/, which would sort ahead of this one's for LinkCheck and javac
if [ -n "$WORLD" ]; then mkdir -p "$WORLD" && touch "$WORLD/.boot-check" && rm -rf "$WORLD/libraries"; DIR=$(realpath "$WORLD"); else mkdir -p "$ROOT/build"; DIR=$(mktemp -d "$ROOT/build/boot.XXXXXX"); fi
PID=""
cleanup() {
  local rc=$?
  set +e
  if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
    echo stop >&3
    for _ in $(seq 60); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
    kill -9 "$PID" 2>/dev/null
    wait "$PID" 2>/dev/null
  fi
  if [ -n "$KEEP" ]; then echo "kept $DIR"; else rm -rf "$DIR"; fi
  exit $rc
}
trap cleanup EXIT
mkdir -p "$DIR/tmp" "$DIR/plugins/Masthead" "$DIR/plugins/bStats"
echo "eula=true" > "$DIR/eula.txt"
echo "$PROPS" > "$DIR/server.properties"
echo "[]" > "$DIR/whitelist.json"
rm -f "$DIR"/plugins/Masthead-*.jar && cp "$RJ" "$DIR/plugins/"
echo "$CONFIG" > "$DIR/plugins/Masthead/config.yml"
echo "enabled: false" > "$DIR/plugins/bStats/config.yml"   # a test server reports nothing to bStats
if [ -n "$DATAPACK" ]; then mkdir -p "$DIR/world/datapacks" && cp -r "$DATAPACK" "$DIR/world/datapacks/"; fi
verify "$(cat "$DIR/plugins/Masthead/config.yml")" "$(cat "$DIR/server.properties")" > /dev/null

LOG="$DIR/out.log"
scrub() {   # log lines without their time stamp and colours, account names replaced
  local i e=()
  for i in "${!ALLOW[@]}"; do e+=(-e "s/${ALLOW[$i]}/account $((i + 1))/gI"); done
  sed -E -e 's/\x1b\[[0-9;]*m//g' -e 's/^\[[0-9:]+ [A-Z]+\]: //' "${e[@]}"
}
ERRORS='NoSuchMethodError|NoSuchFieldError|NoClassDefFoundError|AbstractMethodError|IncompatibleClassChangeError|Failed to register events|Could not pass event|but the event is Deprecated|generated an exception|Unhandled exception executing command|invalid EventHandler method signature'
fail() { grep -m20 -E "$ERRORS" "$LOG" 2>/dev/null | scrub || true; die "$*"; }
size() { stat -c %s "$LOG"; }
send() { printf '%s\n' "$1" >&3; }
wait_for() {   # $1 regex, $2 seconds, $3 log offset: prints the first matching line after the offset
  local t l
  for ((t = 0; t < $2; t++)); do
    l=$(tail -c +"$(($3 + 1))" "$LOG" | grep -m1 -E "$1" || true)
    if [ -n "$l" ]; then printf '%s\n' "$l"; return 0; fi
    kill -0 "$PID" 2>/dev/null || { echo "boot-check: the server stopped" >&2; return 1; }
    sleep 1
  done
  return 1
}

rm -f "$DIR/console" && mkfifo "$DIR/console"
exec 3<>"$DIR/console"
: > "$LOG"
(cd "$DIR" && exec "${CMD[@]}") < "$DIR/console" > "$LOG" 2>&1 &
PID=$!
wait_for 'Done \(' 900 0 > /dev/null || fail "the server did not finish starting"
VL=$(grep -m1 -o 'This server is running .*' "$LOG" || true)
echo "${VL:-no server version line}"
# any 26.4 line must parse to a build number, so a release candidate's ("26.4-rc-2-48-dev") is refused too
if [[ $VL == *"Paper version 26.4-"* ]] && ! { [[ $VL =~ Paper\ version\ 26\.4-([0-9]+)- ]] && [ "${BASH_REMATCH[1]}" -ge 53 ]; }; then fail "26.4 boots use build 53 or newer (the build lib/link pins)"; fi

for n in "${ALLOW[@]}"; do
  o=$(size); send "whitelist add $n"
  l=$(wait_for 'to the whitelist|already whitelisted|does not exist' 60 "$o") || fail "no answer to whitelist add"
  [[ $l != *"does not exist"* ]] || fail "an --allow account does not exist (online mode needs real accounts)"
done
if [ -n "$DATAPACK" ]; then
  o=$(size); send "datapack list enabled"
  l=$(wait_for 'data pack\(s\) enabled|no data packs enabled' 30 "$o") || fail "no answer to datapack list enabled"
  [[ $l == *"file/$(basename "$DATAPACK")"* ]] || fail "the datapack is not enabled"
  echo "datapack: $(basename "$DATAPACK") enabled"
fi
if [ ${#ALLOW[@]} -gt 0 ]; then
  echo "Up on 127.0.0.1:$PORT: connect through ssh -L $PORT:127.0.0.1:$PORT and play. Lines you type go to the server console; an empty line goes on."
  while IFS= read -r l && [ -n "$l" ]; do send "$l"; done
fi

# the scheduled edition can be running already (it starts 20 s after start-up once the day's time has passed): wait for it, then ask again
for try in 1 2 3; do
  o=$(size); send "masthead preview"
  l=$(wait_for 'edition [0-9-]+(:| failed)|already being written' 1800 "$o") || fail "the preview did not finish"
  if [[ $l == *already* ]]; then wait_for 'edition [0-9-]+(:| failed)' 1800 "$o" > /dev/null || fail "the running edition did not finish"; continue; fi
  break
done
[[ $l == *edition* ]] || fail "the preview never started"
[[ $l != *failed* ]] || fail "the preview failed"
S=$(tail -c +"$((o + 1))" "$LOG" | grep -m1 -oE 'stats: [0-9]+ player rows read' || true)
[ -n "$S" ] || fail "the preview logged no 'stats: N player rows read' line"
echo "preview: $S"
if [ ${#ALLOW[@]} -gt 0 ] && [[ $S == "stats: 0 "* ]]; then fail "no stats file was read (N is 0)"; fi

o=$(size); send "masthead status"
wait_for ': writer [a-z-]+, web ' 60 "$o" > /dev/null || fail "no answer to masthead status"
sleep 3
echo "status:"
STATUS=$(tail -c +"$((o + 1))" "$LOG" | scrub)
echo "$STATUS"
[[ $STATUS == *"writer none, web off"* ]] || fail "status does not show writer none, web off"

# a version with a content fixture logs exactly the start line ConstructionTest wrote from it (mob groups read by tag name)
if [ -f "$ROOT/src/test/content/$MC/content.json" ]; then
  ST=$(scrub < "$LOG" | grep -m1 -oE 'construction: [0-9]+ mobs, .*' || true)
  [ "$ST" = "$(cat "$ROOT/build/expected-start-$MC.txt")" ] || fail "the start line '${ST:-none}' is not build/expected-start-$MC.txt's"
  echo "start line: $ST"
fi

if grep -qE "$ERRORS" "$LOG"; then fail "the log has the error lines above"; fi
echo "log: none of the listed errors"

"$BJ/java" -Djava.io.tmpdir="$DIR/tmp" "$ROOT/src/test/java/io/github/eastmadc/masthead/content/LinkCheck.java" "$ROOT/build/classes" "$DIR/libraries" || fail "LinkCheck found problems"
"$BJ/javac" --release 25 -Xlint:removal -Xlint:-options -Werror -encoding UTF-8 -d "$DIR/lint" -J-Djava.io.tmpdir="$DIR/tmp" \
  -cp "$(find "$DIR/libraries" -name '*.jar' | sort | paste -sd:)" $(find "$ROOT/src/main/java" -name '*.java') || fail "javac failed against this server's libraries (see above)"
echo "javac --release 25 -Xlint:removal: no warnings"
echo "boot-check: passed"
