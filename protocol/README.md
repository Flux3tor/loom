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

Every connection uses mutual TLS and a per-installation certificate backed by
Android Keystore or macOS Keychain. First-time pairing uses explicit approval
and trust on first use (TOFU): device names are not authenticated and first use
is not protected against an active man-in-the-middle. After approval, peers pin
the certificate fingerprints; reconnections require these pins. Pair only on a
trusted local network and approve only the intended device. See
[pairing.md](pairing.md) for details.
