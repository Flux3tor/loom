// swift-tools-version: 6.4

import PackageDescription

let package = Package(
    name: "loom",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .library(name: "loom", targets: ["loom"]),
        .executable(name: "LoomUI", targets: ["LoomUI"])
    ],
    targets: [
        .target(
            name: "loom",
            path: "Sources/Loom",
            exclude: ["Loom.swift"],
            sources: [
                "Identity/DeviceIdentity.swift",
                "Models/Device.swift",
                "Networking/ClipboardHistoryManager.swift",
                "Networking/ClipboardSyncManager.swift",
                "Networking/ConnectionManager.swift",
                "Networking/DiscoveryService.swift",
                "Pairing/PairingManager.swift",
                "Pairing/PairingSession.swift",
                "Protocol/JSONValue.swift",
                "Protocol/LoomFrameCodec.swift",
                "Protocol/LoomMessage.swift",
            ],
            swiftSettings: [
                .enableUpcomingFeature("ApproachableConcurrency")
            ]
        ),
        .executableTarget(
            name: "LoomUI",
            dependencies: ["loom"],
            path: "Sources/Loom",
            exclude: [
                "Identity/DeviceIdentity.swift",
                "Models/Device.swift",
                "Networking/ClipboardHistoryManager.swift",
                "Networking/ClipboardSyncManager.swift",
                "Networking/ConnectionManager.swift",
                "Networking/DiscoveryService.swift",
                "Pairing/PairingManager.swift",
                "Pairing/PairingSession.swift",
                "Protocol/JSONValue.swift",
                "Protocol/LoomFrameCodec.swift",
                "Protocol/LoomMessage.swift",
            ],
            sources: ["Loom.swift"],
            swiftSettings: [
                .enableUpcomingFeature("ApproachableConcurrency")
            ]
        ),
        .testTarget(
            name: "loomtests",
            dependencies: ["loom"],
            swiftSettings: [
                .enableUpcomingFeature("ApproachableConcurrency")
            ]
        )
    ]
)
