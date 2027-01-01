#!/usr/bin/env bash
# Proliferate as a server on Ubuntu/Linux: set up tables and play from any browser. See docs/UBUNTU-SERVER.md.
#   ./server.sh            start (the first start downloads Java and builds the rules engine: 5 to 20 minutes)
#   ./server.sh setup      only that first part; after an update: builds the engine again if it changed
#   ./server.sh install    start it with the computer, as a systemd user service
#   ./server.sh pin        show the setup PIN; with a new one behind it: change it; "on": turn it on again after Settings turned it off
# Settings (environment): PORT (7790), HOST (0.0.0.0), PROLIFERATE_DATA_DIR (~/.proliferate),
#   PROLIFERATE_PIN (4+ characters, or "none"), PROLIFERATE_TRUST_PROXY=true (only behind your own reverse proxy),
#   PROLIFERATE_RELAY (off; "on" = links for friends anywhere, through Proliferate's relay; or the wss:// address of another one)
set -euo pipefail
cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")"
PORT="${PORT:-7790}"; HOST="${HOST:-0.0.0.0}"
DATA="${PROLIFERATE_DATA_DIR:-$HOME/.proliferate}"
RELAY="${PROLIFERATE_RELAY:-off}"
case "$RELAY" in on|off|ws://*|wss://*) ;; *) echo "PROLIFERATE_RELAY is on, off or an address that starts with wss://" >&2; exit 1 ;; esac

java_home() {   # a JDK 17 or newer: the project's own copy in tools/, else the system's
  local d
  for d in tools/jdk-*/; do [ -x "${d}bin/javac" ] && { (cd "$d" && pwd); return; }; done
  if command -v javac >/dev/null && [ "$(javac -version 2>&1 | sed -E 's/^javac ([0-9]+).*/\1/')" -ge 17 ]; then
    dirname "$(dirname "$(readlink -f "$(command -v javac)")")"; return
  fi
  return 1
}

get_java() {   # Eclipse Temurin 17 into tools/ (git-ignored, no sudo), checked against its published SHA-256
  local arch tmp name base
  case "$(uname -m)" in x86_64) arch=x64;; aarch64) arch=aarch64;; *) echo "No Java download for $(uname -m): install a JDK 17 yourself." >&2; exit 1;; esac
  echo "Downloading Java 17 (Eclipse Temurin) into tools/ ..."
  tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
  base="https://api.adoptium.net/v3"
  name="$(curl -fsSL "$base/info/release_names?architecture=$arch&image_type=jdk&os=linux&vendor=eclipse&release_type=ga&version=%5B17,18%29&page_size=1" | grep -oE 'jdk-17[^"]+' | head -1)"
  [ -n "$name" ] || { echo "Could not find a Java 17 download." >&2; exit 1; }
  curl -fsSL "$base/binary/version/${name/+/%2B}/linux/$arch/jdk/hotspot/normal/eclipse" -o "$tmp/jdk.tar.gz"
  curl -fsSL "$base/checksum/version/${name/+/%2B}/linux/$arch/jdk/hotspot/normal/eclipse" -o "$tmp/sum"
  echo "$(cut -d' ' -f1 "$tmp/sum")  $tmp/jdk.tar.gz" | sha256sum -c - >/dev/null || { echo "The Java download is damaged." >&2; exit 1; }
  tar -xzf "$tmp/jdk.tar.gz" -C tools
  rm -rf "$tmp"; trap - EXIT
}

prepare() {
  JAVA_HOME="$(java_home)" || { get_java; JAVA_HOME="$(java_home)"; }
  export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"
  if ! compgen -G "engine/forge/forge-gui-desktop/target/*-jar-with-dependencies.jar" >/dev/null || [ ! -f engine/forge/forge-run/PACKED_FROM.txt ]; then
    command -v git >/dev/null || { echo "Git is missing: sudo apt install git" >&2; exit 1; }
    java bridge/Launcher.java setup
  fi
}

case "${1:-start}" in
  start)
    prepare
    exec java bridge/Launcher.java server --web-port "$PORT" --web-host "$HOST" --web-trust-proxy "${PROLIFERATE_TRUST_PROXY:-false}" --relay "${RELAY#off}" ;;
  setup) prepare; java bridge/Launcher.java setup; echo "Ready. Start it with ./server.sh" ;;
  pin)
    if [ "${2:-}" = on ]; then
      rm -f "$DATA/web-pin-off"; echo "The PIN works again, from now on."; exit
    fi
    [ ! -e "$DATA/web-pin-off" ] || echo "Turned off in Settings: only passkeys sign in. To turn it on: ./server.sh pin on" >&2
    if [ $# -gt 1 ]; then
      [ "${#2}" -ge 4 ] || { echo "The PIN needs at least 4 characters." >&2; exit 1; }
      mkdir -p "$DATA"
      (umask 077; printf '%s\n' "$2" > "$DATA/web-pin.txt.new"); mv "$DATA/web-pin.txt.new" "$DATA/web-pin.txt"
      echo "Changed. It counts from the next start of the server, and signs out every browser that used the old one or a passkey."
    elif [ -f "$DATA/web-pin.txt" ]; then cat "$DATA/web-pin.txt"; else echo "1234 (the default)"; fi ;;
  install)
    prepare
    unit="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/proliferate.service"
    mkdir -p "$(dirname "$unit")"
    cat > "$unit" <<UNIT
[Unit]
Description=Proliferate server
After=network.target

[Service]
ExecStart="$PWD/server.sh"
Environment="PORT=$PORT" "HOST=$HOST" "PROLIFERATE_DATA_DIR=$DATA" "PROLIFERATE_TRUST_PROXY=${PROLIFERATE_TRUST_PROXY:-false}" "PROLIFERATE_RELAY=$RELAY"
Restart=on-failure
RestartSec=5
SuccessExitStatus=143
MemoryMax=6G

[Install]
WantedBy=default.target
UNIT
    systemctl --user daemon-reload
    systemctl --user enable --now proliferate.service
    echo "Running on port $PORT. Status: systemctl --user status proliferate   Log: journalctl --user -u proliferate -f"
    [ -z "${PROLIFERATE_PIN:-}" ] || echo "Note: PROLIFERATE_PIN is not written into the service; put your PIN in $DATA/web-pin.txt."
    [ "$(loginctl show-user "$USER" -p Linger --value 2>/dev/null)" = yes ] || echo "To start it before anybody logs in: sudo loginctl enable-linger $USER" ;;
  *) sed -n '2,9p' "$0"; exit 2 ;;
esac
