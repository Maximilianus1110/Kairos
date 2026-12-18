#if !SWIFT_PACKAGE
import KairosCore
#endif
import Security
import SwiftUI

#if SWIFT_PACKAGE
// The app preview runs inside Swift Playground. Keep its credentials in memory.
enum Vault {
    private static let lock = NSLock()
    private static var values: [String: String] = [:]
    static func get(_ id: String) -> String { lock.withLock { values[id] ?? "" } }
    static func save(_ value: String, as id: String) throws { lock.withLock { values[id] = value } }
}
#else
enum Vault {
    static func query(_ id: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Bundle.main.bundleIdentifier ?? "Kairos",
            kSecAttrAccount as String: id,
        ]
    }
    static func get(_ id: String) -> String {
        var q = query(id)
        q[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess, let data = item as? Data else {
            return ""
        }
        return String(decoding: data, as: UTF8.self)
    }
    static func save(_ value: String, as id: String) throws {
        let q = query(id)
        if value.isEmpty {
            SecItemDelete(q as CFDictionary)
            return
        }
        let fields: [String: Any] = [
            kSecValueData as String: Data(value.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        var status = SecItemUpdate(q as CFDictionary, fields as CFDictionary)
        if status == errSecItemNotFound {
            status = SecItemAdd(q.merging(fields) { _, b in b } as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw Failure("Schlüsselbund nicht verfügbar (\(status)).") }
    }
}
#endif

struct Record: Identifiable, Codable, Hashable {
    let title: Title
    var episode: Episode?
    var position = 0.0
    var duration = 0.0
    var updated = Date()
    var id: String { title.id + (episode?.id ?? "") }
    var fraction: Double { duration > 0 ? min(1, max(0, position / duration)) : 0 }
    var seen: Bool { AppleRules.shared.seen(position: Int64(position * 1000), duration: Int64(duration * 1000)) }
    var resume: Bool { fraction > 0.005 && !seen }
    var next = false
}

struct CollectionState: Codable {
    var saved = [Title]()
    var history = [Record]()
    var changes = [String: Bool]()
    var pending = [String: Record]()
    var recent = [String]()
    var rows = [
        "Weiterschauen", "Vorschläge", "Beliebte Filme", "Beliebte Serien", "Im Kino", "Bestbewertet", "Genres",
    ]
    var hidden = Set<String>()
    var disabled = Set<String>()
    mutating func update(_ record: Record) {
        guard record.duration.isFinite, record.position.isFinite, record.duration > 0, record.position > 0,
            !history.contains(where: { $0.id == record.id && $0.updated > record.updated })
        else { return }
        history.removeAll { $0.id == record.id }
        history.append(record)
        history = Array(history.sorted { $0.updated > $1.updated }.prefix(500))
    }
}

@MainActor final class Library: ObservableObject {
    @Published var configured = false
    @Published var catalogVersion = UUID()
    @Published var loaded = false
    @Published var data: CollectionState {
        didSet {
            do {
                try JSONEncoder().encode(data).write(
                    to: Self.location, options: [.atomic, .completeFileProtectionUnlessOpen])
            } catch { message = "Bibliothek konnte nicht gespeichert werden." }
        }
    }
    @Published var message = ""
    @Published var syncStatus = ""
    @Published var connected = !Vault.get("trakt").isEmpty
    @Published var syncing = false
    @Published var player: Playback?
    @Published var playingFullScreen = false
    @Published var genre: Int = 0
    @Published var tab = 0
    private static let location = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appending(
        path: "library.json")
    init() {
        data =
            (try? JSONDecoder().decode(CollectionState.self, from: Data(contentsOf: Self.location)))
            ?? CollectionState()
    }
    func start() async {
        let token = Vault.get("tmdb")
        if !token.isEmpty {
            try? await Catalog.shared.configure(token)
            configured = true
        }
        loaded = true
        if configured { await sync() }
    }
    func setToken(_ token: String) async throws {
        try await Catalog.shared.configure(token.trimmed, check: true)
        try Vault.save(token.trimmed, as: "tmdb")
        catalogVersion = UUID()
        configured = true
    }
    func toggle(_ title: Title) {
        let remove = data.saved.contains { $0.id == title.id }
        if remove { data.saved.removeAll { $0.id == title.id } } else { data.saved.insert(title, at: 0) }
        if connected {
            data.changes[title.id] = !remove
            Task { await sync() }
        }
    }
    func progress(_ record: Record, event: String) {
        data.update(record)
        guard connected, !event.isEmpty else { return }
        if event != "start" && record.fraction < 0.01 { return }
        data.pending[record.id] = record
        Task { await sendProgress(record, event: event) }
    }
    func continuing() async -> [Record] {
        var visited = Set<String>()
        var items: [Record] = []
        let history = data.history
        for record in history where visited.insert(record.title.id).inserted {
            if Task.isCancelled || items.count >= 20 { break }
            if record.resume {
                items.append(record)
                continue
            }
            guard record.seen, let ep = record.episode,
                let info = try? await Catalog.shared.detail(record.title)
            else { continue }
            for season in info.seasons where season >= ep.season {
                let episodes = (try? await Catalog.shared.episodes(record.title, season)) ?? []
                if let next = episodes.first(where: { episode in
                    episode.aired && (season > ep.season || episode.number > ep.number)
                        && !history.contains {
                            $0.title.id == record.title.id && $0.episode?.id == episode.id && $0.seen
                        }
                }) {
                    items.append(Record(title: record.title, episode: next, next: true))
                    break
                }
            }
        }
        return items
    }
}
