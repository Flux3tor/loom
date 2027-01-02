# loom pairing protocol

The macOS app advertises `_loom._tcp` continuously. Android discovers the
Mac, and the user selects it from a pairing dialog. The Mac displays a
single accept/decline request containing the Android device name.

## Connection lifecycle

1. Android opens a TLS connection to the advertised endpoint. Both peers
   present installation certificates and obtain the peer's SHA-256 certificate
   fingerprint from that connection.
2. Both peers exchange `hello` with the `approval-v2` capability. Android also
   advertises `pairing-request` when the user initiates pairing.
3. The Mac sends `pairing_accepted` after explicit approval, or immediately if
   the certificate is already pinned. A declined request receives
   `pairing_declined` and the connection closes.
4. Android stores the approved certificate pin if necessary and sends
   `pairing_commit`.
5. The Mac verifies that the request was approved or already trusted, persists
   the peer pin if necessary, then sends `pairing_ready`.
6. The same TLS connection carries clipboard, notification and heartbeat
   messages. Neither app reports an active connection or processes sync
   messages merely because the TLS handshake or hello exchange succeeded.
7. Android retries discovery and pinned reconnection when disconnected.
   Forgetting a peer removes its pin and closes its active connection.

## Security and scope

- Discovery and display names are unauthenticated.
- First-time pairing uses trust on first use (TOFU) with explicit local
  approval. It does not authenticate device names or protect the first
  pairing against an active man-in-the-middle. Pair only on a trusted
  local network with the intended device in view.
- Reconnection requires the certificate pin. An unknown peer cannot
  reconnect silently. No clipboard or notification data is allowed before
  approval and pinning.
- A connection lost during the commit exchange may leave one side paired.
  Forget the stale entry and explicitly pair again if needed.
- This version supports one active Mac/Android connection. Android runs
  synchronization and rediscovery in a connected-device foreground service
  with a visible connection notification (when app notifications are allowed).
  This service is independent of the activity and can continue after the
  user dismisses the app. The user can stop sync, and Android or OEM battery
  policies may stop the app. Android clipboard reads still require the app
  to have focus; text can also be sent using Android's Share action.

Both apps must support `approval-v2`. Older pairing implementations are
not compatible with this handshake.
