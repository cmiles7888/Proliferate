#!/bin/bash
# Compiles the native macOS Swift (AppKit + WKWebView) host binary for Proliferate.
# Usage:
#   tools/mac/build-host.sh <output-path> [--native-only]
# Produces a universal (arm64 + x86_64) Mach-O binary by default, or a single-arch binary with --native-only.
# Requires Xcode or macOS Command Line Tools (swiftc + lipo). Zero Chrome/Chromium dependencies.
set -euo pipefail

OUT="${1:?Usage: build-host.sh <output-path> [--native-only]}"
NATIVE_ONLY=0
if [ "${2:-}" = "--native-only" ]; then NATIVE_ONLY=1; fi

HERE="$(cd "$(dirname "$0")" && pwd)"
SRC_DIR="$HERE/app"
SOURCES=(
  "$SRC_DIR/LaunchConfig.swift"
  "$SRC_DIR/main.swift"
  "$SRC_DIR/BackendProcess.swift"
  "$SRC_DIR/SplashView.swift"
  "$SRC_DIR/WebWindowController.swift"
  "$SRC_DIR/AppDelegate.swift"
)

# Find swiftc, lipo, and macOS SDK even if xcode-select is unavailable or restricted
SWIFTC=""
LIPO=""
SDK=""
if command -v xcrun >/dev/null 2>&1 && xcrun --find swiftc >/dev/null 2>&1; then
  SWIFTC="$(xcrun --find swiftc)"
  LIPO="$(xcrun --find lipo)"
  SDK="$(xcrun --show-sdk-path --sdk macosx)"
elif [ -x "/Library/Developer/CommandLineTools/usr/bin/swiftc" ]; then
  SWIFTC="/Library/Developer/CommandLineTools/usr/bin/swiftc"
  LIPO="/Library/Developer/CommandLineTools/usr/bin/lipo"
  SDK="/Library/Developer/CommandLineTools/SDKs/MacOSX.sdk"
elif [ -x "/Applications/Xcode.app/Contents/Developer/Toolchains/XcodeDefault.xctoolchain/usr/bin/swiftc" ]; then
  SWIFTC="/Applications/Xcode.app/Contents/Developer/Toolchains/XcodeDefault.xctoolchain/usr/bin/swiftc"
  LIPO="/Applications/Xcode.app/Contents/Developer/Toolchains/XcodeDefault.xctoolchain/usr/bin/lipo"
  SDK="/Applications/Xcode.app/Contents/Developer/Platforms/MacOSX.platform/Developer/SDKs/MacOSX.sdk"
else
  echo "Error: swiftc not found. Install Xcode Command Line Tools (xcode-select --install)." >&2
  exit 1
fi

mkdir -p "$(dirname "$OUT")"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
MOD_CACHE="/tmp/proliferate-swift-module-cache"
mkdir -p "$MOD_CACHE"
export CLANG_MODULE_CACHE_PATH="$MOD_CACHE"

COMMON_FLAGS=(
  -O
  -swift-version 5
  -sdk "$SDK"
  -module-cache-path "$MOD_CACHE"
  -framework AppKit
  -framework WebKit
  -framework UserNotifications
)

if [ "$NATIVE_ONLY" = "1" ]; then
  HOST_ARCH="$(uname -m)"
  "$SWIFTC" "${COMMON_FLAGS[@]}" -target "${HOST_ARCH}-apple-macosx11.0" "${SOURCES[@]}" -o "$OUT"
else
  "$SWIFTC" "${COMMON_FLAGS[@]}" -target "arm64-apple-macosx11.0" "${SOURCES[@]}" -o "$TMP/Proliferate-arm64"
  "$SWIFTC" "${COMMON_FLAGS[@]}" -target "x86_64-apple-macosx11.0" "${SOURCES[@]}" -o "$TMP/Proliferate-x86_64"
  "$LIPO" -create "$TMP/Proliferate-arm64" "$TMP/Proliferate-x86_64" -output "$OUT"
fi

chmod 755 "$OUT"
file "$OUT"
