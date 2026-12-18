import Foundation
import Network

// A capability URL for one playback session. Clients can request only URLs that
// were issued by the player or listed in the upstream HLS manifest.
actor MediaRelay {
    private var listener: NWListener?
    private var routes = [String: URL]()
    private var reverse = [URL: String]()
    private var fields = [String: String]()
    private var origin = ""
    private let queue = DispatchQueue(label: "kairos.media")

    func start(_ source: Source, lan: Bool = false) async throws -> URL {
        stop()
        let parameters = NWParameters.tcp
        if !lan { parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any) }
        let server = try NWListener(using: parameters)
        listener = server
        server.newConnectionHandler = { [weak self] connection in
            Task { await self?.receive(connection) }
        }
        server.start(queue: queue)
        for _ in 0..<50 {
            if let port = server.port {
                let host = lan ? Self.wifiIP() : "127.0.0.1"
                guard let host else { throw Failure("Keine WLAN-Adresse gefunden.") }
                origin = "http://\(host):\(port.rawValue)"
                fields = source.headers
                return route(source.url)
            }
            try await Task.sleep(for: .milliseconds(40))
        }
        throw Failure("Lokaler Medienserver konnte nicht starten.")
    }
    func stop() {
        listener?.cancel()
        listener = nil
        routes = [:]
        reverse = [:]
        fields = [:]
    }
    private func route(_ url: URL) -> URL {
        if let path = reverse[url] { return URL(string: origin + path)! }
        let suffix = url.pathExtension.lowercased()
        let path =
            "/" + UUID().uuidString
            + (["mp4", "m4v", "ts", "m3u8", "aac", "vtt", "m4s"].contains(suffix) ? "." + suffix : "")
        reverse[url] = path
        routes[path] = url
        return URL(string: origin + path)!
    }
    private func receive(_ socket: NWConnection) {
        socket.start(queue: queue)
        socket.receive(minimumIncompleteLength: 1, maximumLength: 16384) { data, _, _, _ in
            guard let data else {
                socket.cancel()
                return
            }
            Task { await self.serve(socket, data) }
        }
    }
    private func serve(_ socket: NWConnection, _ data: Data) async {
        defer { socket.cancel() }
        var input = data
        do {
            while input.range(of: Data("\r\n\r\n".utf8)) == nil {
                guard input.count < 16384 else { return }
                let more: Data = try await withCheckedThrowingContinuation { cont in
                    socket.receive(minimumIncompleteLength: 1, maximumLength: 16384) { bytes, _, _, _ in
                        if let bytes {
                            cont.resume(returning: bytes)
                        } else {
                            cont.resume(throwing: URLError(.networkConnectionLost))
                        }
                    }
                }
                input.append(more)
            }
            let lines = String(decoding: input, as: UTF8.self).components(separatedBy: "\r\n")
            let parts = lines[0].split(separator: " ")
            guard parts.count == 3, let target = routes[String(parts[1])] else { return }
            if parts[0] == "OPTIONS" {
                try await send(
                    socket,
                    Data(
                        "HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: Range\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n\r\n"
                            .utf8))
                return
            }
            guard parts[0] == "GET" || parts[0] == "HEAD" else { return }
            try await Task.detached { try PublicWeb.validate(target) }.value
            var request = URLRequest(url: target)
            request.httpMethod = String(parts[0])
            request.allHTTPHeaderFields = fields
            if target.pathExtension != "m3u8", let range = lines.first(where: { $0.lowercased().hasPrefix("range:") }) {
                request.setValue(String(range.dropFirst(6)).trimmed, forHTTPHeaderField: "Range")
            }
            let (bytes, r) = try await PublicWeb.session.bytes(for: request)
            defer { bytes.task.cancel() }
            guard let http = r as? HTTPURLResponse else { return }
            let playlist = target.pathExtension.lowercased() == "m3u8" || (http.mimeType ?? "").contains("mpegurl")
            var head =
                "HTTP/1.1 \(http.statusCode) \(HTTPURLResponse.localizedString(forStatusCode:http.statusCode))\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n"
            var chunk = Data()
            if playlist && parts[0] == "GET" {
                for try await byte in bytes {
                    guard chunk.count < 4_000_000 else { return }
                    chunk.append(byte)
                }
                chunk = Data(rewrite(String(decoding: chunk, as: UTF8.self), base: http.url ?? target).utf8)
                head += "Content-Type: application/vnd.apple.mpegurl\r\nContent-Length: \(chunk.count)\r\n"
            } else {
                for key in ["Content-Length", "Content-Type", "Content-Range", "Accept-Ranges"] {
                    if let value = http.value(forHTTPHeaderField: key) { head += "\(key): \(value)\r\n" }
                }
            }
            try await send(socket, Data((head + "\r\n").utf8))
            if parts[0] == "HEAD" { return }
            if !playlist {
                for try await byte in bytes {
                    chunk.append(byte)
                    if chunk.count >= 65536 {
                        try await send(socket, chunk)
                        chunk.removeAll(keepingCapacity: true)
                    }
                }
            }
            if !chunk.isEmpty { try await send(socket, chunk) }
        } catch { try? await send(socket, Data("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".utf8)) }
    }
    private func send(_ connection: NWConnection, _ data: Data) async throws {
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            connection.send(
                content: data,
                completion: .contentProcessed { error in
                    if let error { done.resume(throwing: error) } else { done.resume() }
                })
        }
    }
    func rewrite(_ text: String, base: URL) -> String {
        text.components(separatedBy: "\n").map { line in
            let trimmed = line.trimmed
            if trimmed.hasPrefix("#") {
                var value = trimmed
                for field in trimmed.captures(#"URI="([^"]+)""#) {
                    let replacement =
                        PublicWeb.link(field, base: base).map { route($0).absoluteString } ?? "about:blank"
                    value = value.replacingOccurrences(of: "URI=\"\(field)\"", with: "URI=\"\(replacement)\"")
                }
                return value
            }
            guard !trimmed.isEmpty else { return "" }
            return PublicWeb.link(trimmed, base: base).map { route($0).absoluteString } ?? "about:blank"
        }.joined(separator: "\n")
    }
    static func wifiIP() -> String? {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0, let head = list else { return nil }
        defer { freeifaddrs(head) }
        var node = list
        while let current = node {
            let item = current.pointee
            node = item.ifa_next
            guard String(cString: item.ifa_name) == "en0", let address = item.ifa_addr,
                address.pointee.sa_family == AF_INET
            else { continue }
            var value = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(
                address, socklen_t(address.pointee.sa_len), &value, socklen_t(value.count), nil, 0, NI_NUMERICHOST) == 0
            {
                return String(cString: value)
            }
        }
        return nil
    }
}
