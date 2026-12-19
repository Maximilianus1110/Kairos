import AVFoundation
import SwiftUI
import XCTest

@testable import Kairos

final class DeviceTests: XCTestCase {
    // Two seconds of solid colour, encoded as H.264 with no audio.
    @MainActor func testPlaybackAndSeeking() async throws {
        let path = try XCTUnwrap(Bundle(for: DeviceTests.self).url(forResource: "playback", withExtension: "mp4"))
        let asset = AVURLAsset(url: path)
        let duration = try await asset.load(.duration)
        XCTAssertEqual(duration.seconds, 2, accuracy: 0.1)
        let player = AVPlayer(playerItem: AVPlayerItem(asset: asset))
        defer { player.pause() }
        player.play()
        for _ in 0..<120 {
            if player.currentTime().seconds > 0.1 { break }
            try await Task.sleep(for: .milliseconds(100))
        }
        XCTAssertEqual(player.currentItem?.status, .readyToPlay)
        XCTAssertGreaterThan(player.currentTime().seconds, 0)
        player.pause()
        let moved = await player.seek(
            to: CMTime(seconds: 1, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
        XCTAssertTrue(moved)
        XCTAssertEqual(player.currentTime().seconds, 1, accuracy: 0.1)
    }

    @MainActor func testBrandAndResponsiveLayout() async throws {
        XCTAssertNotNil(UIFont(name: "Figtree-Regular", size: 15))
        XCTAssertNotNil(UIFont(name: "Figtree-Bold", size: 15))
        XCTAssertNotNil(UIImage(named: "KairosMark"))
        let library = Library()
        let movie = Title(
            tmdb: 42, series: false, name: "Polarlicht", year: "2024", synopsis: "Ein Film über den Norden.")
        for size in [
            CGSize(width: 375, height: 667), CGSize(width: 430, height: 932),
            CGSize(width: 768, height: 1024), CGSize(width: 1194, height: 834),
        ] {
            try await capture(Details(title: movie).environmentObject(library), "Details", size)
            try await capture(TokenSetup().environmentObject(library), "Einrichtung", size)
        }
    }

    @MainActor private func capture<V: View>(_ screen: V, _ name: String, _ size: CGSize) async throws {
        // SwiftUI scroll views need a live window to draw their contents. Keep the
        // host at the requested size even when it exceeds the simulator viewport.
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let container = UIViewController()
        window.rootViewController = container
        window.overrideUserInterfaceStyle = .dark
        window.isHidden = false
        defer { window.isHidden = true }

        let content = screen.environment(\.horizontalSizeClass, size.width >= 700 ? .regular : .compact)
            .environment(\.colorScheme, .dark).font(.fig(15)).tint(.brand)
            .frame(width: size.width, height: size.height).background(Color.ink)
        let host = UIHostingController(rootView: content)
        host.safeAreaRegions = []
        container.addChild(host)
        host.view.frame = CGRect(origin: .zero, size: size)
        container.view.addSubview(host.view)
        host.didMove(toParent: container)
        window.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(150))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            host.view.drawHierarchy(in: host.view.bounds, afterScreenUpdates: true)
        }
        let attachment = XCTAttachment(image: image)
        attachment.name = "Kairos-\(name)-\(Int(size.width))"
        attachment.lifetime = .keepAlways
        add(attachment)
        XCTAssertEqual(image.size, size)

        // Require both dark background and bright content, not just a correctly sized bitmap.
        let sample = try XCTUnwrap(CGContext(data: nil, width: 96, height: 96, bitsPerComponent: 8,
            bytesPerRow: 96, space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue))
        sample.draw(try XCTUnwrap(image.cgImage), in: CGRect(x: 0, y: 0, width: 96, height: 96))
        let data = try XCTUnwrap(sample.data)
        let values = UnsafeBufferPointer(start: data.assumingMemoryBound(to: UInt8.self), count: 96 * 96)
        XCTAssertTrue(values.contains { $0 < 60 }, attachment.name ?? name)
        XCTAssertTrue(values.contains { $0 > 100 }, attachment.name ?? name)
    }
}
