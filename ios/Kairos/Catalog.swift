import Foundation

struct JSON {
    let raw: Any
    init(_ raw: Any?) { self.raw = raw ?? NSNull() }
    static func parse(_ data: Data) throws -> JSON { JSON(try JSONSerialization.jsonObject(with: data)) }
    subscript(_ key: String) -> JSON { JSON((raw as? [String: Any])?[key]) }
    var list: [JSON] { (raw as? [Any] ?? []).map { JSON($0) } }
    var text: String { raw as? String ?? (raw as? NSNumber)?.stringValue ?? "" }
    var int: Int { Int(text) ?? 0 }
    var double: Double { Double(text) ?? 0 }
    var flag: Bool { (raw as? Bool) ?? (int == 1) }
}
extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var encoded: String {
        addingPercentEncoding(
            withAllowedCharacters: CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))) ?? ""
    }
    func or(_ other: String) -> String { isEmpty ? other : self }
    func captures(_ regex: String) -> [String] {
        guard
            let pattern = try? NSRegularExpression(
                pattern: regex, options: [.caseInsensitive, .dotMatchesLineSeparators])
        else { return [] }
        return pattern.matches(in: self, range: NSRange(startIndex..., in: self)).compactMap { match in
            guard let r = Range(match.range(at: match.numberOfRanges > 1 ? 1 : 0), in: self) else { return nil }
            return String(self[r])
        }
    }
}

struct Failure: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}

struct Title: Codable, Hashable, Identifiable {
    let tmdb: Int
    let series: Bool
    var name: String
    var original = ""
    var year = ""
    var synopsis = ""
    var poster = ""
    var backdrop = ""
    var genres: [Int] = []
    var imdb = ""
    var rating = 0.0
    var kind: String { series ? "tv" : "movie" }
    var id: String { "\(kind)/\(tmdb)" }

    static func read(_ row: JSON, series: Bool) -> Title? {
        let type = row["media_type"].text
        let tv = type.isEmpty ? series : type == "tv"
        let name = row[tv ? "name" : "title"].text
        guard row["id"].int > 0, !name.isEmpty, type != "person" else { return nil }
        return Title(
            tmdb: row["id"].int, series: tv, name: name,
            original: row[tv ? "original_name" : "original_title"].text,
            year: String(row[tv ? "first_air_date" : "release_date"].text.prefix(4)),
            synopsis: row["overview"].text, poster: row["poster_path"].text,
            backdrop: row["backdrop_path"].text,
            genres: row["genre_ids"].list.map(\.int) + row["genres"].list.map { $0["id"].int },
            imdb: row["external_ids"]["imdb_id"].text.or(row["imdb_id"].text),
            rating: row["vote_average"].double)
    }
}

struct Episode: Codable, Hashable, Identifiable {
    let season: Int
    let number: Int
    var name = ""
    var still = ""
    var date = ""
    var id: String { "S\(season) E\(number)" }
    var aired: Bool { date.isEmpty || date <= String(Date().ISO8601Format().prefix(10)) }
}
struct Detail {
    var item: Title
    var seasons: [Int]
    var people: [String]
    var similar: [Title]
    var trailer: URL?
    var genres: [String]
    var runtime: Int
}

actor Catalog {
    static let shared = Catalog()
    private var token = ""
    private var cache = [String: (Date, JSON)]()
    func configure(_ value: String, check: Bool = false) async throws {
        if check { _ = try await request("configuration", credential: value) }
        token = value
        cache.removeAll()
    }
    private func request(_ path: String, credential: String) async throws -> JSON {
        guard !credential.isEmpty else { throw Failure("Bitte richte TMDB ein.") }
        var link = "https://api.themoviedb.org/3/" + path + (path.contains("?") ? "&" : "?") + "language=de-DE"
        let key = credential.count == 32 && credential.allSatisfy(\.isHexDigit)
        if key { link += "&api_key=" + credential.encoded }
        guard let url = URL(string: link) else { throw URLError(.badURL) }
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        if !key { req.setValue("Bearer " + credential, forHTTPHeaderField: "Authorization") }
        let (data, response) = try await URLSession.shared.data(for: req)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if status == 401 || status == 403 { throw Failure("TMDB-Zugang ungültig. Bitte prüfe deinen Token.") }
        guard status == 200 else { throw Failure("TMDB antwortet mit Fehler \(status).") }
        return try JSON.parse(data)
    }
    func get(_ path: String) async throws -> JSON {
        if let (date, json) = cache[path], date.timeIntervalSinceNow > -600 { return json }
        let credential = token
        let json = try await request(path, credential: credential)
        guard token == credential else { throw CancellationError() }
        if cache.count > 120 { cache.removeAll() }
        cache[path] = (Date(), json)
        return json
    }
    func titles(_ path: String, page: Int = 1) async throws -> [Title] {
        let json = try await get(path + (path.contains("?") ? "&" : "?") + "page=\(page)")
        let tv = path.contains("/tv") || path.hasPrefix("tv/")
        return json["results"].list.compactMap { Title.read($0, series: tv) }
    }
    func detail(_ title: Title) async throws -> Detail {
        let json = try await get(title.id + "?append_to_response=credits,videos,similar,external_ids")
        let key = json["videos"]["results"].list.first {
            $0["site"].text == "YouTube" && $0["type"].text == "Trailer"
        }?["key"].text
        return Detail(
            item: Title.read(json, series: title.series) ?? title,
            seasons: json["seasons"].list.map { $0["season_number"].int }.filter { $0 > 0 }.sorted(),
            people: json["credits"]["cast"].list.prefix(12).map { $0["name"].text },
            similar: json["similar"]["results"].list.compactMap { Title.read($0, series: title.series) },
            trailer: key.flatMap { URL(string: "https://www.youtube.com/watch?v=" + $0.encoded) },
            genres: json["genres"].list.map { $0["name"].text }, runtime: json["runtime"].int)
    }
    func episodes(_ title: Title, _ season: Int) async throws -> [Episode] {
        let data = try await get(title.id + "/season/\(season)")
        return data["episodes"].list.map {
            Episode(
                season: season, number: $0["episode_number"].int, name: $0["name"].text,
                still: $0["still_path"].text, date: $0["air_date"].text)
        }
    }
}

extension Array where Element: Identifiable {
    func unique() -> Self {
        var ids = Set<Element.ID>()
        return filter { ids.insert($0.id).inserted }
    }
}
