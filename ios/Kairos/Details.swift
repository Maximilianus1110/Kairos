import SwiftUI
import WebKit

struct Details: View {
    let title: Title
    var requested: Episode?
    @EnvironmentObject var library: Library
    @Environment(\.horizontalSizeClass) var size
    @State private var info: Detail?
    @State private var error = ""
    @State private var season = 0
    @State private var episodes = [Episode]()
    @State private var loading = false
    @State private var sheet: Record?
    @State private var pending: (Record, [Source])?
    var item: Title { info?.item ?? title }
    var listed: Bool { library.data.saved.contains { $0.id == item.id } }
    var selected: Episode? {
        let playable = episodes.filter(\.aired)
        if let requested, let exact = playable.first(where: { $0.id == requested.id }) { return exact }
        return playable.first { progress($0)?.resume == true } ?? playable.first { progress($0)?.seen != true }
            ?? playable.first
    }
    func progress(_ ep: Episode?) -> Record? {
        library.data.history.first { $0.title.id == item.id && $0.episode?.id == ep?.id }
    }
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                Artwork(path: item.backdrop.or(item.poster), wide: true).frame(height: size == .regular ? 380 : 270)
                    .overlay(LinearGradient(colors: [.clear, .ink], startPoint: .center, endPoint: .bottom))
                Group {
                    if size == .regular {
                        HStack(alignment: .top, spacing: 28) {
                            Artwork(path: item.poster).frame(width: 215, height: 322).clipShape(
                                RoundedRectangle(cornerRadius: 12))
                            summary
                        }
                    } else {
                        summary
                    }
                }.padding(.horizontal).padding(.top, -65)
                if !error.isEmpty { Text(error).foregroundStyle(.orange).padding(.horizontal) }
                if title.series { episodeList }
                if let info {
                    if !info.people.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Besetzung").font(.fig(20, true))
                            Text(info.people.joined(separator: "  ·  ")).foregroundStyle(Color.dim)
                        }.padding(.horizontal)
                    }
                    Rail(name: "Ähnliche Titel", items: info.similar)
                }
            }.padding(.bottom, 30)
        }.background(Color.ink.ignoresSafeArea()).toolbarBackground(.hidden, for: .navigationBar)
            .task {
                do {
                    let detail = try await Catalog.shared.detail(title)
                    info = detail
                    season = requested?.season ?? detail.seasons.first ?? 0
                } catch { self.error = error.localizedDescription }
            }
            .task(id: season) {
                guard season > 0 else { return }
                episodes = []
                loading = true
                error = ""
                defer { if !Task.isCancelled { loading = false } }
                do {
                    let rows = try await Catalog.shared.episodes(item, season)
                    if !Task.isCancelled { episodes = rows }
                } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
            }
            .sheet(
                item: $sheet,
                onDismiss: {
                    if let (record, sources) = pending {
                        pending = nil
                        library.play(record.title, record.episode, episodes, chosen: sources)
                    }
                }
            ) { record in
                SourceList(record: record) { sources in pending = (record, sources) }
                    .presentationDetents([.medium, .large])
            }
    }
    var summary: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(item.name).font(.fig(32, true)).shadow(radius: 6)
            HStack {
                if item.rating > 0 { Text(String(format: "★ %.1f", item.rating)).foregroundStyle(.yellow) }
                Text(item.year)
                if let info, info.runtime > 0 { Text("\(info.runtime) Min.") }
                if title.series, let info { Text("\(info.seasons.count) Staffeln") }
            }.foregroundStyle(Color.dim)
            if let info { Text(info.genres.joined(separator: " · ")).font(.fig(14, true)).foregroundStyle(Color.brand) }
            let ep = selected
            let resume = progress(ep)?.resume == true
            let disabled = title.series && ep == nil
            Button {
                library.play(item, ep, episodes)
            } label: {
                Label(
                    (resume ? "Fortsetzen" : "Abspielen") + (ep.map { " · " + $0.id } ?? ""), systemImage: "play.fill")
            }.buttonStyle(Solid(white: true)).disabled(disabled).opacity(disabled ? 0.45 : 1)
            if resume {
                ProgressView(value: progress(ep)?.fraction ?? 0)
                Button("Von Anfang an") { library.play(item, ep, episodes, restart: true) }.disabled(disabled)
            }
            HStack(spacing: 18) {
                Button {
                    library.toggle(item)
                } label: {
                    Label("Liste", systemImage: listed ? "checkmark" : "plus")
                }
                Button {
                    sheet = Record(title: item, episode: ep)
                } label: {
                    Label("Quellen", systemImage: "server.rack")
                }.disabled(disabled)
                if let url = info?.trailer { Link(destination: url) { Label("Trailer", systemImage: "film") } }
            }.font(.fig(15, true)).frame(minHeight: 40)
            Text(item.synopsis).lineSpacing(4).foregroundStyle(Color.dim)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
    var episodeList: some View {
        LazyVStack(alignment: .leading, spacing: 14) {
            Menu {
                ForEach(info?.seasons ?? [], id: \.self) { s in Button("Staffel \(s)") { season = s } }
            } label: {
                Label(season > 0 ? "Staffel \(season)" : "Folgen", systemImage: "chevron.down").font(.fig(20, true))
            }
            if loading { ProgressView() }
            ForEach(episodes) { ep in
                HStack {
                    Button {
                        library.play(item, ep, episodes)
                    } label: {
                        HStack(spacing: 14) {
                            Artwork(path: ep.still.or(item.backdrop)).frame(width: 116, height: 68).clipShape(
                                RoundedRectangle(cornerRadius: 8)
                            )
                            .overlay(
                                Image(
                                    systemName: progress(ep)?.seen == true
                                        ? "checkmark.circle.fill" : "play.circle.fill"
                                ).font(.title2).shadow(radius: 4))
                            VStack(alignment: .leading) {
                                Text("\(ep.number). \(ep.name)").font(.fig(15, true)).lineLimit(2)
                                Text(ep.date).font(.fig(12)).foregroundStyle(Color.dim)
                                if let record = progress(ep) { ProgressView(value: record.fraction) }
                            }.frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }.buttonStyle(.plain)
                    Button {
                        sheet = Record(title: item, episode: ep)
                    } label: {
                        Image(systemName: "ellipsis.circle").padding(8)
                    }
                    .accessibilityLabel("Quellen für Folge \(ep.number)")
                }.disabled(!ep.aired).opacity(ep.aired ? 1 : 0.5)
            }
        }.padding(.horizontal)
    }
}

struct Resolution {
    let provider: Provider
    var streams = [Source]()
    var gate: Verification?
    var message = "Kein Treffer"
}

@MainActor final class SearchSession: ObservableObject {
    @Published var streams = [Source]()
    @Published var checks = [Resolution]()
    @Published var finished = false
    func resolve(_ record: Record, disabled: Set<String>, update: ([Source]) -> Void = { _ in }) async {
        streams = []
        checks = []
        finished = false
        await withTaskGroup(of: Resolution.self) { group in
            for provider in Provider.allCases
            where provider.supports(record.title.series) && !disabled.contains(provider.id) {
                group.addTask {
                    do {
                        let found = try await provider.resolve(record.title, record.episode)
                        return Resolution(
                            provider: provider, streams: found,
                            message: found.isEmpty ? "Kein Treffer" : "\(found.count) Quellen")
                    } catch let gate as Verification {
                        return Resolution(provider: provider, gate: gate, message: "Im Browser bestätigen")
                    } catch { return Resolution(provider: provider, message: error.localizedDescription) }
                }
            }
            for await result in group {
                if Task.isCancelled {
                    group.cancelAll()
                    return
                }
                checks.append(result)
                if !result.streams.isEmpty {
                    streams = Source.ranked(streams + result.streams)
                    update(streams)
                }
            }
        }
        if !Task.isCancelled { finished = true }
    }
}
struct SourceList: View {
    let record: Record
    let choose: ([Source]) -> Void
    @EnvironmentObject var library: Library
    @Environment(\.dismiss) var dismiss
    @StateObject private var search = SearchSession()
    @State private var browser: Verification?
    @State private var retry = UUID()
    var body: some View {
        NavigationStack {
            List {
                if !search.finished {
                    Label("Quellen werden gesucht …", systemImage: "network")
                } else if search.streams.isEmpty {
                    Text("Keine kompatible Quelle verfügbar.")
                }
                ForEach(search.streams) { source in
                    Button(source.name) {
                        let remaining = search.streams.filter { $0.id != source.id }
                        choose([source] + remaining)
                        dismiss()
                    }
                }
                Section("Anbieter") {
                    ForEach(search.checks, id: \.provider) { c in
                        VStack(alignment: .leading) {
                            Text(c.provider.rawValue)
                            if let gate = c.gate {
                                Button(c.message) { browser = gate }
                            } else {
                                Text(c.message).foregroundStyle(Color.dim).font(.caption)
                            }
                        }
                    }
                }
            }.navigationTitle("Quellen").toolbar { Button("Schließen") { dismiss() } }
        }
        .task(id: retry) { await search.resolve(record, disabled: library.data.disabled) }
        .sheet(item: $browser) { gate in Browser(url: gate.url) { retry = UUID() } }
    }
}

struct WebContent: UIViewRepresentable {
    let url: URL
    func makeUIView(context: Context) -> WKWebView {
        let web = WKWebView()
        web.customUserAgent = PublicWeb.agent
        web.load(URLRequest(url: url))
        return web
    }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}
struct Browser: View {
    let url: URL
    var done: () -> Void
    @Environment(\.dismiss) var dismiss
    var body: some View {
        NavigationStack {
            WebContent(url: url).navigationTitle(url.host ?? "Anmelden").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Abbrechen") { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Fertig") {
                            WKWebsiteDataStore.default().httpCookieStore.getAllCookies { cookies in
                                for cookie in cookies where Self.belongs(cookie, to: url.host ?? "") {
                                    HTTPCookieStorage.shared.setCookie(cookie)
                                }
                                dismiss()
                                done()
                            }
                        }
                    }
                }
        }
    }
    static func belongs(_ cookie: HTTPCookie, to host: String) -> Bool {
        let domain = cookie.domain.trimmingCharacters(in: CharacterSet(charactersIn: "."))
        return domain.contains(".") && (host == domain || host.hasSuffix("." + domain))
    }
}
