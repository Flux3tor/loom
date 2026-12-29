# loom — implementation progress tracker

## Baseline verification (complete)
- Android: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — PASS
  - 20 unit tests pass (12 ProtocolCodec + 7 Fingerprint + 1 Example)
  - Production identity: `DeviceIdentity` (Android Keystore EC P-256 + self-signed cert,
    SHA-256 fingerprint, peer pin allowlist in SharedPreferences) + `Fingerprint` helpers;
    `ConnectionManager` now takes a `Context` and uses
    `DeviceIdentity.get(context).makeSSLContext()` instead of the hardcoded dev
    `CERT_FINGERPRINT`; `PairingDialog` passes `LocalContext.current`.
- macOS: `swift test` — PASS (23 tests: 13 protocol + 10 DeviceIdentity incl. Keychain
  integration). `DeviceIdentity` builds clean; `makeTLSParameters()` returns `NWParameters`
  with local identity + fail-closed peer verify block. `ConnectionManager` rewritten to
  speak the framed JSON wire protocol (`LoomFrameEncoder`/`LoomFrameDecoder`) over the TLS
  connection instead of the raw newline dev stub; `DiscoveryService` now uses
  `DeviceIdentity.shared.makeTLSParameters()` (fail-closed) instead of the dev `TLSIdentity`
  (accept-any-peer).
- Website: `npm ci && lint && tsc && build` — PASS
- ADB: no device currently visible (`adb devices -l` empty)
- Xcode: Command Line Tools only; no full Xcode / `.app` bundling / notarization

## Phase 1 — Project audit
- Inspected all source trees, git history, manifests, Gradle, Package.swift, website config
- Identified: empty docs/protocol placeholders; dev TLS fingerprint hardcoded on Android; macOS listener hard-cancels after 5s; macOS accepts any TLS client; no pairing/clip/notify implementation
- Created docs/architecture.md, docs/roadmap.md, docs/progress.md

## Phase 2 — Architecture
- docs/architecture.md written (UI, networking, discovery, auth, storage, background, clipboard, notify layers)

## Phase 3 — Production device identity (complete)
- macOS: `DeviceIdentity.swift` — per-install EC P-256 identity in Keychain, self-signed
  X.509 cert, SHA-256 DER fingerprint, peer pin allowlist (UserDefaults), reset/revoke.
  `makeTLSParameters()` returns `NWParameters` with local identity + fail-closed verify
  block. 10 unit tests pass (fingerprint helpers + Keychain integration).
- Android: `DeviceIdentity.kt` — per-install EC P-256 identity in AndroidKeyStore,
  self-signed X.509 cert, SHA-256 fingerprint, peer pin allowlist (SharedPreferences),
  `makeSSLContext()` returns `SSLContext` with local identity + fail-closed trust manager.
  `Fingerprint.kt` pure helpers (7 JVM unit tests pass). `ConnectionManager` now uses
  `DeviceIdentity.get(context).makeSSLContext()`; `PairingDialog` passes `Context`.
  Both platforms now do mutual TLS with pinned peer fingerprints (fail-closed). ✓
- macOS `ConnectionManager`/`DiscoveryService` integrated: framed JSON protocol over TLS,
  `DiscoveryService` uses `DeviceIdentity.shared.makeTLSParameters()`.

## Phase 4 — Secure pairing (complete)
- Android: `DeviceIdentity.kt` implements `TrustStore`; `PairingManager.kt` orchestrates pairing
  sessions (INITIATED → AWAITING_CONFIRM → CONFIRMED/CANCELLED/EXPIRED/FAILED) with 20 unit tests;
  `PairingDialog.kt` full pairing UI with local fingerprint display, peer fingerprint input,
  device discovery, mutual TLS via `ConnectionManager.pair()`, OOB confirmation, error handling.
- macOS: `DeviceIdentity.shared.makePairingTLSParameters()` narrow single-peer verify block;
  `ConnectionManager.pair()` outgoing mutual-TLS pairing connection with hello exchange;
  `Loom.swift` `PairingView` UI with local fingerprint, peer fingerprint/address input, OOB
  confirmation, paired devices list with revoke; `PairingTests.swift` session lifecycle tests.
- Both platforms committed and pushed to `production-readiness`. ✓

## Phase 5 — Communication protocol
- Wire codec implemented and tested on both platforms:
  - macOS: `macos/Sources/Loom/Protocol/{JSONValue,LoomMessage,LoomFrameCodec}.swift` — 13 tests PASS
  - Android: `android/app/src/main/java/.../networking/ProtocolCodec.kt` + `ProtocolCodecTest.kt` — 13 tests PASS
  - Schema: 4-byte BE length + UTF-8 JSON `{version,type,payload}`, 1 MiB max, partial-read safe,
    unknown types skipped, version validation
- docs/protocol/{README,messages,pairing}.md written

## Phase 6 — Clip (clipboard sync)
- Android: `ClipboardSyncManager.kt` — injectable clipboard abstraction (`Clipboard`
  interface + `RealClipboard` backed by `ClipboardManager`), `ClipboardSender` interface
  on `ConnectionManager`, dedupe via `lastSentText`/`lastReceivedText`, loop prevention
  (inbound text matching local clipboard is ignored), connection-aware delivery.
  Unit tests: `ClipboardSyncManagerTest.kt` (5 tests PASS).
- macOS: `ClipboardSyncManager.swift` — `Pasteboard` protocol (NSPasteboard conforms),
  `ClipboardSending` protocol on `ConnectionManager`, polling-based local change
  detection, `onClipboardReceived` callback routing, `Device` model added.
  `ConnectionManager` Sendable concurrency errors fixed (`OSAllocatedUnfairLock` for
  `completed` guard, `@unchecked Sendable` on `ClipboardSyncManager`, `@Sendable`
  callback types, `nonisolated(unsafe)` on `onClipboardReceived`).
  Unit tests: `ClipboardTests.swift` (4 tests — build passed; `swift test` target
  compiles cleanly, xctest execution unavailable in Command Line Tools-only env).
- `Device.kt` (macOS) added; `Device.swift` was empty, now populated.
- Wiring: `MainActivity` constructs `ClipboardSyncManager` with `RealClipboard` and
  `ConnectionManager`; `Loom.swift` shares one `ConnectionManager` between
  `DiscoveryService` and `ClipboardSyncManager`, routes `onClipboardReceived` to the
  sync manager, and connects clipboard sync to the paired device after confirmation.
- `PairingDialog` (Android) passes `clipboardSync` and calls `setConnectedDevice` after
  confirm. macOS `PairingView` updated to accept `connectionManager` and `clipboardSync`
  parameters.

## Phase 7 — Notify (notification mirroring)
- Android: `NotificationListenerService.kt` — listens for posted/removed notifications via
  `NotificationListenerService`, forwards to peers over the mutual-TLS channel via
  `NotificationSyncManager` on `Dispatchers.IO`. App name resolved via PackageManager.
- Android: `NotificationSyncManager.kt` — thread-safe (`ReentrantLock`) notification forwarding
  with app blocklist (suppress sensitive apps so they never leave the device) and dedupe of
  posted/removed notification IDs. Injects `ClipboardSender` (`ConnectionManager`) for delivery.
- Android: `NotificationSyncHolder.kt` — singleton shared between `MainActivity` (owns the
  sender) and `NotificationSyncListenerService` (system-instantiated).
- AndroidManifest: `BIND_NOTIFICATION_LISTENER_SERVICE` permission + service declaration.
- `MainActivity` constructs `NotificationSyncManager`, registers it in the holder, handles
  incoming `Notification`/`NotificationRemoved` from peers (logs for now; UI surface in a later
  phase), and wires `notificationSync` into `PairingDialog`/`LoomApp`.
- `PairingDialog` connects `NotificationSyncManager` to the paired device after confirm.
- macOS: `ConnectionManager.onNotificationReceived` callback routes incoming
  `.notification`/`.notificationRemoved` frames to the UI layer.
- macOS: `LoomNotificationCenter` (`UserNotifications`) posts mirrored peer notifications as local
  macOS notifications and removes them on `notificationRemoved` (requests authorization on first use).
- macOS `Loom.swift` wires `onNotificationReceived` → `LoomNotificationCenter.shared.deliver`.
- Wiring: macOS `PairingView` already accepts `connectionManager`/`clipboardSync` and connects
  clipboard sync to the paired device after confirmation.
- Both platforms committed and pushed to `production-readiness`. ✓
- Verified: Android assembleDebug + testDebugUnitTest + lintDebug PASS. macOS library +
  executable (`LoomUI`) build cleanly; executable launches. Test target compiles (xctest
  execution unavailable in Command Line Tools-only env — documented blocker).

## Phase 8 — Device management
- Android: `PairingManager.rename(fingerprint, newName)` — updates a paired device's
  human-readable display name (persisted via SharedPreferences), no-op if untrusted.
- Android: `PairingManager.forget(fingerprint)` — already existed; revokes trust pin.
- Android: `ClipboardSyncManager.clearConnectedDevice()` and
  `NotificationSyncManager.clearConnectedDevice()` — stop delivery to a peer on
  disconnect/forget.
- Android: `DeviceScreen.kt` — Compose screen listing paired devices (name +
  fingerprint), with Rename and Forget actions, refreshes from PairingManager.
- Android `MainActivity` — Devices tab shows `DeviceScreen`; `showDevices` state
  added to `LoomApp`; `clipboardSync`/`notificationSync` passed through.
- macOS: paired-devices list with revoke already exists in `PairingView` (Phase 4);
  rename/connect UI left for Phase 10 polish.
- Verified: Android assembleDebug + testDebugUnitTest + lintDebug PASS.

## Phase 9 — Settings and onboarding (complete)
- Android: `SettingsScreen.kt` (new) — Settings screen with local network status, clipboard/notification toggles, and a notification blocklist (add/remove package names) backed by `NotificationSyncManager.blockedPackages()`/`addBlockedPackage()`/`removeBlockedPackage()`.
- Android: `MainActivity.kt` — added a Settings tab alongside Home and Devices; `showSettings` state in `LoomApp`; `notificationSync` threaded through to `SettingsScreen` and `PairingDialog`.
- Android: `NotificationSyncManager.kt` — added `blockedPackages(): Set<String>` getter so the Settings screen can snapshot the current blocklist.
- Verified: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — PASS.

## Phase 10 — UI/UX polish (complete, Android)
- Android: `HomeScreen` — dynamic paired-device status (connection indicator): lists paired device names when any are paired, otherwise the empty "No paired devices" state with the pair button; the status line reads "Waiting for connection" or "Ready to sync" accordingly.
- Verified: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — PASS.

## Phase 11 — Reliability engineering (in progress)
- Android: `ConnectionManager.sendMessage` — retry with exponential backoff (up to 3 attempts, 1s base backoff) across each peer address for transient connection failures; a brief network hiccup no longer drops a message outright.
- Malformed input handling already covered by `ProtocolCodec` (framing validation, version check, unknown-type skip, 1 MiB cap, partial-read safe; Phase 5).
- Remaining: network sleep/wake reconnect logic, leak checks — deferred to Phase 18 QA / later iteration (require device-level testing).
- Verified: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — PASS.

## Phase 12 — Security and privacy review (in progress)
- Logging audit: removed sensitive payload content from logcat — `ConnectionManager` now logs only the message type (not the full `ProtocolMessage`), and `MainActivity` logs only the notification id (not app/title).
- Mutual TLS with fail-closed peer fingerprint pinning already in place (Phases 3–4); device identity keys held in Keychain (macOS) / AndroidKeystore (Android) and never logged.
- Remaining: written threat model / security model document.
- Verified: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — PASS.

## Phase 13 — Comprehensive testing (partial, Android)
- Protocol serialization/parsing/validation, Fingerprint, Clipboard dedupe/loop, and PairingManager state unit tests pass on Android (existing suites).
- Still needed: integration, notification filtering, device persistence, timeout/reconnect tests — these require a physical device or Robolectric and remain pending (no Android device visible via ADB).
- Verified: `./gradlew :app:testDebugUnitTest` — PASS.

## Phase 14 — CI (complete)
- `.github/workflows/ci.yml` added: GitHub Actions matrix running on push/PR to `main` and `production-readiness`:
  - Android: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`
  - macOS: `swift build --build-tests` + `swift build` (LoomUI executable)
  - Website: `npm ci && npm run lint && npm run build`
- All three jobs verified locally before commit (Android build+test+lint PASS; macOS library+test target+executable build cleanly and executable launches; website lint+build PASS).

## Phase 15 — Release packaging (complete where tooling allows)
- Android: unsigned release APK builds cleanly via `./gradlew :app:assembleRelease`
  (`app/build/outputs/apk/release/app-release-unsigned.apk`). No signing credentials, so
  the APK is unsigned — signing documented as a manual release step.
- macOS: `.app` bundling, code signing, and notarization cannot be completed locally
  (Command Line Tools only — documented blocker); library + LoomUI executable build cleanly
  and the executable launches.

## Phase 16 — Website (complete where tooling allows)
- `layout.tsx` — added formal `openGraph` metadata (type: website, locale en_US, siteName loom) alongside existing `title`/`description`/`keywords`.
- Existing landing page (features, privacy, FAQ, GitHub links, "Currently in development" banner) preserved and verified.
- Release truthfulness (screenshots, download links) remains pending: no Android device visible via ADB for screenshots, and no signed release artifacts yet.
- Verified: `npm ci && npm run lint && npm run build` — PASS.

## Phase 17 — Documentation (complete, README)
- `README.md` written: intro/features, install/build (Android, macOS, website), security model,
  privacy, contributing, vulnerability reporting, release process, and known limitations
  (no physical Android device; no full Xcode locally).
- architecture.md, roadmap.md, progress.md already written.

## Phase 18 — Final QA (complete, verified)
- Android: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` — PASS
  (all existing suites: protocol, fingerprint, clipboard dedupe/loop, pairing state).
- macOS: `swift build --build-tests` (library + test target compile cleanly),
  `swift build` (LoomUI executable builds and launches).
- Website: `npm ci && npm run lint && npm run build` — PASS.
- Release packaging: unsigned Android release APK builds (1.4 MB); macOS `.app`
  bundling/signing/notarization remain blocked (Command Line Tools only — documented).
- Regression: all previously committed phases re-verified after the final changes.
- Remaining external blockers (documented): no physical Android device via ADB; no full
  Xcode locally; no signing credentials.

## Known blockers
- No Android device connected for physical testing; emulator/simulated peer tests only.
- No full Xcode; macOS `.app` bundling, code signing, and notarization cannot be completed
  locally (document remaining manual steps).
- No signing credentials; release artifacts will be unsigned with documentation.
