# loom

loom is a local-first, peer-to-peer companion app that keeps your clipboard and
notifications in sync between your Android device and your Mac — without a cloud
account and without sending your data to a third-party server.

## What it does

- **Clipboard sync:** Copy text on one device, paste it on the other. Text
  clipboard changes are pushed to paired peers over an encrypted local-network
  connection, with dedupe and loop prevention so nothing bounces back.
- **Notification mirroring:** Notifications posted on your Android device are
  forwarded to your Mac and surfaced there as local notifications. Sensitive
  apps can be added to a blocklist so their notifications never leave the
  device.
- **Secure pairing:** Each installation generates a unique device identity
  (EC P-256). Peers exchange full SHA-256 certificate fingerprints out of band
  during pairing and pin them before any data connection is trusted
  (fail-closed).
- **Local only:** All communication runs over direct mutual-TLS (TLS 1.2+)
  connections between your own devices on your local network. Discovery uses
  Bonjour (macOS) / NSD (Android). Nothing is relayed through a server.

## Requirements

- **Android:** API 26+ (Android 8.0), requires granting "Notification access"
  to loom for notification mirroring.
- **macOS:** macOS 14+. The app runs as a menu bar extra. Built and tested in a
  Command Line Tools-only environment; full `.app` bundling, code signing, and
  notarization require Xcode and are manual release steps.

## Install / build

### Android

```bash
cd android
./gradlew :app:assembleDebug
```

The debug APK is output to `app/build/outputs/apk/debug/`. Install it on your
device with `adb install`. An unsigned release APK can be built with
`./gradlew :app:assembleRelease`; signing is a manual release step (no signing
credentials are checked in).

Tests and lint:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
```

### macOS

```bash
cd macos
swift build          # builds the library and the LoomUI executable
swift build --build-tests  # compiles the test target
```

The macOS test suite compiles cleanly in this environment; XCTest execution
requires a full Xcode installation (Command Line Tools only is a documented
blocker).

### Website

```bash
cd website
npm ci && npm run build
```

## Security model

- **Per-install identity:** Each device generates its own EC P-256 identity at
  first launch. The private key is stored in the platform keystore
  (Android Keystore / macOS Keychain) and is never transmitted.
- **Mutual TLS with pinned fingerprints:** Connections use mutual TLS 1.2+.
  During pairing, both peers display their full SHA-256 certificate fingerprint
  and the user confirms the match out of band. Only confirmed fingerprints are
  pinned; all other peers are rejected (fail-closed).
- **Blocklist:** Notification mirroring can be restricted per app package name
  so sensitive apps (banking, password managers, etc.) never leave the device.
- **No logging of payload content:** Clipboard text and notification bodies are
  never written to logcat/os_log; only non-sensitive metadata (message type,
  notification id) is logged.

## Privacy

loom does not collect, transmit, or store any personal data outside your own
devices. Clipboard text and notification contents travel only over the encrypted
local connection between your paired devices. There is no account, no cloud
backend, and no analytics.

## Contributing

Bug reports, feature suggestions, and pull requests are welcome on GitHub:
https://github.com/Flux3tor/loom

Please open an issue to discuss larger changes before implementing them.

## Vulnerability reporting

Please do not disclose security issues publicly. Report them privately via the
GitHub repository (or to the maintainer directly) so they can be addressed
before public disclosure.

## Release process

Release artifacts are unsigned by default (no signing credentials are checked
in):

- Android: unsigned release APK via `./gradlew :app:assembleRelease`.
- macOS: `.app` bundling, code signing, and notarization require Xcode and are
  manual steps.

Signing credentials and notarization tooling are out of scope for this
repository and must be supplied manually at release time.

## Known limitations

- No physical Android device is currently available for end-to-end testing
  (no device visible via ADB); verification is via unit tests and emulator/
  simulated peer tests only.
- Full Xcode is not available locally, so macOS `.app` bundling, code signing,
  and notarization cannot be completed locally.

---

loom — your devices, in sync.
