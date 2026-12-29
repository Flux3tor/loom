// swift-tools-version: 6.4

import PackageDescription

let package = Package(
    name: "loom",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .library(name: "loom", targets: ["loom"])
    ],
    targets: [
        .target(
            name: "loom",
            path: "Sources/Loom",
            exclude: ["Loom.swift"],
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
