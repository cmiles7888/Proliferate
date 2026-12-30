#!/bin/bash
# End-to-end verification of a packaged native macOS Proliferate.app (Swift + WKWebView, zero Chrome/Chromium).
# Uses an isolated temporary PROLIFERATE_DATA_DIR, PROLIFERATE_DOCS_DIR, and free ports so it never touches your real decks
# or another running instance.
#
# Usage:
#   bash tools/mac/test-native-e2e.sh [path/to/Proliferate.app]
set -uo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
APP="${1:-$ROOT/dist/Proliferate.app}"
[ -d "$APP" ] || { echo "App bundle not found: $APP"; exit 2; }
APP="$(cd "$(dirname "$APP")" && pwd)/$(basename "$APP")"

WORK="$(mktemp -d)"
DATA="$WORK/data"
DOCS="$WORK/docs"
mkdir -p "$DATA" "$DOCS"

# Pick two free ephemeral ports so we never clash with an already-running Proliferate
read -r PORT WS_PORT < <(node -e '
const net = require("net");
function freePort() { return new Promise((res, rej) => { const s = net.createServer(); s.listen(0, "127.0.0.1", () => { const p = s.address().port; s.close(() => res(p)); }); s.on("error", rej); }); }
(async () => { const a = await freePort(), b = await freePort(); console.log(a, b); })();
')
BASE="http://127.0.0.1:$PORT"
HOST_BIN="$APP/Contents/MacOS/Proliferate"

fail=0
ok()  { echo "PASS $*"; }
bad() { echo "FAIL $*"; fail=1; }

cleanup() {
  curl -s -m 3 -X POST "$BASE/api/app/quit" >/dev/null 2>&1 || true
  sleep 1
  if [ -n "${HOST_PID:-}" ] && kill -0 "$HOST_PID" 2>/dev/null; then
    kill "$HOST_PID" 2>/dev/null || true
    sleep 1
    kill -9 "$HOST_PID" 2>/dev/null || true
  fi
  rm -rf "$WORK"
}
trap cleanup EXIT

echo "=== Testing native macOS app: $APP (ports $PORT / $WS_PORT)"

# 1. Pre-launch bundle checks
file -b "$HOST_BIN" | grep -q "Mach-O" \
  && ok "1. Main executable is a native Mach-O binary" \
  || bad "1. Main executable is not Mach-O: $(file -b "$HOST_BIN")"

codesign --verify --deep --strict "$APP" >/dev/null 2>&1 \
  && ok "2. Bundle signature is valid before launch" \
  || bad "2. Bundle signature failed before launch"

# 2. Launch native Swift WKWebView host directly with isolated data/docs/ports
PROLIFERATE_DATA_DIR="$DATA" \
PROLIFERATE_DOCS_DIR="$DOCS" \
PROLIFERATE_PORT="$PORT" \
PROLIFERATE_WS_PORT="$WS_PORT" \
PROLIFERATE_QUIET=1 \
  "$HOST_BIN" >/dev/null 2>&1 &
HOST_PID=$!

# Wait for HTTP server + Forge ready + WKWebView page load
READY=0
LOADED=0
for _ in $(seq 1 180); do
  if ! kill -0 "$HOST_PID" 2>/dev/null; then break; fi
  ST="$(curl -sf -m 3 "$BASE/api/status" 2>/dev/null || true)"
  if [ -n "$ST" ]; then
    echo "$ST" | grep -q '"ready": *true' && READY=1
    PL="$(echo "$ST" | sed -nE 's/.*"pageLoads": *([0-9]+).*/\1/p')"
    if [ "$READY" = 1 ] && [ "${PL:-0}" -ge 1 ]; then LOADED=1; break; fi
  fi
  sleep 1
done

[ "$READY" = 1 ] \
  && ok "3. Backend server answered and Forge finished loading cards" \
  || bad "3. Backend did not become ready (status: ${ST:-none})"

[ "$LOADED" = 1 ] \
  && ok "4. Native WKWebView loaded /app/ (pageLoads=${PL:-0})" \
  || bad "4. WKWebView did not load /app/ (pageLoads=${PL:-0})"

echo "${ST:-}" | grep -q '"os": *"mac"' \
  && echo "${ST:-}" | grep -q '"restartable": *true' \
  && ok "5. /api/status reports os=mac and restartable=true" \
  || bad "5. Unexpected /api/status payload: ${ST:-none}"

# 3. Verify launcher.log and zero Chrome/Chromium
LOG="$DATA/logs/launcher.log"
grep -q "(native WKWebView host)" "$LOG" 2>/dev/null \
  && grep -q "PROLIFERATE_READY $BASE/app/" "$LOG" 2>/dev/null \
  && ! grep -qiE "Google Chrome|Microsoft Edge|Brave Browser|Chromium" "$LOG" 2>/dev/null \
  && ok "6. launcher.log confirms native WKWebView host + PROLIFERATE_READY and zero Chrome" \
  || bad "6. Unexpected launcher.log: $(cat "$LOG" 2>/dev/null)"

if [ "$(uname -m)" = "arm64" ]; then
  grep -q "translated 0" "$LOG" 2>/dev/null \
    && ok "7. Runs natively on Apple silicon (translated 0, no Rosetta)" \
    || bad "7. Ran under Rosetta: $(grep 'launcher:' "$LOG" 2>/dev/null)"
fi

[ ! -d "$DATA/window-profile" ] \
  && ok "8. No Chromium window-profile folder created" \
  || bad "8. Unexpected window-profile directory created in $DATA"

CHROME_SPAWNED="$(ps -axo command | grep -E -- "--app=http://127\.0\.0\.1:$PORT" | grep -v grep || true)"
[ -z "$CHROME_SPAWNED" ] \
  && ok "9. Zero Chrome/Chromium --app processes spawned" \
  || bad "9. Unexpected browser process spawned: $CHROME_SPAWNED"

# 4. Real Commander game over WebSocket (start -> join -> answer opening decisions -> concede -> gameOver)
if node -e '
const PORT = +process.argv[1], WS_PORT = +process.argv[2], BASE = `http://127.0.0.1:${PORT}`;
(async () => {
  const start = await fetch(BASE + "/api/game/start", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ format: "commander", you: { name: "You", deck: { file: "example-mutant-menace.txt" } }, opponents: [{ name: "Alice", deck: { random: true } }], seed: 7 })
  }).then(r => r.json());
  if (start.ok === false) throw new Error(start.error || "start failed");
  const ws = new WebSocket(start.ws || `ws://127.0.0.1:${WS_PORT}/`);
  let welcome = false, decisions = 0, over = false;
  await new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error("game timeout")), 90_000);
    ws.onopen = () => ws.send(JSON.stringify({ type: "join", seat: 1 }));
    ws.onerror = e => { clearTimeout(t); reject(new Error("ws error")); };
    ws.onclose = () => { clearTimeout(t); resolve(); };
    ws.onmessage = ev => {
      const m = JSON.parse(ev.data);
      if (m.type === "welcome") welcome = true;
      if (m.type === "gameOver") { over = true; clearTimeout(t); ws.close(); resolve(); return; }
      if (m.type !== "decision") return;
      decisions++;
      if (decisions >= 4) { ws.send(JSON.stringify({ seq: m.seq, concede: true })); return; }
      const opts = m.options || [];
      const easy = opts.find(o => /^(keep|pass|ok|done|play|no|skip|confirm)\b/i.test(String(o.label ?? o.text ?? o.name ?? "")));
      const min = Math.max(m.min ?? 0, m.pickMin ?? 0);
      const choose = easy ? [easy.id] : (min === 0 ? [] : opts.slice(0, min).map(o => o.id));
      ws.send(JSON.stringify({ seq: m.seq, choose }));
    };
  });
  if (!welcome || decisions < 3 || !over) throw new Error(`welcome=${welcome} decisions=${decisions} over=${over}`);
  console.log(`game ok: ${decisions} decisions, clean concede -> gameOver`);
})().catch(e => { console.error(e.message || e); process.exit(1); });
' "$PORT" "$WS_PORT"; then
  ok "10. Live Commander game vs AI over WebSocket (join, decisions, concede -> gameOver)"
else
  bad "10. Live Commander game over WebSocket failed"
fi

# 5. Graceful shutdown via /api/app/quit (host + ProliferateMain + TesterServer all exit cleanly)
curl -sf -m 5 -X POST "$BASE/api/app/quit" >/dev/null 2>&1 || true
EXITED=0
for _ in $(seq 1 30); do
  if ! kill -0 "$HOST_PID" 2>/dev/null \
     && ! pgrep -f "mtgar\.bridge\.TesterServer.*--port $PORT" >/dev/null 2>&1; then
    EXITED=1; break
  fi
  sleep 1
done

[ "$EXITED" = 1 ] \
  && ok "11. /api/app/quit cleanly terminated Swift host and both Java processes (zero orphans)" \
  || bad "11. Processes still running after /api/app/quit"

# 6. Post-run bundle seal check
codesign --verify --deep --strict "$APP" >/dev/null 2>&1 \
  && ok "12. Bundle signature remains intact after running (nothing written inside .app)" \
  || bad "12. Bundle signature was broken after running"

echo
if [ "$fail" = 0 ]; then
  echo "ALL MAC NATIVE E2E TESTS PASSED"
else
  echo "SOME MAC NATIVE E2E TESTS FAILED"
fi
exit "$fail"
