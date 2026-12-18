import Foundation
import SwiftSoup

extension Provider {
    func searchHTML(_ t: Title, _ episode: Episode?, _ term: String) async throws -> [Source] {
        let path = base + site.search + (self == .aniworld ? "" : term.encoded) + (self == .kellerkino ? "/" : "")
        let result = try await PublicWeb.get(path)
        let doc = try result.html()
        var choices = [URL]()
        for anchor in doc.elements(site.selector) {
            guard let url = PublicWeb.link(anchor.attrValue("href"), base: result.url), url.host == result.url.host
            else { continue }
            if account && url.pathComponents.count != 3 { continue }
            if self == .streamcloud && !url.path.hasPrefix(t.series ? "/serie/" : "/filme/") { continue }
            if self == .filmpalast
                && t.series != (url.path.range(of: #"s\d+e\d+$"#, options: .regularExpression) != nil)
            {
                continue
            }
            let heading = anchor.elements("h2, h3, .title, .show-title, [class*=card__title]").first?.content ?? ""
            let alt = anchor.elements("img[alt]").first?.attrValue("alt") ?? ""
            let name = anchor.attrValue("title").or(heading).or(alt).or(anchor.content)
                .replacingOccurrences(
                    of: #"(?i)\s*(-|–)?\s*(staffel\s*\d+|s\d+e\d+|stream$).*"#, with: "", options: .regularExpression)
            if match(t, name), !choices.contains(url) { choices.append(url) }
            if choices.count >= 2 { break }
        }
        if self == .serienstream && choices.isEmpty,
            let page = try? await PublicWeb.get(base + "/api/search/suggest?term=" + term.encoded)
        {
            for show in page.json["shows"].list where match(t, show["name"].text) {
                if let url = PublicWeb.link(show["url"].text, base: page.url), url.host == site.host {
                    choices.append(url)
                }
            }
        }
        if choices.isEmpty && (self == .serienstream || (self == .filmpalast && t.series)) {
            let slug = term.lowercased().replacingOccurrences(of: "ä", with: "ae").replacingOccurrences(
                of: "ö", with: "oe"
            )
            .replacingOccurrences(of: "ü", with: "ue").replacingOccurrences(of: "ß", with: "ss")
            .replacingOccurrences(of: "[^a-z0-9]+", with: "-", options: .regularExpression)
            .trimmingCharacters(in: CharacterSet(charactersIn: "-"))
            let target = self == .serienstream ? "/serie/\(slug)" : "/stream/\(slug)-s01e01"
            if !slug.isEmpty, let page = try? await PublicWeb.get(base + target),
                let headline = try page.html().elements("h1, h2.rb").first, match(t, headline.content)
            {
                choices.append(page.url)
            }
        }
        if choices.isEmpty && doc.elements("input[type=password], .g-recaptcha, .h-captcha").count > 0 {
            throw Verification(url: result.url)
        }
        for item in choices.prefix(2) {
            if self == .einschalten, let number = Int(item.lastPathComponent) {
                let page = try await PublicWeb.get("/api/movies/\(number)/watch", from: item)
                return try await resolveLinks([(page.json["streamUrl"].text, rawValue)], item)
            }
            var page = try await PublicWeb.get(item.absoluteString, from: result.url)
            if let ep = episode, self != .streamcloud {
                if self == .filmpalast {
                    let prefix = item.path.replacingOccurrences(
                        of: #"-?s\d+e\d+$"#, with: "", options: .regularExpression)
                    let suffix = String(format: "-s%02de%02d", ep.season, ep.number)
                    page = try await PublicWeb.get(prefix + suffix, from: item)
                } else {
                    let season = item.appending(path: "staffel-\(ep.season)")
                    let seasonPage = try await PublicWeb.get(season.absoluteString, from: item)
                    let pattern =
                        #"/staffel-"# + String(ep.season) + #"/(?:episode|folge)-"# + String(ep.number) + #"/?$"#
                    let links = try seasonPage.html().elements("a[href]").compactMap {
                        PublicWeb.link($0.attrValue("href"), base: seasonPage.url)
                    }
                    guard
                        let link = links.first(where: {
                            $0.host == item.host && $0.path.hasPrefix(item.path + "/")
                                && $0.path.range(of: pattern, options: .regularExpression) != nil
                        })
                    else { continue }
                    page = try await PublicWeb.get(link.absoluteString, from: seasonPage.url)
                }
            }
            let html = try page.html()
            if self == .filmo { return try await filmoPage(page, html) }
            var links = [(String, String)]()
            let selector =
                ".currentStreamLinks a, li[data-link], iframe[src], select option[data-index][value], [data-play-url], [data-link-target], a.watchEpisode[href], video[src], video source[src]"
            for node in html.elements(selector) {
                let fields = [
                    "data-play-url", "data-link-target", "data-player-url", "data-link", "src", "value", "href",
                ]
                guard let link = fields.map({ node.attrValue($0) }).first(where: { !$0.isEmpty && $0 != "#" }) else {
                    continue
                }
                if self == .streamcloud, let ep = episode {
                    guard link.contains("/serial/") else { continue }
                    let catalog = try await PublicWeb.get(link, from: page.url)
                    links += try await catalogLinks(catalog, ep)
                } else {
                    let name = node.attrValue("data-provider-name").or(node.attrValue("title"))
                    links.append((link, (name + " " + node.attrValue("data-language-label")).trimmed))
                }
            }
            if links.isEmpty
                && (!html.elements("input[type=password], .g-recaptcha, .h-captcha").isEmpty
                    || page.url.path.hasSuffix("/login"))
            {
                throw Verification(url: page.url)
            }
            let streams = try await resolveLinks(links, page.url)
            if !streams.isEmpty { return streams }
        }
        return []
    }

    private func filmoPage(_ page: WebPage, _ html: Document) async throws -> [Source] {
        guard page.url.host == site.host, let csrf = html.elements("meta[name=csrf-token]").first?.attrValue("content")
        else { return [] }
        var links = [(String, String)]()
        for chip in html.elements(".provider-row .provider-chip[data-p]").prefix(6) {
            let form = "p=" + chip.attrValue("data-p").encoded
            guard
                let response = try? await PublicWeb.get(
                    "/n", from: page.url, form: form,
                    headers: ["X-CSRF-TOKEN": csrf, "X-Requested-With": "XMLHttpRequest", "Accept": "application/json"])
            else { continue }
            let signed = response.json["x"].text
            guard !signed.isEmpty, let dest = try? await PublicWeb.get("/n/" + signed.encoded, from: page.url) else {
                continue
            }
            if dest.url.host != site.host {
                links.append((dest.url.absoluteString, chip.content))
            } else if let url = try dest.html().elements("a[href]").compactMap({
                PublicWeb.link($0.attrValue("href"), base: dest.url)
            }).first(where: { $0.host != site.host }) {
                links.append((url.absoluteString, chip.content))
            }
        }
        return try await resolveLinks(links, page.url)
    }
    private func catalogLinks(_ page: WebPage, _ ep: Episode?) async throws -> [(String, String)] {
        guard let host = page.url.host,
            ["devideosrc.co", "devideosrc.com", "meinecloud.click", "meinecloud.com"].contains(
                host.replacingOccurrences(of: "www.", with: "")),
            let imdb = page.url.path.captures(#"/(tt\d{5,14})/?$"#).first,
            let token = page.body.captures(#"\btoken\s*:\s*["']([^"']{16,8192})["']"#).first
        else { return [] }
        let response = try await PublicWeb.get(
            "/api/embed-links", from: page.url, json: ["type": ep == nil ? "movie" : "tv", "id": imdb, "token": token])
        var root = response.json
        if let ep {
            guard let season = root["tv"]["seasons"].list.first(where: { $0["season_number"].int == ep.season }),
                let row = season["episodes"].list.first(where: { $0["episode_number"].int == ep.number })
            else { return [] }
            root = row
        }
        return root["sources"].list.map { item in
            let raw = item["url"].text
            return (Data(base64Encoded: raw).map { String(decoding: $0, as: UTF8.self) } ?? raw, item["name"].text)
        }
    }

    func resolveLinks(_ links: [(String, String)], _ base: URL) async throws -> [Source] {
        var gate: Verification?
        var all = [Source]()
        await withTaskGroup(of: ([Source], Verification?).self) { group in
            var seen = Set<URL>()
            for (raw, name) in links {
                guard let url = PublicWeb.link(raw, base: base), seen.insert(url).inserted else { continue }
                group.addTask {
                    do { return (try await unpack(url, name.or(url.host ?? rawValue), base, []), nil) } catch let error
                        as Verification
                    { return ([], error) } catch { return ([], nil) }
                }
                if seen.count == 10 { break }
            }
            for await (items, error) in group {
                all += items
                gate = gate ?? error
            }
        }
        if all.isEmpty, let gate { throw gate }
        return Source.ranked(all)
    }
    private func unpack(_ url: URL, _ name: String, _ ref: URL, _ visited: Set<URL>) async throws -> [Source] {
        try Task.checkCancellation()
        guard !visited.contains(url), visited.count < 5 else { return [] }
        func source(_ address: URL, _ parent: URL) -> Source {
            Source(url: address, provider: rawValue, label: name, ref: parent)
        }
        if Self.playable(url) { return [source(url, ref)] }
        if ["mpd", "webm", "mkv"].contains(url.pathExtension.lowercased()) { return [] }
        let page = try await PublicWeb.get(url.absoluteString, from: ref)
        if page.media || Self.playable(page.url) { return [source(page.url, ref)] }
        let host = page.url.host ?? ""
        let html = try page.html()
        let code = page.url.lastPathComponent
        if [
            "vidara.to", "vidara.so", "vidaraa.cc", "vidwara.site", "vidvara.site", "kinoger.pw", "ano.cx",
            "streamix.so", "stmix.io", "vjobaio.com",
        ].contains(host) {
            let result = try await PublicWeb.get(
                "/api/stream", from: page.url, json: ["filecode": code, "device": "web"])
            if let stream = PublicWeb.link(result.json["streaming_url"].text) { return [source(stream, page.url)] }
        }
        if ["firestream.to", "firestream.site", "frstream.life"].contains(host),
            let node = html.elements("#token-blob").first
        {
            let blob = node.data().or(node.content)
            let result = try await PublicWeb.get(
                "/api/videos/\(code.encoded)/resolve", from: page.url, json: ["blob": blob])
            if let stream = PublicWeb.link(result.json["signedVideoUrl"].text) { return [source(stream, page.url)] }
        }
        var found = html.elements("video[src], video source[src], video[data-src], video source[data-src]").map {
            $0.attrValue("src").or($0.attrValue("data-src"))
        }
        let body = page.body.replacingOccurrences(of: "\\/", with: "/")
        found += body.captures(#"(?i)(?:file|src|hls|mp4|videoUrl|streamUrl|source)["']?\s*[:=]\s*["']([^"'\s]+)"#)
        let media = found.compactMap { raw -> Source? in
            let value = Data(base64Encoded: raw).map { String(decoding: $0, as: UTF8.self) } ?? raw
            guard let u = PublicWeb.link(value, base: page.url), Self.playable(u) else { return nil }
            return source(u, page.url)
        }
        if !media.isEmpty { return media }
        var frames = html.elements("iframe[allowfullscreen], iframe[data-src], iframe[src*=/embed/], iframe[src*=/e/]")
            .map { $0.attrValue("data-src").or($0.attrValue("src")) }
        frames += body.captures(#"location(?:\.href)?\s*=\s*['"]([^'"]+)"#)
        if page.url.path.hasPrefix("/movie/") { frames += try await catalogLinks(page, nil).map(\.0) }
        if frames.isEmpty
            && (!html.elements(".g-recaptcha, .h-captcha, input[type=password]").isEmpty
                || page.url.path.hasSuffix("/login"))
        {
            throw Verification(url: page.url)
        }
        for frame in frames.prefix(4) {
            guard let target = PublicWeb.link(frame, base: page.url) else { continue }
            let next = try await unpack(target, name, page.url, visited.union([url, page.url]))
            if !next.isEmpty { return next }
        }
        return []
    }
    static func playable(_ url: URL) -> Bool {
        ["mp4", "m4v", "m3u8", "mov"].contains(url.pathExtension.lowercased()) || url.path.hasSuffix("/get_video")
    }
}
