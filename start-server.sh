#!/usr/bin/env bash
# Start a Lattice server on Minestom.
#
#   ./start-server.sh                run the built LatticeMinestom jar
#   ./start-server.sh --build        run the Gradle jar build first, then start
#   ./start-server.sh --no-viaproxy  do not start the in-process 1.8 translation listener
#   ./start-server.sh --selftest bedwars/Lighthouse   run one selftest and exit
#
# Minestom speaks the modern protocol. The built-in via module (ViaVersion + ViaBackwards + ViaRewind, shipped
# inside LatticeMinestom.jar and configured from config.yml's `via:` section) listens on 25566 and forwards 1.8
# clients to Lattice on 25577. No external ViaProxy process is started. The 1.8 client endpoint is localhost:25566.
#
# Env:
#   LATTICE_MEM           heap for Lattice, default "128m 512m" (initial and max)
#   LATTICE_PORT          Lattice port, default 25577
#   LATTICE_PROXY_PORT    1.8 endpoint port, default from config.yml's via.bind-address (25566)
#   LATTICE_JVM_OPTS      extra JVM options for Lattice
#   JAVA_HOME             JDK 25 or newer; otherwise .tools/jdk* or java on PATH is used
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
PORT="${LATTICE_PORT:-25577}"
JAR="$ROOT/modules/core/build/libs/LatticeMinestom.jar"

BUILD=0
VIA_DISABLED=0
SELFTEST=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --build) BUILD=1 ;;
    --no-viaproxy) VIA_DISABLED=1 ;;
    --selftest)
      shift
      [ "$#" -gt 0 ] || { echo "--selftest needs a map, e.g. bedwars/Lighthouse" >&2; exit 2; }
      SELFTEST="$1"
      ;;
    -h|--help) awk 'NR>1 && /^#/ {sub(/^# ?/,""); print; next} NR>1 {exit}' "$0"; exit 0 ;;
    *) echo "unknown option: $1 (try --help)" >&2; exit 2 ;;
  esac
  shift
done

# --- Java 25+ (Minestom 2026.12 requires it) ------------------------------------------------------
java_major() { "$1" -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p'; }

JAVA=""
for candidate in "$ROOT"/.tools/jdk*/bin/java "${JAVA_HOME:+$JAVA_HOME/bin/java}" "$(command -v java || true)"; do
  [ -n "$candidate" ] && [ -x "$candidate" ] || continue
  major="$(java_major "$candidate")"
  if [ -n "$major" ] && [ "$major" -ge 25 ] 2>/dev/null; then JAVA="$candidate"; break; fi
done
if [ -z "$JAVA" ]; then
  echo "No JDK 25+ found. Install Temurin 25 (https://adoptium.net/temurin/releases/) and set JAVA_HOME." >&2
  exit 1
fi
echo "Java: $JAVA ($(java_major "$JAVA"))"

# --- build ----------------------------------------------------------------------------------------
if [ "$BUILD" = "1" ]; then
  echo "Building..."
  ( cd "$ROOT" && JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$JAVA")")")" \
      bash gradlew --no-daemon :core:jar )
fi
if [ ! -f "$JAR" ]; then
  echo "Missing $(basename "$JAR"). Run './start-server.sh --build'." >&2
  exit 1
fi

# --- Lattice (with the in-process 1.8 translation module) -----------------------------------------
read -r mem_min mem_max <<<"${LATTICE_MEM:-128m 512m}"
VIA_ARGS=()
[ "$VIA_DISABLED" = "1" ] && VIA_ARGS+=("-Dlattice.via.enabled=false")
if [ -n "${LATTICE_PROXY_PORT:-}" ]; then
  VIA_ARGS+=("-Dlattice.via.bind=0.0.0.0:${LATTICE_PROXY_PORT}")
fi
SERVER_PID=""
cleanup() {
  if [ -n "$SERVER_PID" ] && kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true
    wait "$SERVER_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

cd "$ROOT"
if [ -n "$SELFTEST" ]; then
  "$JAVA" -Xms"$mem_min" -Xmx"$mem_max" -XX:MaxMetaspaceSize=160m ${LATTICE_JVM_OPTS:-} \
      -Dlattice.port="$PORT" -Dlattice.maps=maps \
      -Dlattice.selftest="$SELFTEST" -Dlattice.selftest.ticks="${LATTICE_SELFTEST_TICKS:-800}" \
      "${VIA_ARGS[@]}" -jar "$JAR" &
else
  "$JAVA" -Xms"$mem_min" -Xmx"$mem_max" -XX:MaxMetaspaceSize=160m ${LATTICE_JVM_OPTS:-} \
      -Dlattice.port="$PORT" -Dlattice.maps=maps \
      "${VIA_ARGS[@]}" -jar "$JAR" &
fi
SERVER_PID=$!
# wait (not a foreground child) so INT/TERM reach the traps
set +e
wait "$SERVER_PID"
STATUS=$?
set -e
SERVER_PID=""
exit "$STATUS"
