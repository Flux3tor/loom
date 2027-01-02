import Foundation
import Testing
@testable import loom

private func makeFrame(type: String, payload: [String: JSONValue] = [:], version: Int = LoomMessage.protocolVersion) throws -> Data {
    var payload = payload
    payload["version"] = .int(Int64(version))
    payload["type"] = .string(type)

    let frame = LoomFrame(version: version, type: type, payload: payload)
    let body = try JSONEncoder().encode(frame)

    let length = UInt32(body.count).bigEndian
    var data = Data()
    withUnsafeBytes(of: length) { data.append(contentsOf: $0) }
    data.append(body)
    return data
}

@Test func helloRoundTrip() throws {
    let message = LoomMessage.hello(name: "Mac", capabilities: ["clip", "notify"])
    let encoded = try LoomFrameEncoder.encode(message)

    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    try decoder.receive(encoded) { received.append($0) }
    try decoder.finish()

    #expect(received == [message])
}

@Test func approvalFramesRoundTrip() throws {
    let messages: [LoomMessage] = [.pairingAccepted, .pairingDeclined, .pairingCommit, .pairingReady]
    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    for message in messages {
        let bytes = try LoomFrameEncoder.encode(message)
        try decoder.receive(bytes) { received.append($0) }
    }
    try decoder.finish()
    #expect(received == messages)
}

@Test func acceptsAndroidCommitWireFrame() throws {
    let body = Data(#"{"version":1,"type":"pairing_commit","payload":{}}"#.utf8)
    let count = UInt32(body.count).bigEndian
    var bytes = Data()
    withUnsafeBytes(of: count) { bytes.append(contentsOf: $0) }
    bytes.append(body)
    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    try decoder.receive(bytes) { received.append($0) }
    #expect(received == [.pairingCommit])
}

@Test func pingAndPongRoundTrip() throws {
    let encoder = LoomFrameEncoder.self
    let encoded = try encoder.encode(.ping) + encoder.encode(.pong)

    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    try decoder.receive(encoded) { received.append($0) }
    try decoder.finish()

    #expect(received == [.ping, .pong])
}

@Test func clipboardUnicodeRoundTrip() throws {
    let message = LoomMessage.clipboard(
        id: "abc-123",
        text: "Hello 👋 世界",
        timestamp: 1_700_000_000_000
    )
    let encoded = try LoomFrameEncoder.encode(message)

    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    try decoder.receive(encoded) { received.append($0) }
    try decoder.finish()

    #expect(received == [message])
}

@Test func partialReadsReassembleFrame() throws {
    let message = LoomMessage.notification(
        id: "n-1",
        app: "Messages",
        title: "Hi",
        body: "Hello",
        timestamp: 1_700_000_000_000
    )
    let encoded = try LoomFrameEncoder.encode(message)

    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []

    for offset in stride(from: 0, to: encoded.count, by: 3) {
        let end = Swift.min(offset + 3, encoded.count)
        try decoder.receive(encoded.subdata(in: offset..<end)) { received.append($0) }
    }

    try decoder.finish()
    #expect(received == [message])
}

@Test func unknownTypeIsSkipped() throws {
    let data = try makeFrame(type: "not_a_real_type", payload: ["foo": .string("bar")])

    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    try decoder.receive(data) { received.append($0) }
    try decoder.finish()

    #expect(received.isEmpty)
}

@Test func invalidJSONThrows() throws {
    let length = UInt32(4).bigEndian
    var data = Data()
    withUnsafeBytes(of: length) { data.append(contentsOf: $0) }
    data.append(Data("{bad".utf8))

    let decoder = LoomFrameDecoder()
    var threw = false
    do {
        try decoder.receive(data) { _ in }
    } catch CodecError.invalidJSON {
        threw = true
    }

    #expect(threw)
}

@Test func unsupportedVersionThrows() throws {
    let data = try makeFrame(type: "ping", version: 2)

    let decoder = LoomFrameDecoder()
    var threw = false
    do {
        try decoder.receive(data) { _ in }
    } catch CodecError.unsupportedVersion {
        threw = true
    }

    #expect(threw)
}

@Test func missingRequiredFieldThrows() throws {
    let data = try makeFrame(type: "hello", payload: ["capabilities": .array([])])

    let decoder = LoomFrameDecoder()
    var threw = false
    do {
        try decoder.receive(data) { _ in }
    } catch CodecError.missingField {
        threw = true
    }

    #expect(threw)
}

@Test func oversizedFrameThrows() throws {
    let padding = String(repeating: "a", count: LoomFrameEncoder.maxFrameSize)
    let data = try makeFrame(type: "ping", payload: ["padding": .string(padding)])

    let decoder = LoomFrameDecoder()
    var threw = false
    do {
        try decoder.receive(data) { _ in }
    } catch CodecError.frameTooLarge {
        threw = true
    }

    #expect(threw)
}

@Test func zeroLengthFrameThrows() throws {
    let empty = Data(repeating: 0, count: 4)

    let decoder = LoomFrameDecoder()
    var threw = false
    do {
        try decoder.receive(empty) { _ in }
    } catch CodecError.invalidFrameLength {
        threw = true
    }

    #expect(threw)
}

@Test func incompleteFrameThrowsAtFinish() throws {
    let encoded = try LoomFrameEncoder.encode(.ping)
    let partial = encoded.subdata(in: 0..<(encoded.count / 2))

    let decoder = LoomFrameDecoder()
    try decoder.receive(partial) { _ in }

    var threw = false
    do {
        try decoder.finish()
    } catch CodecError.incompleteFrame {
        threw = true
    }

    #expect(threw)
}

@Test func notificationRemovedRoundTrip() throws {
    let message = LoomMessage.notificationRemoved(id: "n-1")
    let encoded = try LoomFrameEncoder.encode(message)

    let decoder = LoomFrameDecoder()
    var received: [LoomMessage] = []
    try decoder.receive(encoded) { received.append($0) }
    try decoder.finish()

    #expect(received == [message])
}
