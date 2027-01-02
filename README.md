<div align="center">

# loom.

Your devices, in sync.

Connect your Android and Mac. Share your clipboard and mirror notifications without a cloud account.

[Website](https://getloom.xyz) · [Downloads](https://github.com/Flux3tor/loom/releases) · [Report an issue](https://github.com/Flux3tor/loom/issues)

</div>

## Features

- **clip.** — Copy and paste text between your Android and Mac. Use **Send to Mac** from Android's text-selection menu when automatic clipboard access is restricted.
- **notify.** — See Android notifications on your Mac. Choose which apps to exclude using the notification blocklist.
- Discover devices on the same local network, approve pairing requests, and reconnect previously trusted devices.
- Optional clipboard history, separate feature toggles, and a native monochrome interface.

## Get loom

| Platform | Requirements | Installation |
| --- | --- | --- |
| Android | Android 8.0+ (API 26) | [Release APK](https://github.com/Flux3tor/loom/releases) |
| macOS | macOS 14+ | [Apple Silicon testing preview](https://github.com/Flux3tor/loom/releases) or [build from source](#macos) |

The v1 Mac preview is ad-hoc signed, not notarized. macOS may block downloaded copies. For local testing, build from source. A Developer ID-signed and notarized installer is not yet available.

Install the Android APK from the release page, open loom on both devices, and approve the pairing request on the same trusted Wi-Fi network. Grant Android notification access to enable notify. If you previously installed a debug build, Android may reject an update signed with a different key; uninstalling that build removes its local data and pairing identity.

## Limitations

- Android restricts reading clipboard contents from other apps while loom is in the background. Use the explicit Send to Mac action or bring loom into focus.
- Notification mirroring is Android → Mac, not Mac → Android.
- Android notification access, background operation, and local network discovery depend on OS and manufacturer settings.
- The Mac preview targets Apple Silicon; source builds target the build machine.

## Security and privacy

loom is designed around direct local-network TLS connections with a per-installation identity stored in Android Keystore or macOS Keychain. Discovery uses Bonjour / Android NSD. There is no loom account or cloud relay.

Pairing uses explicit approval and **trust on first use** (TOFU). Device names are not independent proof of identity; initial pairing is not protected against an active man-in-the-middle. Pair on a trusted network and confirm only a device you control. Subsequent connections verify pinned certificate fingerprints.

The native apps use device names, network discovery information and pairing state to maintain connections. When enabled, clipboard text and Android notification information (including app, title and text) are shared with approved connected devices. Android uses installed-app information for the notification blocklist. Settings and optional clipboard history are stored locally. Receiving operating systems may retain clipboard contents or notifications independently.

You can disable sync, revoke notification access, block apps, clear or disable clipboard history, and forget paired devices. Android backup and device-transfer exclusions are configured for app data; system and manufacturer behavior can vary. Uninstalling or clearing local history does not erase information already received by another device.

Do not share diagnostic logs containing private clipboard text, notification content, credentials or device identities. This privacy explanation covers the native apps, not GitHub or other distribution services.

## Build from source

### Android

Requires the Android SDK, the project's Gradle-compatible JDK and ADB for device testing.

```bash
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### macOS

Requires macOS and a Swift toolchain compatible with `macos/Package.swift`.

```bash
cd macos
swift test --no-parallel
bash scripts/build.sh
open dist/loom.app
```

### Website

```bash
cd website
npm ci
npm run dev
```

Run `npm run lint && npm run build` before deploying changes.

## Maintainer releases

Release keys and notarization credentials must never be committed or included in release archives. Keep a secure offline backup of the Android release key; it is needed for updates.

Create the Android key only once, if no release keystore exists:

```bash
umask 077
mkdir -p ~/.config/loom
test ! -e ~/.config/loom/loom-release.p12 &&
keytool -genkeypair -storetype PKCS12 \
  -keystore ~/.config/loom/loom-release.p12 \
  -alias loom -keyalg RSA -keysize 3072 -validity 10000 \
  -dname "CN=loom"
```

Build a signed Android APK and a local-testing Mac archive:

```bash
(cd android && bash scripts/release.sh)
(cd macos && bash scripts/release.sh --preview)
```

Artifacts and SHA-256 checksums are written to `~/loom-releases/v1/` by default. Verify and test the exact artifacts before publishing. Bump Android versionCode and macOS bundle build versions on subsequent releases.

For a notarized macOS installer, an eligible publisher must have Apple Developer Program membership, a Developer ID Application identity and a configured notarytool Keychain profile. With those in place:

```bash
cd macos
security find-identity -v -p codesigning
xcrun notarytool store-credentials loom-notary
LOOM_SIGNING_IDENTITY='Developer ID Application: YOUR NAME (TEAMID)' \
LOOM_NOTARY_PROFILE=loom-notary bash scripts/release.sh --notarized
```

Check pairing approval/rejection, reconnect, forgetting, both clipboard directions, the explicit selection action, notification access/blocklist and disabled feature behavior on real devices. Verify that unknown or revoked peers cannot receive data. Confirm checksum integrity and signing before attaching release files.

## Contributing

Issues and pull requests are welcome. For protocol details, see [protocol/](protocol/). Report security issues privately to the maintainer rather than opening a public issue with sensitive details.

## License

[MIT](LICENSE)
