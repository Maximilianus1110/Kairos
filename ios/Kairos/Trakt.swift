import Foundation

struct TraktLogin: Codable {
    let clientId: String
    let clientSecret: String
    let accessToken: String
    let refreshToken: String
    let expiresAtMs: Int64

    static var current: Self? { try? JSONDecoder().decode(Self.self, from: Data(Vault.get("trakt").utf8)) }
    static func store(_ json: JSON, id: String, secret: String) throws {
        guard !json["access_token"].text.isEmpty else { throw Failure("Trakt-Anmeldung fehlgeschlagen.") }
        let item = Self(clientId: id, clientSecret: secret, accessToken: json["access_token"].text,
                        refreshToken: json["refresh_token"].text,
                        expiresAtMs: Int64((Date().timeIntervalSince1970 + json["expires_in"].double) * 1000))
        try Vault.save(String(decoding: JSONEncoder().encode(item), as: UTF8.self), as: "trakt")
    }
}

actor Trakt {
    static let shared = Trakt()
    struct Status: LocalizedError {
        let code: Int
        var errorDescription: String? { "Trakt meldet Fehler \(code)." }
    }
    private var refreshing: Task<Void, Error>?
    private func call(_ path: String, _ id: String, _ body: [String: Any]? = nil, token: String = "") async throws -> JSON {
        guard let url = URL(string: "https://api.trakt.tv/" + path) else { throw URLError(.badURL) }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue(id, forHTTPHeaderField: "trakt-api-key")
        request.setValue("2", forHTTPHeaderField: "trakt-api-version")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !token.isEmpty { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.httpMethod = "POST"
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200...299).contains(code) else { throw Status(code: code) }
        return data.isEmpty ? JSON(nil) : try JSON.parse(data)
    }
    func code(_ id: String) async throws -> JSON { try await call("oauth/device/code", id, ["client_id":id]) }
    func connect(_ response: JSON, id: String, secret: String) async throws {
        var wait = max(2, response["interval"].int)
        let deadline = Date().addingTimeInterval(response["expires_in"].double)
        while Date() < deadline {
            try await Task.sleep(for: .seconds(wait))
            do {
                let json = try await call("oauth/device/token", id, ["code":response["device_code"].text,
                    "client_id":id, "client_secret":secret])
                try Task.checkCancellation()
                try TraktLogin.store(json, id: id, secret: secret)
                return
            } catch let error as Status where error.code == 400 || error.code == 429 {
                if error.code == 429 { wait += 2 }
            }
        }
        throw Failure("Code abgelaufen. Bitte erneut verbinden.")
    }
    func disconnect() async {
        guard let login = TraktLogin.current else { return }
        try? Vault.save("", as: "trakt")
        _ = try? await call("oauth/revoke", login.clientId, ["token":login.accessToken,
            "client_id":login.clientId, "client_secret":login.clientSecret])
    }
    func api(_ path: String, _ body: [String: Any]? = nil, retry: Bool = true) async throws -> JSON {
        guard let login = TraktLogin.current else { throw Failure("Trakt ist getrennt.") }
        do {
            if retry && login.expiresAtMs < Int64((Date().timeIntervalSince1970 + 60) * 1000) { throw Status(code:401) }
            return try await call(path, login.clientId, body, token: login.accessToken)
        } catch let error as Status where error.code == 401 && retry {
            if refreshing == nil {
                refreshing = Task {
                    defer { refreshing = nil }
                    guard TraktLogin.current?.accessToken == login.accessToken else { return }
                    let data = try await call("oauth/token", login.clientId, [
                        "grant_type":"refresh_token","refresh_token":login.refreshToken,
                        "client_id":login.clientId,"client_secret":login.clientSecret,
                        "redirect_uri":"urn:ietf:wg:oauth:2.0:oob"])
                    if TraktLogin.current?.accessToken == login.accessToken {
                        try TraktLogin.store(data, id: login.clientId, secret: login.clientSecret)
                    }
                }
            }
            try await refreshing?.value
            return try await api(path, body, retry:false)
        }
    }
}

extension Library {
    func sendProgress(_ record: Record, event: String) async {
        var payload: [String: Any] = ["progress":record.fraction * 100]
        let media = ["ids":["tmdb":record.title.tmdb]]
        if let episode = record.episode {
            payload["show"] = media
            payload["episode"] = ["season":episode.season, "number":episode.number]
        } else { payload["movie"] = media }
        do {
            _ = try await Trakt.shared.api("scrobble/" + event, payload)
            if data.pending[record.id] == record { data.pending[record.id] = nil }
        } catch { syncStatus = error.localizedDescription }
    }

    func sync() async {
        guard connected, !syncing else { return }
        syncing = true
        defer { syncing = false }
        let api = Trakt.shared
        do {
            for (id, added) in data.changes {
                guard let number = Int(id.split(separator: "/").last ?? "") else { continue }
                let body = [id.hasPrefix("tv/") ? "shows" : "movies":[["ids":["tmdb":number]]]]
                _ = try await api.api(added ? "sync/watchlist" : "sync/watchlist/remove", body)
                if data.changes[id] == added { data.changes[id] = nil }
            }
            let remote = try await api.api("sync/watchlist")
            let playback = try await api.api("sync/playback")
            let history = try await api.api("sync/history?limit=100")
            var known = Dictionary(data.saved.map { ($0.id, $0) }, uniquingKeysWith: { first,_ in first })
            var saved = [Title]()
            var updates = [Record]()
            let iso = ISO8601DateFormatter()
            iso.formatOptions = [.withInternetDateTime,.withFractionalSeconds]
            for (index, group) in [remote,playback,history].enumerated() {
                for row in group.list {
                    let isMovie = row["type"].text == "movie"
                    let media = row[isMovie ? "movie" : "show"]
                    let number = media["ids"]["tmdb"].int
                    guard number > 0 else { continue }
                    var title = Title(tmdb:number,series:!isMovie,name:media["title"].text,year:media["year"].text)
                    title = known[title.id] ?? title
                    if index == 0 {
                        if title.poster.isEmpty, let item = try? await Catalog.shared.detail(title) { title = item.item }
                        known[title.id] = title
                        saved.append(title)
                        continue
                    }
                    let ep = row["episode"]
                    let episode = isMovie ? nil : Episode(season:ep["season"].int, number:ep["number"].int, name:ep["title"].text)
                    let date = row[index == 1 ? "paused_at" : "watched_at"].text
                    guard let time = iso.date(from: date) ?? ISO8601DateFormatter().date(from: date) else { continue }
                    updates.append(Record(title:title,episode:episode,position:index == 1 ? row["progress"].double : 100,
                                          duration:100,updated:time))
                }
            }
            guard connected else { return }
            var merged = data
            merged.saved = (data.saved.filter { data.changes[$0.id] == true } + saved.filter { data.changes[$0.id] != false }).unique()
            for item in updates {
                merged.update(item)
                if let pending = merged.pending[item.id], pending.updated <= item.updated { merged.pending[item.id] = nil }
            }
            data = merged
            for record in data.pending.values { await sendProgress(record,event:"stop") }
            if data.pending.isEmpty { syncStatus = "Synchronisiert · " + Date().formatted(date: .omitted,time: .shortened) }
        } catch { syncStatus = error.localizedDescription }
    }
}
