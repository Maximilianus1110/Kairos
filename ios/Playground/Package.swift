// swift-tools-version: 5.9
import PackageDescription
import AppleProductTypes

let package = Package(
    name: "Kairos",
    platforms: [.iOS("17.0")],
    products: [
        .iOSApplication(
            name: "Kairos",
            targets: ["AppModule"],
            bundleIdentifier: "de.kairos.mobile.playground",
            displayVersion: "1.0",
            bundleVersion: "1",
            appIcon: .asset("AppIcon"),
            accentColor: .presetColor(.blue),
            supportedDeviceFamilies: [.pad],
            supportedInterfaceOrientations: [.portrait, .landscapeRight, .landscapeLeft, .portraitUpsideDown(.when(deviceFamilies: [.pad]))]
        )
    ],
    dependencies: [
        .package(url: "https://github.com/scinfu/SwiftSoup.git", exact: "2.8.8")
    ],
    targets: [
        .executableTarget(
            name: "AppModule",
            dependencies: [.product(name: "SwiftSoup", package: "SwiftSoup")],
            path: ".",
            resources: [.process("Resources")]
        )
    ]
)
