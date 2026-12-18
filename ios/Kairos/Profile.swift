import SwiftUI
import WebKit

struct Profile: View {
    @EnvironmentObject var library: Library
    @State private var token = false
    @State private var browser: Provider?
    @State private var connected = Set<Provider>()
    @AppStorage("autoplay") var autoplay = true
    @AppStorage("night") var night = false
    @AppStorage("ask") var ask = false
    @AppStorage("dns") var dns = ResolverDNS.cloudflare.rawValue
    @AppStorage("speed") var speed = 1.0
    var body: some View {
        List {
            Section("Zugänge") {
                Button("TMDB-Token ändern") { token = true }
                NavigationLink {
                    TraktSettings()
                } label: {
                    LabeledContent("Trakt", value: library.connected ? "Verbunden" : "Verbinden")
                }
                #if !SWIFT_PACKAGE
                NavigationLink("Kairos TV einrichten") { TVSetup() }
                #endif
            }
            Section("Wiedergabe") {
                Toggle("Nächste Folge automatisch starten", isOn: $autoplay)
                Toggle("Immer zuerst Quelle wählen", isOn: $ask)
                Toggle("Nachtmodus · Lautstärke begrenzen", isOn: $night)
                Picker("Tempo", selection: $speed) {
                    ForEach([0.75, 1, 1.25, 1.5, 1.75, 2], id: \.self) { value in
                        Text(String(format: "%.2f×", value)).tag(value)
                    }
                }
                Picker("DNS", selection: $dns) {
                    ForEach(ResolverDNS.allCases, id: \.rawValue) { d in Text(d.rawValue).tag(d.rawValue) }
                }.onChange(of: dns) { _, value in ResolverDNS(rawValue: value)?.apply() }
            }
            Section("Anbieter-Konten") {
                ForEach(Provider.allCases.filter(\.account)) { p in
                    Button(p.rawValue + " · Anmeldung öffnen") { browser = p }
                    if connected.contains(p) {
                        Button("Sitzung für \(p.rawValue) entfernen", role: .destructive) { clear(p) }
                    }
                }
            }
            Section("Anbieter") {
                ForEach(Provider.allCases) { provider in
                    Toggle(
                        provider.rawValue,
                        isOn: Binding(
                            get: { !library.data.disabled.contains(provider.id) },
                            set: { active in
                                if active {
                                    library.data.disabled.remove(provider.id)
                                } else {
                                    library.data.disabled.insert(provider.id)
                                }
                            }))
                }
            }
            Section("Kairos für iOS") {
                Link(
                    "Builds und Updates ↗",
                    destination: URL(string: "https://github.com/Maximilianus1110/Kairos/actions/workflows/ios.yml")!)
                Link(
                    "Quellcode · GPLv3 ↗",
                    destination: URL(string: "https://github.com/Maximilianus1110/Kairos/tree/feature/ios-ipados")!)
                Text("This product uses the TMDB API but is not endorsed or certified by TMDB.").font(.caption)
                    .foregroundStyle(Color.dim)
            }
        }.scrollContentBackground(.hidden).navigationTitle("Profil").tint(.brand)
            .onAppear { updateCookies() }
            .sheet(isPresented: $token) { TokenSetup() }
            .sheet(item: $browser) { p in Browser(url: URL(string: p.base + "/login")!) { updateCookies() } }
    }
    func updateCookies() {
        connected = Set(
            Provider.allCases.filter { provider in
                HTTPCookieStorage.shared.cookies?.contains { Browser.belongs($0, to: provider.site.host) } == true
            })
    }
    func clear(_ p: Provider) {
        let jar = HTTPCookieStorage.shared
        for cookie in jar.cookies ?? [] where Browser.belongs(cookie, to: p.site.host) { jar.deleteCookie(cookie) }
        let web = WKWebsiteDataStore.default().httpCookieStore
        web.getAllCookies { cookies in
            for cookie in cookies where Browser.belongs(cookie, to: p.site.host) { web.delete(cookie) }
        }
        updateCookies()
    }
}

struct TraktSettings: View {
    @EnvironmentObject var library: Library
    @State var id = ""
    @State var secret = ""
    @State var code = ""
    @State var message = ""
    @State private var login: Task<Void, Never>?
    var body: some View {
        Form {
            if library.connected {
                Text(library.syncStatus.or("Verbunden"))
                Button("Jetzt synchronisieren") { Task { await library.sync() } }.disabled(library.syncing)
                Button("Verbindung trennen", role: .destructive) {
                    Task {
                        library.connected = false
                        library.data.changes = [:]
                        library.data.pending = [:]
                        await Trakt.shared.disconnect()
                    }
                }
            } else {
                Link("Eigene Trakt-App erstellen ↗", destination: URL(string: "https://trakt.tv/oauth/applications")!)
                TextField("Client-ID", text: $id).textInputAutocapitalization(.never).autocorrectionDisabled()
                SecureField("Client-Secret", text: $secret)
                Button("Gerätecode anfordern") {
                    login = Task {
                        defer {
                            login = nil
                            code = ""
                        }
                        do {
                            message = ""
                            let response = try await Trakt.shared.code(id.trimmed)
                            code = response["user_code"].text
                            try await Trakt.shared.connect(response, id: id.trimmed, secret: secret.trimmed)
                            library.connected = true
                            for item in library.data.saved { library.data.changes[item.id] = true }
                            await library.sync()
                        } catch { if !Task.isCancelled { message = error.localizedDescription } }
                    }
                }.disabled(id.trimmed.isEmpty || login != nil)
                if !code.isEmpty {
                    Text(code).font(.title.monospaced()).textSelection(.enabled)
                    Link(
                        "Code auf trakt.tv/activate eingeben ↗", destination: URL(string: "https://trakt.tv/activate")!)
                    ProgressView("Warte auf Bestätigung …")
                }
                if !message.isEmpty { Text(message).foregroundStyle(.orange) }
            }
        }.navigationTitle("Trakt").onDisappear { login?.cancel() }
    }
}
