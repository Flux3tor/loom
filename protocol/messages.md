# loom message schema

All messages are JSON objects inside a framed TLS transport. Each envelope has:

```json
{
  "version": 1,
  "type": "<message-type>",
  "payload": { ... }
}
```

`version` must equal `1`. `payload` is required but may be an empty object.

## hello — handshake

Sent immediately after TLS establishment by each side.

```json
{
  "version": 1,
  "type": "hello",
  "payload": {
    "name": "MacBook Neo",
    "capabilities": ["clip", "notify"]
  }
}
```

Fields:
- `name` (string, required, non-empty): human-readable device name.
- `capabilities` (array of strings, required): supported feature tags.

Unknown `capabilities` entries are ignored.

## ping / pong — heartbeat

```json
{ "version": 1, "type": "ping", "payload": {} }
{ "version": 1, "type": "pong", "payload": {} }
```

`pong` is sent in response to `ping`. No payload fields are defined.

## clipboard — clipboard synchronization

```json
{
  "version": 1,
  "type": "clipboard",
  "payload": {
    "id": "uuid-v4",
    "text": "Hello 👋 世界",
    "timestamp": 1700000000000
  }
}
```

Fields:
- `id` (string, required, non-empty): client-generated event id for deduplication.
- `text` (string, required): clipboard text content.
- `timestamp` (integer, required): epoch milliseconds when the content was copied.

Receivers deduplicate by `(id, text, timestamp)` and never echo back content they
originated, preventing sync loops.

## notification — Android notification mirroring

Sent from Android to macOS only.

```json
{
  "version": 1,
  "type": "notification",
  "payload": {
    "id": "notif-123",
    "app": "Messages",
    "title": "Hi",
    "body": "Hello",
    "timestamp": 1700000000000
  }
}
```

Fields:
- `id` (string, required, non-empty): notification key for dedupe/update.
- `app` (string, required): originating application package or name.
- `title` (string, required): notification title.
- `body` (string, required): notification body text.
- `timestamp` (integer, required): epoch milliseconds.

## notification_removed — dismissal sync

Sent from Android to macOS only.

```json
{
  "version": 1,
  "type": "notification_removed",
  "payload": {
    "id": "notif-123"
  }
}
```

## error — protocol error

```json
{
  "version": 1,
  "type": "error",
  "payload": {
    "code": "unsupported_version",
    "message": "Peer advertised protocol version 2"
  }
}
```

The connection is closed after sending an error.

## Unknown types

Message types not recognized by the receiver are skipped safely. The connection
remains open.
