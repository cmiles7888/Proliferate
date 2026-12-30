#!/bin/bash
# Unit, packaging-metadata, and binary-hygiene tests for Proliferate's native macOS Swift WKWebView host.
# Runs locally on any Mac with Command Line Tools (no Forge build required, zero Chrome/Chromium).
# Usage: bash tools/mac/test-host.sh
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

fail=0
ok()  { echo "PASS $*"; }
bad() { echo "FAIL $*"; fail=1; }

# Locate swiftc, otool, SDK
if command -v xcrun >/dev/null 2>&1 && xcrun --find swiftc >/dev/null 2>&1; then
  SWIFTC="$(xcrun --find swiftc)"
  OTOOL="$(xcrun --find otool)"
  SDK="$(xcrun --show-sdk-path --sdk macosx)"
else
  SWIFTC="/Library/Developer/CommandLineTools/usr/bin/swiftc"
  OTOOL="/Library/Developer/CommandLineTools/usr/bin/otool"
  SDK="/Library/Developer/CommandLineTools/SDKs/MacOSX.sdk"
fi
MOD_CACHE="/tmp/proliferate-swift-module-cache"
mkdir -p "$MOD_CACHE"
export CLANG_MODULE_CACHE_PATH="$MOD_CACHE"

echo "=== 1. Swift unit tests (LaunchConfig.swift)"
"$SWIFTC" -swift-version 5 -sdk "$SDK" -module-cache-path "$MOD_CACHE" \
  "$HERE/app/LaunchConfig.swift" "$HERE/test-host.swift" -o "$TMP/test-host"
"$TMP/test-host" || fail=1

echo
echo "=== 2. Info.plist and shell/JS syntax checks"
plutil -lint "$HERE/Info.plist" >/dev/null && ok "Info.plist lints cleanly" || bad "Info.plist lint failed"
[ "$(plutil -extract NSAppTransportSecurity.NSAllowsLocalNetworking raw -o - "$HERE/Info.plist" 2>/dev/null)" = "true" ] \
  && ok "Info.plist sets NSAllowsLocalNetworking=true" || bad "Info.plist missing NSAllowsLocalNetworking"
[ "$(plutil -extract CFBundleURLTypes.0.CFBundleURLSchemes.0 raw -o - "$HERE/Info.plist" 2>/dev/null)" = "proliferate" ] \
  && ok "Info.plist registers proliferate:// URL scheme" || bad "Info.plist missing proliferate:// URL scheme"
[ "$(plutil -extract NSHighResolutionCapable raw -o - "$HERE/Info.plist" 2>/dev/null)" = "true" ] \
  && ok "Info.plist enables Retina (NSHighResolutionCapable)" || bad "Info.plist missing NSHighResolutionCapable"
bash -n "$HERE/build-host.sh" "$HERE/run-dev.sh" "$ROOT/tools/package-mac.sh" "$HERE/smoke.sh" \
  && ok "macOS shell scripts pass bash -n" || bad "bash -n failed"

echo
echo "=== 3. Universal Mach-O binary build, signature, and zero-Chromium linkage check"
BIN="$TMP/Proliferate"
bash "$HERE/build-host.sh" "$BIN"
FILE_OUT="$(file -b "$BIN")"
echo "$FILE_OUT" | grep -q "arm64" && echo "$FILE_OUT" | grep -q "x86_64" \
  && ok "Universal Mach-O binary contains both arm64 and x86_64 slices" \
  || bad "Binary is not universal arm64 + x86_64: $FILE_OUT"

codesign --force --sign - "$BIN" >/dev/null 2>&1 \
  && codesign --verify --strict "$BIN" >/dev/null 2>&1 \
  && ok "Ad-hoc codesign verifies cleanly" || bad "codesign verify failed"

LINKED="$("$OTOOL" -L "$BIN")"
echo "$LINKED" | grep -q "/System/Library/Frameworks/WebKit.framework" \
  && echo "$LINKED" | grep -q "/System/Library/Frameworks/AppKit.framework" \
  && ok "Links Apple WebKit + AppKit system frameworks" \
  || bad "Missing expected WebKit/AppKit linkage"

NON_SYSTEM="$(echo "$LINKED" | grep -E '^\s+/' | awk '{print $1}' | grep -vE '^(/System/Library/Frameworks/|/usr/lib/)' || true)"
if [ -z "$NON_SYSTEM" ]; then
  ok "Zero third-party / Chromium / Electron libraries linked"
else
  bad "Unexpected non-system libraries linked: $NON_SYSTEM"
fi

echo
echo "=== 4. Java launcher compilation checks"
javac -d "$TMP/j1" -encoding UTF-8 "$ROOT/bridge/Launcher.java" \
  && ok "bridge/Launcher.java compiles cleanly" || bad "Launcher.java failed to compile"
javac -d "$TMP/j2" -encoding UTF-8 \
  "$ROOT/bridge/src/mtgar/bridge/ProliferateMain.java" \
  "$ROOT/bridge/src/mtgar/bridge/ArgsEnv.java" \
  "$ROOT/bridge/src/mtgar/bridge/IoCompat.java" \
  "$ROOT/bridge/src/mtgar/bridge/JoinLink.java" \
  "$ROOT/bridge/src/mtgar/bridge/Release.java" \
  "$ROOT/bridge/src/mtgar/bridge/StartTrouble.java" \
  "$ROOT/bridge/src/mtgar/bridge/Updater.java" \
  && ok "ProliferateMain.java (+ JDK-only deps) compiles cleanly" || bad "ProliferateMain.java failed to compile"

echo
if [ "$fail" = 0 ]; then
  echo "ALL MAC NATIVE HOST TESTS PASSED"
else
  echo "SOME MAC NATIVE HOST TESTS FAILED"
fi
exit "$fail"
