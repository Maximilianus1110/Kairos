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

    @MainActor func testBrandAndResponsiveLayout() {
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
            let content = Details(title: movie).environmentObject(library)
                .environment(\.horizontalSizeClass, size.width >= 700 ? .regular : .compact)
                .preferredColorScheme(.dark)
            let controller = UIHostingController(rootView: content)
            controller.view.frame = CGRect(origin: .zero, size: size)
            controller.view.layoutIfNeeded()
            let image = UIGraphicsImageRenderer(size: size).image { context in
                controller.view.layer.render(in: context.cgContext)
            }
            XCTAssertEqual(image.size, size)
            let attachment = XCTAttachment(image: image)
            attachment.name = "Kairos-Details-\(Int(size.width))"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
    }
}
