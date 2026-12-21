#!/usr/bin/env bash
# Start a Lattice server on Minestom.
#
#   ./start-server.sh                run the built LatticeMinestom jar and start ViaProxy in front of it
#   ./start-server.sh --build        run the Gradle jar build first, then start
#   ./start-server.sh --no-viaproxy  only run Lattice (modern clients connect to LATTICE_PORT directly)
#   ./start-server.sh --selftest bedwars/Lighthouse   run one selftest and exit (no ViaProxy)
#
# Minestom speaks the modern protocol. ViaProxy listens on 25566 and forwards 1.8 clients to Lattice on
# 25577; it is downloaded into libs/viaproxy on first run and stopped again when this script exits.
# The 1.8 client endpoint is localhost:25566.
#
# Env:
#   LATTICE_MEM           heap for Lattice, default "128m 512m" (initial and max)
#   LATTICE_PORT          Lattice port, default 25577
#   LATTICE_PROXY_PORT    ViaProxy port, default 25566
#   LATTICE_JVM_OPTS      extra JVM options for Lattice
#   VIA_PROXY_VERSION     ViaProxy version, default 3.5.1
#   VIA_PROXY_JAR         use this ViaProxy jar instead of libs/viaproxy/ViaProxy-<version>.jar
#   JAVA_HOME             JDK 25 or newer; otherwise .tools/jdk* or java on PATH is used
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
RUN="$ROOT/run"
PORT="${LATTICE_PORT:-25577}"
PROXY_PORT="${LATTICE_PROXY_PORT:-25566}"
VIA_PROXY_VERSION="${VIA_PROXY_VERSION:-3.5.1}"
VIA_PROXY_URL="https://github.com/ViaVersion/ViaProxy/releases/download/v${VIA_PROXY_VERSION}/ViaProxy-${VIA_PROXY_VERSION}.jar"
VIA_PROXY_JAR="${VIA_PROXY_JAR:-$ROOT/libs/viaproxy/ViaProxy-${VIA_PROXY_VERSION}.jar}"
JAR="$ROOT/modules/core/build/libs/LatticeMinestom.jar"

BUILD=0
VIA_PROXY=1
SELFTEST=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --build) BUILD=1 ;;
    --no-viaproxy) VIA_PROXY=0 ;;
    --selftest)
      shift
      [ "$#" -gt 0 ] || { echo "--selftest needs a map, e.g. bedwars/Lighthouse" >&2; exit 2; }
      SELFTEST="$1"
      VIA_PROXY=0
      ;;
    -h|--help) awk 'NR>1 && /^#/ {sub(/^# ?/,""); print; next} NR>1 {exit}' "$0"; exit 0 ;;
    *) echo "unknown option: $1 (try --help)" >&2; exit 2 ;;
  esac
  shift
done

download() {
  if command -v curl >/dev/null 2>&1; then curl -fsSL "$1" -o "$2"
  elif command -v wget >/dev/null 2>&1; then wget -qO "$2" "$1"
  else echo "Neither curl nor wget is installed." >&2; exit 1
  fi
}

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

# --- ViaProxy -------------------------------------------------------------------------------------
PROXY_PID=""
SERVER_PID=""
cleanup() {
  if [ -n "$SERVER_PID" ] && kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true
    wait "$SERVER_PID" 2>/dev/null || true
  fi
  if [ -n "$PROXY_PID" ] && kill -0 "$PROXY_PID" 2>/dev/null; then
    kill "$PROXY_PID" 2>/dev/null || true
    wait "$PROXY_PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if [ "$VIA_PROXY" = "1" ]; then
  if [ ! -f "$VIA_PROXY_JAR" ]; then
    echo "Downloading ViaProxy $VIA_PROXY_VERSION..."
    mkdir -p "$(dirname "$VIA_PROXY_JAR")"
    download "$VIA_PROXY_URL" "$VIA_PROXY_JAR" || { echo "Could not download ViaProxy" >&2; exit 1; }
  fi
  mkdir -p "$RUN/viaproxy"
  # ViaProxy refuses to start with less than 256 MB of heap, so -Xmx256m is its floor.
  ( cd "$RUN/viaproxy" && "$JAVA" -Xmx256m \
      -Dviaproxy.enableViaRewind=true \
      -Dviaproxy.enableViaLegacy=false \
      -Dviaproxy.enableViaAprilFools=false \
      -Dviaproxy.enableViaBedrock=false \
      -jar "$VIA_PROXY_JAR" cli \
      --bind-address "0.0.0.0:$PROXY_PORT" \
      --backend-address "127.0.0.1:$PORT" \
      --auth-method NONE ) > "$RUN/viaproxy.log" 2>&1 &
  PROXY_PID=$!
  ready=0
  for _ in $(seq 1 80); do
    if ! kill -0 "$PROXY_PID" 2>/dev/null; then
      echo "ViaProxy exited during startup:" >&2
      tail -n 10 "$RUN/viaproxy.log" >&2 || true
      exit 1
    fi
    if (exec 3<>"/dev/tcp/127.0.0.1/$PROXY_PORT") 2>/dev/null; then ready=1; break; fi
    sleep 0.25
  done
  if [ "$ready" = "1" ]; then
    echo "ViaProxy: 25566 (1.8 clients: localhost:$PROXY_PORT -> 127.0.0.1:$PORT)"
  else
    echo "ViaProxy did not open port $PROXY_PORT within 20s; see run/viaproxy.log" >&2
  fi
fi

# --- Lattice --------------------------------------------------------------------------------------
read -r mem_min mem_max <<<"${LATTICE_MEM:-128m 512m}"
cd "$ROOT"
if [ -n "$SELFTEST" ]; then
  "$JAVA" -Xms"$mem_min" -Xmx"$mem_max" -XX:MaxMetaspaceSize=160m ${LATTICE_JVM_OPTS:-} \
      -Dlattice.port="$PORT" -Dlattice.maps=maps \
      -Dlattice.selftest="$SELFTEST" -Dlattice.selftest.ticks="${LATTICE_SELFTEST_TICKS:-800}" \
      -jar "$JAR" &
else
  "$JAVA" -Xms"$mem_min" -Xmx"$mem_max" -XX:MaxMetaspaceSize=160m ${LATTICE_JVM_OPTS:-} \
      -Dlattice.port="$PORT" -Dlattice.maps=maps \
      -jar "$JAR" &
fi
SERVER_PID=$!
# wait (not a foreground child) so INT/TERM reach the traps and ViaProxy is stopped with Lattice
set +e
wait "$SERVER_PID"
STATUS=$?
set -e
SERVER_PID=""
exit "$STATUS"
