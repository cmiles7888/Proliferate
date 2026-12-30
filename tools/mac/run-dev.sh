#!/bin/bash
# Dev helper for macOS: builds the native Swift WKWebView host and opens a URL (default: http://127.0.0.1:7778/app/).
# Usage:
#   tools/mac/run-dev.sh [url]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
URL="${1:-http://127.0.0.1:7778/app/}"
BIN="$ROOT/bridge/out/ProliferateMac"

bash "$ROOT/tools/mac/build-host.sh" "$BIN" --native-only
exec "$BIN" --url "$URL" --devtools
