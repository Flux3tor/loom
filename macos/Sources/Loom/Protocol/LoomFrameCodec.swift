import Foundation

enum CodecError: Error, Equatable, Sendable {
    case invalidFrameLength
    case frameTooLarge
    case invalidJSON
    case unsupportedVersion
    case missingField(String)
    case invalidField(String)
    case incompleteFrame
}

enum LoomFrameEncoder {
    static let maxFrameSize = 1_048_576

    static func encode(_ message: LoomMessage) throws -> Data {
        let frame = LoomFrame(
            version: LoomMessage.protocolVersion,
            type: message.type,
            payload: message.payload
        )

        let body = try JSONEncoder().encode(frame)

        guard body.count > 0 else {
            throw CodecError.invalidFrameLength
        }

        guard body.count <= maxFrameSize else {
            throw CodecError.frameTooLarge
        }

        let length = UInt32(body.count).bigEndian
        var data = Data()

        withUnsafeBytes(of: length) { data.append(contentsOf: $0) }
        data.append(body)

        return data
    }
}

final class LoomFrameDecoder: @unchecked Sendable {
    // All access is confined to a single serial DispatchQueue per connection,
    // so this decoder is safe to treat as Sendable within a connection handler.
    private var buffer = Data()

    func receive(
        _ data: Data,
        onMessage: @escaping (LoomMessage) throws -> Void
    ) throws {
        buffer.append(data)

        while true {
            guard buffer.count >= 4 else {
                return
            }

            let raw = buffer.withUnsafeBytes {
                $0.loadUnaligned(fromByteOffset: 0, as: UInt32.self)
            }
            let length = UInt32(bigEndian: raw)

            guard length > 0 else {
                throw CodecError.invalidFrameLength
            }

            guard length <= LoomFrameEncoder.maxFrameSize else {
                throw CodecError.frameTooLarge
            }

            let frameLength = 4 + Int(length)

            guard buffer.count >= frameLength else {
                return
            }

            let body = buffer.subdata(in: 4..<frameLength)
            buffer.removeSubrange(0..<frameLength)

            do {
                let frame = try JSONDecoder().decode(LoomFrame.self, from: body)
                if let message = try LoomMessage.message(from: frame) {
                    try onMessage(message)
                }
            } catch let error as CodecError {
                throw error
            } catch {
                throw CodecError.invalidJSON
            }
        }
    }

    func finish() throws {
        guard buffer.isEmpty else {
            throw CodecError.incompleteFrame
        }
    }
}
