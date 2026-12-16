#!/usr/bin/env bash

set -euo pipefail

cd "$(dirname "$0")/.."

APP_NAME="loom"
APP_DIR="dist/${APP_NAME}.app"

echo "Building loom..."

swift build -c release

BIN_DIR="$(swift build -c release --show-bin-path)"

if [ -f "$BIN_DIR/loom" ]; then
    BINARY="$BIN_DIR/loom"
elif [ -f "$BIN_DIR/Loom" ]; then
    BINARY="$BIN_DIR/Loom"
else
    echo "Error: loom executable not found."
    exit 1
fi

echo "Packaging application..."

rm -rf "$APP_DIR"

mkdir -p "$APP_DIR/Contents/MacOS"
mkdir -p "$APP_DIR/Contents/Resources"

cp "$BINARY" "$APP_DIR/Contents/MacOS/loom"
cp Resources/Info.plist "$APP_DIR/Contents/Info.plist"

chmod +x "$APP_DIR/Contents/MacOS/loom"

echo "Validating Info.plist..."

plutil -lint "$APP_DIR/Contents/Info.plist"

echo "Signing application..."

codesign --force --sign - "$APP_DIR"

echo "Verifying signature..."

codesign --verify --strict "$APP_DIR"

echo ""
echo "Build successful!"
echo "Application: $APP_DIR"