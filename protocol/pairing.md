# loom pairing protocol

Pairing authenticates two installations out of band before any application data
is exchanged. Discovery (Bonjour / NSD) is unauthenticated and only advertises
availability; it never establishes trust.

## Steps

1. **Discover.** Both devices advertise `_loom._tcp` and display nearby peers.
2. **Initiate.** The user selects a peer and starts pairing on both sides.
3. **Out-of-band authentication.** Each device displays its full SHA-256
   certificate fingerprint (colon-separated hex). The user independently
   confirms the fingerprints match on both screens. A QR code carrying the
   fingerprint may be scanned instead of manual entry.
4. **Pin.** Each side stores the peer's fingerprint in its trusted-device store.
5. **Connect.** Subsequent TLS connections are allowed only when the peer's
   certificate fingerprint is pinned.
6. **Reconnect.** Paired devices reconnect without repeating pairing.

## Security properties

- Full fingerprints are compared, never short PINs.
- Either side may forget a device, removing its pin.
- Revoked fingerprints are rejected until re-paired.
- Pairing sessions expire, and cancellations leave no partial trust state.

## Framing

Pairing itself uses the same framed JSON transport described in
[`protocol/messages.md`](messages.md), beginning with `hello` and capability
negotiation. Pairing-specific control messages may be added in future versions
without changing the framing.
