import XCTest

@testable import Kairos

final class ProviderTests: XCTestCase {
    // All network responses are scoped to this task and its children. The
    // release target does not contain the fixture hook.
    func testEveryProviderResolvesItsOwnExample() async throws {
        for provider in Provider.allCases {
            let series = !provider.supports(false)
            let title = Title(tmdb: 42, series: series, name: "Polarlicht", year: "2024")
            let episode = series ? Episode(season: 1, number: 2) : nil
            let streams = try await PublicWeb.$fixture.withValue({ url in
                WebPage(url: url, body: Self.fixture(provider, url))
            }) {
                try await provider.resolve(title, episode)
            }
            XCTAssertEqual(streams.first?.provider, provider.rawValue, provider.rawValue)
            XCTAssertTrue(streams.first?.id.contains("polarlicht.mp4") == true, provider.rawValue)
        }
    }

    private static func fixture(_ provider: Provider, _ url: URL) -> String {
        let path = url.path
        let media = "https://cdn.example.org/polarlicht.mp4"
        let movie = #"<video><source src="https://cdn.example.org/polarlicht.mp4"></video>"#
        switch provider {
        case .netzkino:
            return
                #"{"data":{"allCmsMovies":{"nodes":[{"title":"Polarlicht","isActive":true,"isStreamable":true,"hasDrm":false,"videoSource":{"pmdUrl":"polarlicht"}}]}}}"#
        case .archive:
            if path.hasPrefix("/metadata/") {
                return
                    #"{"metadata":{"licenseurl":"https://creativecommons.org/publicdomain/zero/1.0/"},"files":[{"name":"polarlicht.mp4"}]}"#
            }
            return #"{"response":{"docs":[{"identifier":"fixture","title":"Polarlicht"}]}}"#
        case .moflix:
            if path.hasPrefix("/api/") {
                return #"{"title":{"videos":[{"src":"https://cdn.example.org/polarlicht.mp4"}]}}"#
            }
            return
                #"<script>bootstrapData = {"loaders":{"searchPage":{"results":[{"id":42,"name":"Polarlicht","model_type":"title"}]}}};</script>"#
        case .animetoast:
            if path.hasPrefix("/wp-json/") {
                return #"[{"link":"https://www.animetoast.cc/polarlicht","title":{"rendered":"Polarlicht"}}]"#
            }
            if url.query == "link=2" { return movie }
            return #"<a class="multilink-btn" href="?link=2">Folge 2</a>"#
        case .aniworld, .serienstream:
            let show = provider == .aniworld ? "/anime/polarlicht" : "/serie/polarlicht"
            if path.hasSuffix("/episode-2") { return "<button data-play-url=\"\(media)\"></button>" }
            if path.hasSuffix("/staffel-1") { return "<a href=\"\(show)/staffel-1/episode-2\">2</a>" }
            return "<li><a href=\"\(show)\">Polarlicht</a></li>"
        case .einschalten:
            if path.hasPrefix("/api/") { return #"{"streamUrl":"https://cdn.example.org/polarlicht.mp4"}"# }
            return #"<a href="/movies/42" title="Polarlicht"></a>"#
        case .filmo:
            if path == "/n" { return #"{"x":"sample"}"# }
            if path == "/n/sample" { return "<a href=\"\(media)\">Player</a>" }
            if path == "/movies/42" {
                return
                    #"<meta name="csrf-token" content="example"><div class="provider-row"><button class="provider-chip" data-p="x">Player</button></div>"#
            }
            return #"<a href="/movies/42">Polarlicht</a>"#
        default:
            if path == "/stream/42" || path == "/filme/42" { return movie }
            return """
                <article class="movie-card">
                  <a class="movie-thumb movie-poster-link rb" title="Polarlicht" href="/stream/42">Polarlicht</a>
                  <a class="cv" href="/filme/42" title="Polarlicht">Polarlicht</a>
                </article>
                """
        }
    }
    func testDRMAndPrivateMediaAreExcluded() async throws {
        let film = Title(tmdb: 42, series: false, name: "Polarlicht")
        let streams = try await PublicWeb.$fixture.withValue({ url in
            WebPage(
                url: url,
                body: #"{"posts":[{"title":"Polarlicht","custom_fields":{"drm":true,"Streaming":["polarlicht"]}}]}"#)
        }) { try await Provider.netzkino.resolve(film, nil) }
        XCTAssertTrue(streams.isEmpty)
        let archive = try await PublicWeb.$fixture.withValue({ url in
            WebPage(
                url: url,
                body:
                    #"{"response":{"docs":[{"identifier":"fixture","title":"Polarlicht"}]},"metadata":{"licenseurl":"https://creativecommons.org/publicdomain/zero/1.0/"},"files":[{"name":"polarlicht.mp4","private":true}]}"#
            )
        }) { try await Provider.archive.resolve(film, nil) }
        XCTAssertTrue(archive.isEmpty)
    }
}
