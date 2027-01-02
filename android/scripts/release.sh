#!/usr/bin/env bash
set -euo pipefail

fail() { printf 'Error: %s\n' "$*" >&2; exit 1; }
cd "$(dirname "$0")/.."
[[ -x ./gradlew ]] || fail "Gradle wrapper is missing or not executable."

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
KEYSTORE="${LOOM_KEYSTORE:-$HOME/.config/loom/loom-release.p12}"
ALIAS="${LOOM_KEY_ALIAS:-loom}"
[[ -f "$KEYSTORE" ]] || fail "Release keystore not found: $KEYSTORE. See the Maintainer releases section in README.md."
[[ -t 0 ]] || fail "Run in an interactive terminal so apksigner can request the keystore password."
VERSION="$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' app/build.gradle.kts | head -1)"
[[ "$VERSION" =~ ^v[0-9]+(\.[0-9]+){0,2}$ ]] || fail "Could not determine versionName."

if [[ -n "${LOOM_BUILD_TOOLS_DIR:-}" ]]; then
    BUILD_TOOLS="$LOOM_BUILD_TOOLS_DIR"
else
    [[ -d "$SDK/build-tools" ]] || fail "Android SDK build-tools not found in $SDK."
    BUILD_TOOLS="$(python3 - "$SDK/build-tools" <<'PY'
import pathlib, re, sys
p = pathlib.Path(sys.argv[1])
candidates = [x for x in p.iterdir() if x.is_dir() and re.fullmatch(r'\d+(?:\.\d+)*', x.name) and (x/'apksigner').is_file() and (x/'zipalign').is_file()]
if candidates:
    print(max(candidates, key=lambda x: tuple(map(int, x.name.split('.')))))
PY
)"
fi
[[ -x "$BUILD_TOOLS/apksigner" && -x "$BUILD_TOOLS/zipalign" ]] || fail "Install stable Android SDK build-tools or set LOOM_BUILD_TOOLS_DIR."

OUT="${LOOM_RELEASE_DIR:-$HOME/loom-releases/$VERSION}"
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd -P)"
NAME="loom-android-$VERSION.apk"
[[ ! -e "$OUT/$NAME" && ! -e "$OUT/$NAME.sha256" ]] || fail "Release artifact already exists; choose another staging directory or bump version."
STAGE="$(mktemp -d "$OUT/.loom-android.XXXXXXXX")"
trap 'rm -rf -- "$STAGE"' EXIT

./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
UNSIGNED="app/build/outputs/apk/release/app-release-unsigned.apk"
[[ -f "$UNSIGNED" ]] || fail "Expected unsigned release APK not found: $UNSIGNED"

"$BUILD_TOOLS/zipalign" -P 16 -f 4 "$UNSIGNED" "$STAGE/aligned.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --out "$STAGE/$NAME" "$STAGE/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$STAGE/$NAME"
"$BUILD_TOOLS/zipalign" -c -P 16 4 "$STAGE/$NAME"

(cd "$STAGE" && shasum -a 256 "$NAME" > "$NAME.sha256")
mv "$STAGE/$NAME" "$STAGE/$NAME.sha256" "$OUT/"
printf '\nSigned APK: %s\n' "$OUT/$NAME"
printf 'Checksum: %s\n' "$OUT/$NAME.sha256"
printf 'Install and test the signed release APK before publishing.\n'
