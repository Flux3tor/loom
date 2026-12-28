# loom architecture

loom is a local-first clipboard sync and notification mirroring application for
Android and macOS. Each platform has a native UI and networking stack sharing a
versioned wire protocol.

## Layers

### UI and navigation
- **Android:** Jetpack Compose, Material3, single activity. Navigation between
  device list, pairing, clipboard, notifications, and settings.
- **macOS:** SwiftUI menu bar extra with popover views for pairing, device
  management, and settings.

### Networking
- Direct TCP over local network, upgraded to mutual TLS 1.2+.
- Android: `SSLSocket` with Android Keystore identity and pinned peer
  fingerprints.
- macOS: `NWConnection` / `NWListener` with `NWProtocolTLS` and Keychain
  identity.

### Device discovery
- **macOS:** Bonjour (`_loom._tcp`) via `NWListener` service advertisement and
  `NetServiceBrowser` browsing.
- **Android:** Network Service Discovery (NSD) for `_loom._tcp`.

### Authentication
- Every installation generates a unique device identity at first launch.
- Private keys live in Android Keystore / macOS Keychain.
- Peers exchange full SHA-256 certificate fingerprints out of band during
  pairing and pin them before trusting any connection.

### Data storage
- Android: encrypted `DataStore` / `SharedPreferences` for settings and pinned
  peer fingerprints.
- macOS: `UserDefaults` for preferences, Keychain for keys and pinned pins.

### Background services
- Android: foreground service for clipboard monitoring and notification
  listening while the app is backgrounded.
- macOS: app lifecycle maintained via menu bar; listener runs continuously.

### Clipboard integration
- Android: `ClipboardManager` primary clip change listener.
- macOS: `NSPasteboard` change counting polling loop.

### Notification integration
- Android: `NotificationListenerService` for incoming notifications.
- macOS: `UNUserNotificationCenter` for local presentation.

## Protocol

Versioned framed JSON over TLS (protocol version 1). See `protocol/`.
