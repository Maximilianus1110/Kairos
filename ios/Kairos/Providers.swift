import Foundation
#if !SWIFT_PACKAGE
import KairosCore
#endif
import SwiftSoup

struct Source: Identifiable, Hashable {
    let url: URL
    let provider: String
    let label: String
    var ref: URL?
    var id: String { url.absoluteString }
    var name: String { label == provider ? provider : provider + " · " + label }
    var mime: String { id.lowercased().contains("m3u8") ? "application/x-mpegURL" : "video/mp4" }
    var headers: [String: String] {
        var fields = ["User-Agent": PublicWeb.agent]
        if let ref { fields["Referer"] = ref.absoluteString }
        return fields
    }
    static func ranked(_ input: [Source]) -> [Source] {
        let map = Dictionary(input.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return AppleRules.shared.rank(urls: input.map(\.id), names: input.map(\.provider), labels: input.map(\.label))
            .compactMap { map[$0] }
    }
}

enum Provider: String, CaseIterable, Identifiable {
    case netzkino = "Netzkino"
    case archive = "Internet Archive"
    case einschalten = "Einschalten"
    case filmo = "Filmo"
    case filmpalast = "Filmpalast"
    case hdfilme = "HDFilme"
    case kellerkino = "Kellerkino"
    case movie2k = "Movie2k"
    case streamcloud = "Streamcloud"
    case serienstream = "Serienstream"
    case aniworld = "AniWorld"
    case moflix = "Moflix"
    case animetoast = "AnimeToast"
    var id: String { self == .archive ? "internet-archive" : rawValue.lowercased() }
    var account: Bool { self == .serienstream || self == .aniworld }
    func supports(_ series: Bool) -> Bool {
        if series { return account || [.netzkino, .filmpalast, .streamcloud, .moflix, .animetoast].contains(self) }
        return !account && self != .animetoast
    }
    var site: (host: String, search: String, selector: String) {
        switch self {
        case .einschalten: ("einschalten.in", "/search?query=", "a[title][href^=/movies/]")
        case .filmo: ("filmo.to", "/search?q=", "a[href*=/movies/]")
        case .filmpalast: ("filmpalast.to", "/search/title/", "a.rb[title][href*=/stream/]")
        case .hdfilme:
            ("www.hdfilme-tv.co", "/index.php?do=search&subaction=search&story=", "a.movie-poster-link[href]")
        case .kellerkino: ("www.kellerkino.com", "/search/", "article.movie-card a.movie-thumb[href]")
        case .movie2k: ("movie2k.cx", "/search?q=", "a[href^=/stream/]")
        case .streamcloud: ("streamcloud.ws", "/suche?q=", "a.cv[title][href]")
        case .serienstream: ("serienstream.to", "/suche?term=", "a[href^=/serie/]")
        case .aniworld: ("aniworld.to", "/animes", "li > a[href^=/anime/]")
        case .moflix: ("moflix-stream.xyz", "/search/", "")
        case .animetoast: ("www.animetoast.cc", "/wp-json/wp/v2/posts?search=", "")
        case .archive: ("archive.org", "/advancedsearch.php", "")
        case .netzkino: ("data.netzkino.de", "/netzkino/graphql", "")
        }
    }
    var base: String { "https://" + site.host }
    func resolve(_ t: Title, _ episode: Episode?) async throws -> [Source] {
        guard supports(t.series), t.series == (episode != nil) else { return [] }
        var failure: Error?
        for term in AppleRules.shared.queries(title: t.name, original: t.original) {
            try Task.checkCancellation()
            do {
                let found: [Source]
                switch self {
                case .netzkino: found = try await netzkino(t, episode, term)
                case .archive: found = try await archive(t, term)
                case .moflix: found = try await moflix(t, episode, term)
                case .animetoast: found = try await toast(t, episode, term)
                default: found = try await searchHTML(t, episode, term)
                }
                if !found.isEmpty { return found }
            } catch let gate as Verification { throw gate } catch { failure = error }
        }
        if let failure { throw failure }
        return []
    }
    func match(_ t: Title, _ name: String, year: String = "", imdb: String = "") -> Bool {
        !name.isEmpty
            && AppleRules.shared.matches(
                title: t.name, original: t.original, year: t.year, imdb: t.imdb,
                name: name, date: year, candidateImdb: imdb, series: t.series)
    }
    func direct(_ raw: String) -> [Source] {
        guard let url = PublicWeb.link(raw) else { return [] }
        return [Source(url: url, provider: rawValue, label: rawValue)]
    }
    func netzkino(_ t: Title, _ ep: Episode?, _ term: String) async throws -> [Source] {
        let key = ep == nil ? "allCmsMovies" : "allCmsSeries"
        let extra =
            ep == nil
            ? "isStreamable hasDrm videoSource { pmdUrl }"
            : "cmsSeasonsBySeriesId { nodes { seasonInSeries cmsEpisodesBySeasonId { nodes { episodeInSeason isActive hasDrm videoSource { pmdUrl } } } } }"
        let query =
            "query ($title: String!) { \(key)(first: 30, filter: { title: { includesInsensitive: $title } }) { nodes { title productionYear imdbIdentifier isActive \(extra) } } }"
        let response = try? await PublicWeb.get(
            base + site.search, json: ["query": query, "variables": ["title": term]])
        for item in response?.json["data"][key]["nodes"].list ?? [] {
            guard item["isActive"].flag,
                match(t, item["title"].text, year: item["productionYear"].text, imdb: item["imdbIdentifier"].text)
            else { continue }
            var movie = item
            if let ep {
                let seasons = item["cmsSeasonsBySeriesId"]["nodes"].list
                guard let season = seasons.first(where: { $0["seasonInSeries"].int == ep.season }),
                    let part = season["cmsEpisodesBySeasonId"]["nodes"].list.first(where: {
                        $0["episodeInSeason"].int == ep.number
                    }),
                    part["isActive"].flag
                else { continue }
                movie = part
            } else if !movie["isStreamable"].flag {
                continue
            }
            if !movie["hasDrm"].flag, let link = AppleRules.shared.netzkino(path: movie["videoSource"]["pmdUrl"].text) {
                return direct(link)
            }
        }
        guard ep == nil else { return [] }
        let capi = try await PublicWeb.get(
            "https://api.netzkino.de.simplecache.net/capi-2.0a/search?q=\(term.encoded)&d=www&l=de-DE")
        for post in capi.json["posts"].list {
            let fields = post["custom_fields"]
            let drm = fields["drm"].list.first ?? fields["drm"]
            if !drm.flag, match(t, post["title"].text, year: fields["Jahr"].list.first?.text ?? ""),
                let path = fields["Streaming"].list.first?.text, let url = AppleRules.shared.netzkino(path: path)
            {
                return direct(url)
            }
        }
        return []
    }
    func archive(_ t: Title, _ term: String) async throws -> [Source] {
        let q = "collection:prelinger AND mediatype:movies AND licenseurl:*publicdomain* AND title:\"\(term)\""
        let page = try await PublicWeb.get(base + site.search + "?output=json&rows=25&q=" + q.encoded)
        for doc in page.json["response"]["docs"].list where match(t, doc["title"].text, year: doc["year"].text) {
            let key = doc["identifier"].text.encoded
            let meta = try await PublicWeb.get(base + "/metadata/" + key).json
            let license = meta["metadata"]["licenseurl"]
            let values = license.list.isEmpty ? [license] : license.list
            guard !meta["is_dark"].flag,
                values.allSatisfy({
                    $0.text.range(
                        of: #"^https?://creativecommons\.org/(licenses/publicdomain|publicdomain/(zero|mark)/1\.0)/?$"#,
                        options: .regularExpression) != nil
                })
            else { continue }
            if let file = meta["files"].list.first(where: {
                !$0["private"].flag && $0["name"].text.lowercased().hasSuffix(".mp4") && !$0["name"].text.contains("/")
            }) {
                return direct(base + "/download/" + key + "/" + file["name"].text.encoded)
            }
        }
        return []
    }
    func moflix(_ t: Title, _ ep: Episode?, _ term: String) async throws -> [Source] {
        let page = try await PublicWeb.get(base + site.search + term.encoded)
        guard let boot = page.body.captures(#"bootstrapData\s*=\s*(\{.*?\})\s*;?\s*</script>"#).first else { return [] }
        let json = try JSON.parse(Data(boot.utf8))
        for item in json["loaders"]["searchPage"]["results"].list {
            guard item["model_type"].text == "title", item["is_series"].flag == t.series, item["id"].int > 0,
                match(
                    t, item["name"].text, year: String(item["release_date"].text.prefix(4)), imdb: item["imdb_id"].text)
            else { continue }
            var path = base + "/api/v1/titles/\(item["id"].int)"
            if let ep { path += "/seasons/\(ep.season)/episodes/\(ep.number)" }
            let response = try await PublicWeb.get(path + "?load=videos,primaryVideo", from: page.url)
            let data = response.json[ep == nil ? "title" : "episode"]
            let links = (data["videos"].list + [data["primary_video"]]).map { ($0["src"].text, $0["name"].text) }
            return try await resolveLinks(links, page.url)
        }
        return []
    }
    func toast(_ t: Title, _ ep: Episode?, _ term: String) async throws -> [Source] {
        guard let ep, ep.season == 1 else { return [] }
        let page = try await PublicWeb.get(
            base + site.search + term.encoded + "&per_page=24&_fields=link,title,excerpt")
        for item in page.json.list {
            let title = try SwiftSoup.parse(item["title"]["rendered"].text).text()
            guard match(t, title), let url = PublicWeb.link(item["link"].text), url.host == site.host else { continue }
            let show = try await PublicWeb.get(url.absoluteString)
            let html = try show.html()
            var links = [(String, String)]()
            if let name = html.elements(".simple-iframe-player[data-title]").first?.attrValue("data-title"),
                let nonce = show.body.captures(#"iframe_loader\s*=\s*\{[^}]*?"nonce":"([^"]+)""#).first
            {
                for option in html.elements("select.server-select option[value]").prefix(5) {
                    let server = option.attrValue("value").encoded
                    let api =
                        "/wp-admin/admin-ajax.php?action=get_episode_data&title=\(name.encoded)&server=\(server)&nonce=\(nonce.encoded)&episode=\(ep.number)"
                    if let response = try? await PublicWeb.get(api, from: show.url) {
                        links.append((response.json["data"]["url"].text, option.content))
                    }
                }
            } else {
                for anchor in html.elements("a.multilink-btn[href]")
                where anchor.content.captures(#"\d+"#).first == String(ep.number) {
                    links.append((anchor.attrValue("href"), rawValue))
                }
            }
            return try await resolveLinks(links, show.url)
        }
        return []
    }
}
