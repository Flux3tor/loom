#!/usr/bin/env bash
set -euo pipefail

fail() { printf 'Error: %s\n' "$*" >&2; exit 1; }
[[ "$(uname -s)" == Darwin ]] || fail "Run on macOS."
cd "$(dirname "$0")/.."
MODE="${1:---notarized}"
[[ "$MODE" == "--notarized" || "$MODE" == "--preview" ]] || fail "Usage: bash scripts/release.sh [--notarized|--preview]"

if [[ "$MODE" == "--notarized" ]]; then
    IDENTITY="${LOOM_SIGNING_IDENTITY:-}"
    PROFILE="${LOOM_NOTARY_PROFILE:-}"
    [[ "$IDENTITY" == "Developer ID Application:"* ]] || fail "Set LOOM_SIGNING_IDENTITY to your Developer ID Application identity."
    [[ -n "$PROFILE" ]] || fail "Set LOOM_NOTARY_PROFILE to a notarytool Keychain profile."
    xcrun --find notarytool >/dev/null || fail "notarytool unavailable; install/select a supported Xcode toolchain."
    xcrun --find stapler >/dev/null || fail "stapler unavailable."
fi

VERSION="$(plutil -extract CFBundleShortVersionString raw -expect string Resources/Info.plist)"
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "Invalid bundle version."
# Keep a numeric bundle version and use short public release names.
if [[ "$VERSION" =~ ^([0-9]+)\.0\.0$ ]]; then
    TAG="v${BASH_REMATCH[1]}"
else
    TAG="v$VERSION"
fi
OUT="${LOOM_RELEASE_DIR:-$HOME/loom-releases/$TAG}"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd -P)"
STAGE="$(mktemp -d "$OUT/.loom-macos.XXXXXXXX")"
trap 'rm -rf -- "$STAGE"' EXIT

swift test --no-parallel
LOOM_DIST_DIR="$STAGE/local" LOOM_SIGNING_IDENTITY=- bash scripts/build.sh
APP="$STAGE/local/loom.app"
[[ -d "$APP" ]] || fail "App bundle not found."
ARCHS="$(lipo -archs "$APP/Contents/MacOS/loom" | tr ' ' '-')"
[[ -n "$ARCHS" ]] || fail "Unable to determine architecture."
BASE="loom-macos-$TAG-$ARCHS"

if [[ "$MODE" == "--preview" ]]; then
    NAME="$BASE-unnotarized-preview.zip"
    [[ ! -e "$OUT/$NAME" && ! -e "$OUT/$NAME.sha256" ]] || fail "Preview artifact already exists."
    codesign --verify --strict --all-architectures "$APP"
    ditto -c -k --keepParent "$APP" "$STAGE/$NAME"
    printf 'Warning: ad-hoc signed, NOT notarized; intended only for controlled testing.\n'
    printf 'Gatekeeper may prevent downloaded copies from launching. Do not present this as a normal verified download.\n'
else
    NAME="$BASE.dmg"
    [[ ! -e "$OUT/$NAME" && ! -e "$OUT/$NAME.sha256" ]] || fail "Release artifact already exists; choose another staging directory or bump version."

    codesign --force --options runtime --timestamp --sign "$IDENTITY" "$APP"
    codesign --verify --strict --all-architectures "$APP"
    mkdir "$STAGE/image"
    ditto "$APP" "$STAGE/image/loom.app"
    ln -s /Applications "$STAGE/image/Applications"
    hdiutil create -volname loom -srcfolder "$STAGE/image" -format UDZO -ov "$STAGE/$NAME"
    codesign --force --timestamp --sign "$IDENTITY" "$STAGE/$NAME"
    codesign --verify --strict "$STAGE/$NAME"

    if ! xcrun notarytool submit "$STAGE/$NAME" --keychain-profile "$PROFILE" --wait --output-format json > "$STAGE/notary.json"; then
        cat "$STAGE/notary.json" >&2
        fail "Notarization command failed. No public release artifact was created."
    fi
    cat "$STAGE/notary.json"
    STATUS="$(plutil -extract status raw -expect string "$STAGE/notary.json")"
    [[ "$STATUS" == Accepted ]] || fail "Apple did not accept notarization. Inspect the submission log with notarytool log."
    xcrun stapler staple "$STAGE/$NAME"
    xcrun stapler validate "$STAGE/$NAME"
    spctl --assess --type open --context context:primary-signature -vv "$STAGE/$NAME"
fi

(cd "$STAGE" && shasum -a 256 "$NAME" > "$NAME.sha256")
mv "$STAGE/$NAME" "$STAGE/$NAME.sha256" "$OUT/"
printf '\nPackaged: %s\n' "$OUT/$NAME"
printf 'Checksum: %s\n' "$OUT/$NAME.sha256"
printf 'Test the exact packaged artifact before publishing.\n'
