import Foundation

struct LoomFrame: Codable, Sendable, Equatable {
    let version: Int
    let type: String
    let payload: [String: JSONValue]?
}

public enum LoomMessage: Sendable, Equatable {
    case hello(name: String, capabilities: [String])
    case pairingAccepted
    case pairingDeclined
    case pairingCommit
    case pairingReady
    case ping
    case pong
    case clipboard(id: String, text: String, timestamp: Int64)
    case notification(id: String, app: String, title: String, body: String, timestamp: Int64)
    case notificationRemoved(id: String)

    static let protocolVersion = 1

    var type: String {
        switch self {
        case .hello: return "hello"
        case .pairingAccepted: return "pairing_accepted"
        case .pairingDeclined: return "pairing_declined"
        case .pairingCommit: return "pairing_commit"
        case .pairingReady: return "pairing_ready"
        case .ping: return "ping"
        case .pong: return "pong"
        case .clipboard: return "clipboard"
        case .notification: return "notification"
        case .notificationRemoved: return "notification_removed"
        }
    }

    var payload: [String: JSONValue] {
        switch self {
        case .hello(let name, let capabilities):
            return [
                "name": .string(name),
                "capabilities": .array(capabilities.map(JSONValue.string))
            ]
        case .pairingAccepted, .pairingDeclined, .pairingCommit, .pairingReady, .ping:
            return [:]
        case .pong:
            return [:]
        case .clipboard(let id, let text, let timestamp):
            return [
                "id": .string(id),
                "text": .string(text),
                "timestamp": .int(timestamp)
            ]
        case .notification(let id, let app, let title, let body, let timestamp):
            return [
                "id": .string(id),
                "app": .string(app),
                "title": .string(title),
                "body": .string(body),
                "timestamp": .int(timestamp)
            ]
        case .notificationRemoved(let id):
            return ["id": .string(id)]
        }
    }

    static func message(from frame: LoomFrame) throws -> LoomMessage? {
        guard frame.version == Self.protocolVersion else {
            throw CodecError.unsupportedVersion
        }

        switch frame.type {
        case "hello":
            guard case .string(let name)? = frame.payload?["name"], !name.isEmpty else {
                throw CodecError.missingField("name")
            }

            guard case .array(let capabilities)? = frame.payload?["capabilities"] else {
                throw CodecError.missingField("capabilities")
            }

            let strings = capabilities.compactMap { value in
                if case .string(let string) = value { return string }
                return nil
            }

            guard strings.count == capabilities.count else {
                throw CodecError.invalidField("capabilities")
            }

            return .hello(name: name, capabilities: strings)

        case "pairing_accepted": return .pairingAccepted
        case "pairing_declined": return .pairingDeclined
        case "pairing_commit": return .pairingCommit
        case "pairing_ready": return .pairingReady
        case "ping":
            return .ping
        case "pong":
            return .pong

        case "clipboard":
            guard case .string(let id)? = frame.payload?["id"], !id.isEmpty else {
                throw CodecError.missingField("id")
            }
            guard case .string(let text)? = frame.payload?["text"] else {
                throw CodecError.missingField("text")
            }
            guard case .int(let timestamp)? = frame.payload?["timestamp"] else {
                throw CodecError.missingField("timestamp")
            }
            return .clipboard(id: id, text: text, timestamp: timestamp)

        case "notification":
            guard case .string(let id)? = frame.payload?["id"], !id.isEmpty else {
                throw CodecError.missingField("id")
            }
            guard case .string(let app)? = frame.payload?["app"] else {
                throw CodecError.missingField("app")
            }
            guard case .string(let title)? = frame.payload?["title"] else {
                throw CodecError.missingField("title")
            }
            guard case .string(let body)? = frame.payload?["body"] else {
                throw CodecError.missingField("body")
            }
            guard case .int(let timestamp)? = frame.payload?["timestamp"] else {
                throw CodecError.missingField("timestamp")
            }
            return .notification(id: id, app: app, title: title, body: body, timestamp: timestamp)

        case "notification_removed":
            guard case .string(let id)? = frame.payload?["id"], !id.isEmpty else {
                throw CodecError.missingField("id")
            }
            return .notificationRemoved(id: id)

        default:
            return nil
        }
    }
}
