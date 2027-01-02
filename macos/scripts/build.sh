#!/usr/bin/env bash

set -euo pipefail

fail() {
    printf 'Error: %s\n' "$*" >&2
    exit 1
}

[[ "$(uname -s)" == Darwin ]] || fail "The macOS bundle must be built on macOS."
cd "$(dirname "$0")/.."

APP_NAME=loom
PLIST=Resources/Info.plist
DIST_DIR="${LOOM_DIST_DIR:-$PWD/dist}"
SWIFT_ARGS=(--configuration release --scratch-path "${LOOM_SWIFT_SCRATCH_PATH:-$PWD/.build}")

plutil -lint "$PLIST"
EXECUTABLE="$(plutil -extract CFBundleExecutable raw -expect string "$PLIST")"
[[ "$EXECUTABLE" == "$APP_NAME" ]] || fail "CFBundleExecutable must match the bundle executable ($APP_NAME)."

printf 'Building %s (release configuration)...\n' "$APP_NAME"
swift build "${SWIFT_ARGS[@]}" --product LoomUI
BIN_DIR="$(swift build "${SWIFT_ARGS[@]}" --show-bin-path)"
BINARY="$BIN_DIR/LoomUI"
[[ -f "$BINARY" && -x "$BINARY" ]] || fail "SwiftPM executable not found: $BINARY"

# Stage beside the destination. A build, packaging, or signing failure leaves
# any previous output untouched.
mkdir -p -- "$DIST_DIR"
DIST_DIR="$(cd -- "$DIST_DIR" && pwd -P)"
APP_DIR="$DIST_DIR/$APP_NAME.app"
STAGE_DIR="$(mktemp -d "$DIST_DIR/.loom-package.XXXXXXXX")"
trap 'rm -rf -- "$STAGE_DIR"' EXIT
STAGED_APP="$STAGE_DIR/$APP_NAME.app"

mkdir -p "$STAGED_APP/Contents/MacOS"
install -m 755 "$BINARY" "$STAGED_APP/Contents/MacOS/$EXECUTABLE"
install -m 644 "$PLIST" "$STAGED_APP/Contents/Info.plist"
mkdir -p "$STAGED_APP/Contents/Resources"
install -m 644 Resources/loom.icns "$STAGED_APP/Contents/Resources/loom.icns"

SIGNING_IDENTITY="${LOOM_SIGNING_IDENTITY:--}"
printf 'Signing app bundle...\n'
codesign --force --sign "$SIGNING_IDENTITY" "$STAGED_APP"
codesign --verify --strict --all-architectures "$STAGED_APP"

rm -rf -- "$APP_DIR"
mv -- "$STAGED_APP" "$APP_DIR"
printf 'Verified local app bundle: %s\n' "$APP_DIR"
printf 'This build has not been notarized and is intended for local testing.\n'