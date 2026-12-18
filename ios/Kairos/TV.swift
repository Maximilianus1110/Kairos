import SwiftUI
import VisionKit

enum LAN {
    static func privateIP(_ text: String) -> Bool {
        let pieces = text.components(separatedBy: ".")
        let bytes = pieces.compactMap(UInt8.init)
        guard bytes.count == 4, bytes.map({ String($0) }) == pieces else { return false }
        return bytes[0] == 10 || (bytes[0] == 192 && bytes[1] == 168)
            || (bytes[0] == 172 && (16...31).contains(bytes[1]))
    }
    static func setup(_ text: String) -> URL? {
        guard let c = URLComponents(string: text.trimmed), c.scheme == "http", let host = c.host,
            privateIP(host), c.user == nil, c.password == nil, let port = c.port, (1024...65535).contains(port),
            c.percentEncodedPath.range(of: #"^/s/[a-z0-9]{4,16}$"#, options: .regularExpression) != nil
        else { return nil }
        return URL(string: "http://\(host):\(port)\(c.path)/api")
    }
    final class NoRedirect: NSObject, URLSessionTaskDelegate {
        func urlSession(
            _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
            newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
        ) { completionHandler(nil) }
    }
    static func send(_ body: [String: Any], to url: URL) async throws -> JSON {
        guard privateIP(url.host ?? ""), url.scheme == "http" else { throw Failure("Kein lokales TV-Gerät.") }
        var req = URLRequest(url: url, timeoutInterval: 8)
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpMethod = "POST"
        req.httpBody = try JSONSerialization.data(withJSONObject: body)
        let session = URLSession(configuration: .ephemeral, delegate: NoRedirect(), delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        let (data, response) = try await session.data(for: req)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else {
            throw Failure("Der Fernseher hat die Anfrage abgelehnt.")
        }
        return (try? JSON.parse(data)) ?? JSON(nil)
    }
}

final class TVFinder: NSObject, ObservableObject, NetServiceBrowserDelegate, NetServiceDelegate {
    private let browser = NetServiceBrowser()
    private var services = [NetService]()
    @Published var devices = [String: URL]()
    func start() {
        browser.delegate = self
        browser.searchForServices(ofType: "_kairos-cast._tcp.", inDomain: "local.")
    }
    func stop() {
        browser.stop()
        services.forEach { $0.stop() }
        services.removeAll()
    }
    func netServiceBrowser(_ browser: NetServiceBrowser, didFind service: NetService, moreComing: Bool) {
        services.append(service)
        service.delegate = self
        service.resolve(withTimeout: 5)
    }
    func netServiceBrowser(_ browser: NetServiceBrowser, didRemove service: NetService, moreComing: Bool) {
        devices.removeValue(forKey: service.name)
    }
    func netServiceDidResolveAddress(_ sender: NetService) {
        for data in sender.addresses ?? [] where data.count >= MemoryLayout<sockaddr_in>.size {
            let address = data.withUnsafeBytes { $0.loadUnaligned(as: sockaddr_in.self) }
            guard address.sin_family == AF_INET else { continue }
            let host = String(cString: inet_ntoa(address.sin_addr))
            if LAN.privateIP(host) && (1024...65535).contains(sender.port) {
                devices[sender.name] = URL(string: "http://\(host):\(sender.port)/cast/play")
            }
        }
    }
}

struct TVPicker: View {
    @ObservedObject var session: Playback
    @StateObject private var finder = TVFinder()
    @Environment(\.dismiss) var dismiss
    @State private var message = ""
    var body: some View {
        NavigationStack {
            List {
                Text(
                    "Öffne Kairos TV im selben WLAN. Tippe auf dein Gerät, um Titel, Abspielposition und Quellen über das lokale Netzwerk zu senden."
                )
                if finder.devices.isEmpty { ProgressView("Suche Fernseher …") }
                ForEach(finder.devices.keys.sorted(), id: \.self) { name in
                    Button("An \(name) senden") {
                        guard let url = finder.devices[name], let current = session.current else { return }
                        Task {
                            let sources = ([current] + session.list).unique().map { item -> [String: Any] in
                                [
                                    "id": item.id, "label": item.name, "mimeType": item.mime, "url": item.id,
                                    "headers": item.headers,
                                ]
                            }
                            do {
                                _ = try await LAN.send(
                                    [
                                        "title": session.record.title.name,
                                        "subtitle": session.record.episode?.id ?? "",
                                        "positionMs": Int(session.record.position * 1000), "sources": sources,
                                    ], to: url)
                                if session.playing { session.toggle() }
                                dismiss()
                            } catch { message = error.localizedDescription }
                        }
                    }
                }
                Text(message)
            }.navigationTitle("Kairos TV").toolbar { Button("Schließen") { dismiss() } }
        }.onAppear { finder.start() }.onDisappear { finder.stop() }
    }
}

struct QRScanner: UIViewControllerRepresentable {
    let found: (String) -> Void
    class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let callback: (String) -> Void
        init(_ callback: @escaping (String) -> Void) { self.callback = callback }
        func dataScanner(
            _ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]
        ) {
            for item in addedItems {
                if case .barcode(let code) = item, let payload = code.payloadStringValue {
                    dataScanner.stopScanning()
                    callback(payload)
                    return
                }
            }
        }
    }
    func makeCoordinator() -> Coordinator { Coordinator(found) }
    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])])
        scanner.delegate = context.coordinator
        DispatchQueue.main.async { try? scanner.startScanning() }
        return scanner
    }
    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {}
}

struct TVSetup: View {
    @EnvironmentObject var library: Library
    @State private var input = ""
    @State private var scanning = false
    @State private var tmdb = false
    @State private var trakt = false
    @State private var message = ""
    @State private var confirm = false
    var body: some View {
        Form {
            Section("Kairos TV im WLAN") {
                if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    Button("QR-Code scannen") { scanning = true }
                }
                TextField("Lokale TV-Setup-URL", text: $input).autocorrectionDisabled().textInputAutocapitalization(
                    .never)
            }
            Section("Einstellungen übertragen") {
                Toggle("TMDB-Token einschließen", isOn: $tmdb)
                if library.connected { Toggle("Trakt-Zugang einschließen", isOn: $trakt) }
                Text(
                    "Kairos TV empfängt diese Daten unverschlüsselt im lokalen WLAN. Verwende nur ein vertrauenswürdiges Netz. Browser-Anmeldungen bleiben auf diesem Gerät."
                )
                .font(.footnote)
                Button("Übertragen") { confirm = true }.disabled(LAN.setup(input) == nil)
                Text(message)
            }
        }.navigationTitle("TV einrichten")
            .sheet(isPresented: $scanning) {
                QRScanner { code in
                    input = code
                    scanning = false
                }
            }
            .confirmationDialog(
                "An \(LAN.setup(input)?.host ?? "") senden?", isPresented: $confirm, titleVisibility: .visible
            ) {
                Button("Jetzt senden") { Task { await send() } }
            }
    }
    func send() async {
        guard let url = LAN.setup(input) else { return }
        let d = UserDefaults.standard
        var body: [String: Any] = [
            "autoPlayNext": d.object(forKey: "autoplay") as? Bool ?? true,
            "nightMode": d.bool(forKey: "night"), "playbackSpeed": d.object(forKey: "speed") as? Double ?? 1,
            "dnsMode": (d.string(forKey: "dns") ?? "Cloudflare").uppercased(),
            "sourceSelectionMode": d.bool(forKey: "ask") ? "ALWAYS_ASK" : "AUTO_PLAY",
            "disabledProviderIds": Array(library.data.disabled),
        ]
        if tmdb { body["tmdbToken"] = Vault.get("tmdb") }
        do {
            if trakt, let login = TraktLogin.current {
                body["traktCredentials"] = try JSONSerialization.jsonObject(with: JSONEncoder().encode(login))
            }
            let answer = try await LAN.send(body, to: url)
            message = answer["messages"].list.map(\.text).joined(separator: "\n").or(
                answer["ok"].flag ? "Übertragen" : "Übertragung fehlgeschlagen")
        } catch { message = error.localizedDescription }
    }
}
