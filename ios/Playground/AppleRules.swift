import Foundation

// Swift Playground cannot link the Kotlin/Native framework. Use conservative
// matching in the preview and keep the regular iPhone/iPad app on the KMP core.
struct AppleRules {
    static let shared = AppleRules()

    func seen(position: Int64, duration: Int64) -> Bool {
        duration > 0 && Double(position) / Double(duration) >= 0.8
    }

    private func key(_ value: String) -> String {
        let numbers = ["ii": "2", "two": "2", "zwei": "2", "iii": "3", "three": "3", "drei": "3"]
        let value = value.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "de"))
            .replacingOccurrences(of: #"\([^)]*\)|\[[^\]]*\]"#, with: " ", options: .regularExpression)
        var words = value.split { !$0.isLetter && !$0.isNumber }.map(String.init)
        if let first = words.first, ["the", "der", "die", "das", "eine", "ein"].contains(first) { words.removeFirst() }
        return words.filter { !["teil", "part", "kapitel", "chapter", "hd", "1080p", "720p"].contains($0) }
            .map { numbers[$0] ?? $0 }.joined(separator: " ")
    }

    func queries(title: String, original: String) -> [String] {
        let names = [title, original].map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        var keys = Set<String>()
        let short = names.compactMap { $0.components(separatedBy: ":").first }.filter { $0.count >= 3 }
        return Array((names + short).filter { !$0.isEmpty && keys.insert(key($0)).inserted }.prefix(2))
    }

    func matches(
        title: String, original: String, year: String, imdb: String,
        name: String, date: String, candidateImdb: String, series: Bool
    ) -> Bool {
        if imdb.hasPrefix("tt"), candidateImdb.hasPrefix("tt") { return imdb == candidateImdb }
        if !series, let target = Int(year.prefix(4)), let found = Int(date.prefix(4)), abs(target - found) > 1 {
            return false
        }
        let candidate = key(name)
        return !candidate.isEmpty && [key(title), key(original)].contains(candidate)
    }

    func rank(urls: [String], names: [String], labels: [String]) -> [String] {
        var seen = Set<String>()
        func score(_ i: Int) -> Int {
            let german = labels[i].range(of: "deutsch|german|gerdub", options: [.regularExpression, .caseInsensitive])
            return (german == nil ? 0 : 2) + (urls[i].lowercased().contains(".m3u8") ? 1 : 0)
        }
        return urls.indices.filter { seen.insert(urls[$0]).inserted }
            .sorted { score($0) > score($1) }.map { urls[$0] }
    }

    func netzkino(path: String) -> String? {
        let parts = path.components(separatedBy: "/")
        guard !path.hasPrefix("series:"), !path.contains("\\"), path.rangeOfCharacter(from: .controlCharacters) == nil,
            parts.allSatisfy({ !["", ".", "..", "plus"].contains($0.trimmingCharacters(in: .whitespaces).lowercased()) })
        else { return nil }
        var url = URLComponents()
        url.scheme = "https"
        url.host = "pmd.netzkino-seite.netzkino.de"
        url.path = "/" + path + (path.lowercased().hasSuffix(".mp4") ? "" : ".mp4")
        return url.string
    }
}
