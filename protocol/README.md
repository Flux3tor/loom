# loom wire protocol

loom uses a versioned, framed, JSON-over-TLS application protocol between
paired Android and macOS devices. The protocol is local-first: every message
travels over a direct encrypted connection, never through a cloud relay.

## Transport

- **Framing:** 4-byte big-endian UInt32 body length followed by the UTF-8 JSON
  body. Maximum frame size is 1 MiB.
- **Serialization:** JSON objects only. No binary blobs are embedded in frames.
- **Version:** every frame carries an integer `version` field; the current
  protocol version is `1`. Receivers reject frames with unsupported versions.
- **Resilience:** partial reads are buffered; multiple complete frames may be
  coalesced in a single read. Unknown message types are skipped rather than
  fatal. Malformed frames terminate the connection.

## Message types

| Type | Direction | Purpose |
|------|-----------|---------|
| `hello` | both | Handshake: device name and capability list |
| `ping` / `pong` | both | Heartbeat / latency probe |
| `clipboard` | both | Clipboard content event |
| `notification` | Android → macOS | Mirrored notification |
| `notification_removed` | Android → macOS | Dismissal sync |
| `error` | both | Protocol-level error |

See [`protocol/messages.md`](messages.md) for the full schema and
[`protocol/pairing.md`](pairing.md) for the authenticated pairing exchange.

## Security

Every connection is mutual-TLS. Each installation generates a unique identity
stored in the platform secure enclave (Android Keystore / macOS Keychain).
Peers exchange full SHA-256 certificate fingerprints out of band during pairing
and pin them before trusting a connection. Unverified or revoked fingerprints
are rejected.
