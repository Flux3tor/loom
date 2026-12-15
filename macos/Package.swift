// swift-tools-version: 6.4

import PackageDescription

let package = Package(
    name: "loom",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .executable(name: "loom", targets: ["loom"])
    ],
    targets: [
        .executableTarget(
            name: "loom",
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