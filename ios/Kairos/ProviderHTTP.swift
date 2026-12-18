import Foundation
import Network
import SwiftSoup

enum ResolverDNS: String, CaseIterable {
    case cloudflare = "Cloudflare"
    case google = "Google"
    case quad9 = "Quad9"
    case system = "System"
    func apply() {
        let context = NWParameters.PrivacyContext.default
        let host: String
        let servers: [String]
        switch self {
        case .cloudflare:
            host = "cloudflare-dns.com"
            servers = ["1.1.1.1", "1.0.0.1"]
        case .google:
            host = "dns.google"
            servers = ["8.8.8.8", "8.8.4.4"]
        case .quad9:
            host = "dns.quad9.net"
            servers = ["9.9.9.9", "149.112.112.112"]
        case .system:
            context.requireEncryptedNameResolution(false, fallbackResolver: nil)
            return
        }
        let endpoints = servers.map { NWEndpoint.hostPort(host: NWEndpoint.Host($0), port: 443) }
        let resolver = NWParameters.PrivacyContext.ResolverConfiguration.https(
            URL(string: "https://\(host)/dns-query")!, serverAddresses: endpoints)
        context.requireEncryptedNameResolution(true, fallbackResolver: resolver)
    }
}

struct Verification: Error, Identifiable {
    var url: URL
    var id: String { url.absoluteString }
}

struct WebPage {
    var url: URL
    var body: String
    var media = false
    var json: JSON { (try? JSON.parse(Data(body.utf8))) ?? JSON(nil) }
    func html() throws -> Document { try SwiftSoup.parse(body, url.absoluteString) }
}

extension Element {
    func attrValue(_ key: String) -> String { (try? attr(key)) ?? "" }
    func elements(_ query: String) -> [Element] { (try? select(query).array()) ?? [] }
    var content: String { (try? text()) ?? "" }
}

final class PublicWeb: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    static let shared = PublicWeb()
    static let agent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1"
    static let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 11
        config.httpCookieStorage = .shared
        return URLSession(configuration: config, delegate: PublicWeb.shared, delegateQueue: nil)
    }()
    static func link(_ raw: String, base: URL? = nil) -> URL? {
        let value = raw.trimmed.replacingOccurrences(of: "\\/", with: "/").replacingOccurrences(of: "&amp;", with: "&")
        guard !value.isEmpty, let url = URL(string: value, relativeTo: base)?.absoluteURL,
            url.scheme?.lowercased() == "https", url.user == nil, url.password == nil,
            [443, 2053, 2083, 2087, 2096, 4443, 8443].contains(url.port ?? 443),
            let host = url.host?.lowercased(), host.contains("."), !host.hasSuffix(".local"),
            host.last?.isLetter == true, !host.contains(":"), !host.contains("youtube."), !host.contains("youtu.be")
        else { return nil }
        return url
    }
    static func validate(_ url: URL) throws {
        guard link(url.absoluteString) != nil, let host = url.host else { throw URLError(.badURL) }
        var result: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, nil, nil, &result) == 0, let head = result else { throw URLError(.cannotFindHost) }
        defer { freeaddrinfo(head) }
        var entry = result
        while let current = entry {
            let item = current.pointee
            entry = item.ai_next
            guard let addr = item.ai_addr else { throw URLError(.badURL) }
            if item.ai_family == AF_INET {
                let n = UInt32(bigEndian: UnsafeRawPointer(addr).load(as: sockaddr_in.self).sin_addr.s_addr)
                guard ![0, 10, 127].contains(n >> 24), n >> 24 < 224, n >> 20 != 0xac1,
                    ![0xc0a8, 0xa9fe].contains(n >> 16), n >> 22 != 0x191
                else { throw URLError(.badURL) }
            } else if item.ai_family == AF_INET6 {
                var ip = UnsafeRawPointer(addr).load(as: sockaddr_in6.self).sin6_addr
                let global = withUnsafeBytes(of: &ip) { ($0[0] & 0xe0) == 0x20 }
                guard global else { throw URLError(.badURL) }
            } else {
                throw URLError(.badURL)
            }
        }
    }
    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
    ) {
        guard let url = request.url, (try? Self.validate(url)) != nil else {
            completionHandler(nil)
            return
        }
        if url.host != response.url?.host && (request.httpMethod != "GET" || request.httpBody != nil) {
            completionHandler(nil)
            return
        }
        var next = request
        if url.host != response.url?.host {
            for field in ["Cookie", "Authorization", "X-CSRF-TOKEN", "Referer"] {
                next.setValue(nil, forHTTPHeaderField: field)
            }
        }
        completionHandler(next)
    }
    #if DEBUG
        @TaskLocal static var fixture: (@Sendable (URL) throws -> WebPage)?
    #endif

    static func get(
        _ raw: String, from base: URL? = nil, form: String? = nil, json: [String: Any]? = nil,
        headers: [String: String] = [:]
    ) async throws -> WebPage {
        guard let url = link(raw, base: base) else { throw URLError(.badURL) }
        #if DEBUG
            if let fixture { return try fixture(url) }
        #endif
        try validate(url)
        var req = URLRequest(url: url)
        req.setValue(agent, forHTTPHeaderField: "User-Agent")
        if let base { req.setValue(base.absoluteString, forHTTPHeaderField: "Referer") }
        if let form {
            req.httpMethod = "POST"
            req.httpBody = Data(form.utf8)
            req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        }
        if let json {
            req.httpMethod = "POST"
            req.httpBody = try JSONSerialization.data(withJSONObject: json)
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        headers.forEach { req.setValue($0.value, forHTTPHeaderField: $0.key) }
        let (bytes, response) = try await session.bytes(for: req)
        defer { bytes.task.cancel() }
        guard let final = response.url, let http = response as? HTTPURLResponse else {
            throw URLError(.badServerResponse)
        }
        if [401, 403, 429, 503].contains(http.statusCode) { throw Verification(url: final) }
        guard (200...299).contains(http.statusCode) else { throw Failure("HTTP \(http.statusCode)") }
        let mime = response.mimeType ?? ""
        if mime.hasPrefix("video/") || mime.contains("mpegurl") { return WebPage(url: final, body: "", media: true) }
        var data = Data()
        for try await byte in bytes {
            data.append(byte)
            if data.count > 5_000_000 { throw URLError(.dataLengthExceedsMaximum) }
        }
        let body = String(decoding: data, as: UTF8.self)
        if body.contains("cf-chl-") || body.contains("ddos-guard/js-challenge") { throw Verification(url: final) }
        return WebPage(url: final, body: body, media: body.hasPrefix("#EXTM3U"))
    }
}
