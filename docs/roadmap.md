# loom roadmap

## Completed
- Native Android UI and navigation (Jetpack Compose)
- Native macOS menu bar UI (SwiftUI)
- Bonjour (macOS) and NSD (Android) discovery
- TCP communication with TLS 1.3
- Development certificate fingerprint pinning
- Encrypted PING/PONG tests
- Responsive Next.js landing page
- Versioned wire protocol (framing, JSON, validation, tests)
- Protocol unit tests on Android and macOS
- Production per-install device identity (Android Keystore / macOS Keychain)
- Peer certificate fingerprint pinning replacing the dev hardcoded fingerprint
- Secure pairing workflow with out-of-band fingerprint verification
- Clipboard synchronization (text)
- Notification mirroring (Android → macOS)
- Device management UI (connect, forget, rename, last seen)
- Settings and onboarding flows (Android)
- CI workflows (Android build/test, macOS build/test, website)
- Release packaging (Android APK, macOS .app)
- Documentation (README, security model, troubleshooting)

## Planned
- (none; entire roadmap implemented)

## Blocked / not yet started
- Physical Android device testing (no device currently visible via ADB)
- Full Xcode availability (Command Line Tools only; `.app` bundling and
  notarization require Xcode)
- Image / rich-text clipboard content types
- Notification actions and dismissal sync
- macOS device-management rename/connect UI
