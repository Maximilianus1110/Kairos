import SwiftUI

let genres = [
    28: "Action", 12: "Abenteuer", 16: "Animation", 35: "Komödie", 80: "Krimi", 99: "Doku", 18: "Drama",
    10751: "Familie", 14: "Fantasy", 27: "Horror", 9648: "Mystery", 10749: "Romantik", 878: "Sci-Fi", 53: "Thriller",
    37: "Western",
]

struct Home: View {
    @EnvironmentObject var library: Library
    @Environment(\.horizontalSizeClass) var size
    @State private var filter = 0
    @State private var edit = false
    @State private var hero = [Title]()
    @State private var index = 0
    @State private var error = ""
    @State private var continuing = [Record]()
    let categories = ["Für dich", "Filme", "Serien", "Anime", "Dokus"]
    var query: String {
        switch filter {
        case 1: "trending/movie/week"
        case 2: "trending/tv/week"
        case 3: "discover/tv?with_genres=16&with_original_language=ja"
        case 4: "discover/movie?with_genres=99"
        default: "trending/all/week"
        }
    }
    var sections: [String] {
        switch filter {
        case 0: library.data.rows.filter { !library.data.hidden.contains($0) }
        case 1: ["Weiterschauen", "Beliebte Filme", "Im Kino", "Bestbewertet"]
        case 2: ["Weiterschauen", "Beliebte Serien", "Aktuell im TV", "Bestbewertet"]
        default: ["Weiterschauen", "Beliebt", "Bestbewertet"]
        }
    }
    func endpoint(_ row: String) -> String {
        switch row {
        case "Beliebte Filme": return "movie/popular?region=DE"
        case "Beliebte Serien": return "tv/popular"
        case "Im Kino": return "movie/now_playing?region=DE"
        case "Aktuell im TV": return "tv/on_the_air"
        case "Vorschläge":
            if let seed = library.data.history.first?.title ?? library.data.saved.first {
                return seed.id + "/recommendations"
            }
            return "trending/all/day"
        default:
            if filter >= 3 {
                return query + (row == "Bestbewertet" ? "&sort_by=vote_average.desc&vote_count.gte=50" : "")
            }
            return filter == 2 ? "tv/top_rated" : "movie/top_rated"
        }
    }
    var filtered: [Record] {
        continuing.filter { r in
            switch filter {
            case 1: !r.title.series
            case 2: r.title.series
            case 3: r.title.genres.contains(16)
            case 4: r.title.genres.contains(99)
            default: true
            }
        }
    }
    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 20) {
                Brand()
                Spacer()
                Button {
                    edit = true
                } label: {
                    Image(systemName: "slider.horizontal.3")
                }.accessibilityLabel("Reihen bearbeiten")
                Button {
                    library.tab = 1
                } label: {
                    Image(systemName: "magnifyingglass")
                }.accessibilityLabel("Entdecken")
            }.font(.title3).foregroundStyle(.white).padding(.horizontal)
            ScrollView(.horizontal) {
                HStack {
                    ForEach(categories.indices, id: \.self) { i in
                        Button {
                            filter = i
                        } label: {
                            Chip(label: categories[i], active: i == filter)
                        }
                    }
                }.padding(.horizontal)
            }.scrollIndicators(.hidden)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 22) {
                    if !hero.isEmpty {
                        carousel
                    } else if !error.isEmpty {
                        ContentUnavailableView(error, systemImage: "wifi.exclamationmark")
                    } else {
                        ProgressView().frame(maxWidth: .infinity, minHeight: 200)
                    }
                    ForEach(sections, id: \.self) { row in
                        switch row {
                        case "Weiterschauen": ContinueRow(items: filtered)
                        case "Genres":
                            ScrollView(.horizontal) {
                                HStack {
                                    ForEach(genres.keys.sorted(), id: \.self) { id in
                                        Button {
                                            library.genre = id
                                            library.tab = 1
                                        } label: {
                                            Chip(label: genres[id]!, active: false)
                                        }
                                    }
                                }.padding(.horizontal)
                            }.scrollIndicators(.hidden)
                        default: RemoteRail(name: row, path: endpoint(row)).id(endpoint(row))
                        }
                    }
                }.padding(.vertical, 8)
            }.id(filter).refreshable {
                await load()
                await library.sync()
            }
        }
        .task(id: filter) { await load() }
        .task(id: library.data.history.first?.updated) { continuing = await library.continuing() }
        .sheet(isPresented: $edit) {
            NavigationStack {
                List {
                    ForEach(library.data.rows, id: \.self) { name in
                        Button {
                            if !library.data.hidden.insert(name).inserted { library.data.hidden.remove(name) }
                        } label: {
                            Label(name, systemImage: library.data.hidden.contains(name) ? "eye.slash" : "eye")
                        }
                    }.onMove { library.data.rows.move(fromOffsets: $0, toOffset: $1) }
                }.environment(\.editMode, .constant(.active)).navigationTitle("Für dich")
                    .toolbar { Button("Fertig") { edit = false } }
            }
        }
    }
    func load() async {
        hero = []
        index = 0
        error = ""
        do {
            let titles = try await Catalog.shared.titles(query)
            try Task.checkCancellation()
            hero = Array(titles.filter { !$0.backdrop.isEmpty || !$0.poster.isEmpty }.prefix(6))
            if hero.isEmpty { error = "Keine Titel verfügbar" }
        } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
    }
    var carousel: some View {
        VStack(spacing: 12) {
            TabView(selection: $index) {
                ForEach(Array(hero.enumerated()), id: \.element.id) { i, title in
                    FeatureCard(title: title, wide: size == .regular).tag(i)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .aspectRatio(size == .regular ? 2.15 : 0.8, contentMode: .fit)
            .frame(maxWidth: .infinity, maxHeight: size == .regular ? 500 : 580)
            .padding(.horizontal)
            if hero.count > 1 {
                HStack(spacing: 6) {
                    ForEach(hero.indices, id: \.self) { i in
                        Capsule().fill(i == index ? Color.brand : Color.border).frame(
                            width: i == index ? 18 : 5, height: 5)
                    }
                }.animation(.easeInOut(duration: 0.2), value: index)
            }
        }
    }
}

struct FeatureCard: View {
    let title: Title
    let wide: Bool
    @EnvironmentObject var library: Library
    var listed: Bool { library.data.saved.contains { $0.id == title.id } }
    var resume: Bool { library.data.history.first { $0.title.id == title.id }?.resume == true }
    var body: some View {
        ZStack(alignment: .bottomLeading) {
            NavigationLink(value: title) {
                Artwork(path: wide ? title.backdrop.or(title.poster) : title.poster.or(title.backdrop), wide: wide)
                    .overlay(
                        LinearGradient(
                            stops: [
                                .init(color: .ink.opacity(0.35), location: 0),
                                .init(color: .clear, location: 0.3),
                                .init(color: .ink.opacity(0.72), location: 0.62),
                                .init(color: .ink.opacity(0.96), location: 0.88),
                                .init(color: .ink, location: 1),
                            ], startPoint: .top, endPoint: .bottom))
            }.buttonStyle(.plain).accessibilityLabel(title.name)
            VStack(alignment: .leading, spacing: 12) {
                Text(title.name).font(.fig(wide ? 38 : 32, true)).lineLimit(2)
                Text(
                    [title.year, title.series ? "Serie" : "Film", String(format: "★ %.1f", title.rating)]
                        .filter { !$0.isEmpty }.joined(separator: "   ·   ")
                ).font(.fig(12)).foregroundStyle(Color.dim)
                if wide { Text(title.synopsis).lineLimit(2).foregroundStyle(Color.dim) }
                HStack(spacing: 8) {
                    NavigationLink(value: title) {
                        Label(resume ? "Fortsetzen" : "Abspielen", systemImage: "play.fill")
                    }.buttonStyle(Solid(white: true))
                    Button {
                        library.toggle(title)
                    } label: {
                        Image(systemName: listed ? "checkmark" : "plus").frame(width: 48, height: 48).background(
                            Color.raised, in: Circle())
                    }.accessibilityLabel(listed ? "Von meiner Liste entfernen" : "Auf meine Liste")
                    NavigationLink(value: title) {
                        Image(systemName: "info.circle").frame(width: 48, height: 48).background(
                            Color.raised, in: Circle())
                    }.accessibilityLabel("Details")
                }.font(.title3).foregroundStyle(.white)
            }.frame(maxWidth: wide ? 540 : .infinity, alignment: .leading).padding(16)
        }
        .clipShape(RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color.border.opacity(0.5), lineWidth: 1))
    }
}

struct RemoteRail: View {
    let name: String
    let path: String
    @State private var titles = [Title]()
    @State private var page = 1
    @State private var busy = false
    @State private var finished = false
    var body: some View {
        Rail(name: name, items: titles) { Task { await load() } }
            .task { if titles.isEmpty { await load() } }
    }
    func load() async {
        guard !busy && !finished else { return }
        busy = true
        defer { busy = false }
        do {
            var results = try await Catalog.shared.titles(path, page: page)
            if name == "Vorschläge" && results.count < 12 {
                results += try await Catalog.shared.titles("trending/all/week", page: page)
            }
            titles = (titles + results).unique()
            finished = results.count < 20
            page += 1
        } catch { if !Task.isCancelled { finished = true } }
    }
}

struct Discover: View {
    @EnvironmentObject var library: Library
    @State private var text = ""
    @State private var type = 0
    @State private var year = 0
    @State private var rating = false
    @State private var results = [Title]()
    @State private var page = 1
    @State private var error = ""
    @State private var busy = false
    @State private var more = true
    @State private var refresh = UUID()
    @State private var continuing = [Record]()
    let types = ["Alle", "Filme", "Serien"]
    var key: String { "\(text)-\(type)-\(year)-\(library.genre)-\(rating)-\(refresh)" }
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Entdecken").font(.fig(26, true)).padding(.horizontal)
            HStack {
                Image(systemName: "magnifyingglass")
                TextField("Filme und Serien suchen", text: $text).submitLabel(.search).onSubmit {
                    if !text.trimmed.isEmpty {
                        library.data.recent = Array(([text] + library.data.recent.filter { $0 != text }).prefix(10))
                    }
                    refresh = UUID()
                }
                if !text.isEmpty {
                    Button {
                        text = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                    }
                }
            }.padding(14).background(Color.raised, in: RoundedRectangle(cornerRadius: 12)).padding(.horizontal)
            filters
            ScrollView {
                if text.isEmpty && !library.data.recent.isEmpty {
                    ScrollView(.horizontal) {
                        HStack {
                            ForEach(library.data.recent, id: \.self) { term in
                                Button(term) { text = term }
                                Button {
                                    library.data.recent.removeAll { $0 == term }
                                } label: {
                                    Image(systemName: "xmark.circle")
                                }
                            }
                        }.padding(.horizontal)
                    }
                }
                if text.isEmpty && (type != 0 || library.genre != 0) {
                    ContinueRow(
                        items: continuing.filter {
                            (type == 0 || $0.title.series == (type == 2))
                                && (library.genre == 0 || $0.title.genres.contains(library.genre))
                        })
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 112), spacing: 10)], spacing: 16) {
                    ForEach(results) { Poster(title: $0) }
                }.padding(.horizontal)
                if !error.isEmpty {
                    Button(error + " · Erneut versuchen") { refresh = UUID() }
                } else if busy {
                    ProgressView().padding()
                } else if more {
                    Button("Mehr laden") { Task { await load() } }.padding()
                } else if results.isEmpty {
                    ContentUnavailableView("Keine Treffer", systemImage: "magnifyingglass")
                }
            }.scrollDismissesKeyboard(.immediately)
        }.task(id: key) {
            results = []
            page = 1
            more = true
            error = ""
            busy = true
            if !text.isEmpty { try? await Task.sleep(for: .milliseconds(320)) }
            if !Task.isCancelled { await load() }
        }.task(id: library.data.history.first?.updated) { continuing = await library.continuing() }
    }
    var filters: some View {
        ScrollView(.horizontal) {
            HStack {
                Menu {
                    ForEach(types.indices, id: \.self) { i in Button(types[i]) { type = i } }
                } label: {
                    Chip(label: types[type], active: type != 0)
                }
                Menu {
                    Button("Alle Genres") { library.genre = 0 }
                    ForEach(genres.keys.sorted(), id: \.self) { id in Button(genres[id]!) { library.genre = id } }
                } label: {
                    Chip(label: genres[library.genre] ?? "Genre", active: library.genre != 0)
                }
                Menu {
                    Button("Alle Jahre") { year = 0 }
                    ForEach(Array((1950...Calendar.current.component(.year, from: Date())).reversed()), id: \.self) {
                        y in Button(String(y)) { year = y }
                    }
                } label: {
                    Chip(label: year == 0 ? "Jahr" : String(year), active: year != 0)
                }
                if text.isEmpty {
                    Button {
                        rating.toggle()
                    } label: {
                        Chip(label: rating ? "Bewertung" : "Beliebtheit", active: rating)
                    }
                }
            }.padding(.horizontal)
        }.scrollIndicators(.hidden)
    }
    func load() async {
        let marker = key
        busy = true
        defer { if key == marker { busy = false } }
        do {
            var rows = [Title]()
            if !text.trimmed.isEmpty {
                let mode = ["multi", "movie", "tv"][type]
                let all = try await Catalog.shared.titles("search/\(mode)?query=" + text.trimmed.encoded, page: page)
                rows = all.filter {
                    (year == 0 || $0.year == String(year)) && (library.genre == 0 || $0.genres.contains(library.genre))
                }
                if key == marker { more = !all.isEmpty }
            } else {
                for kind in (type == 0 ? ["movie", "tv"] : [type == 1 ? "movie" : "tv"]) {
                    var path =
                        "discover/\(kind)?sort_by="
                        + (rating ? "vote_average.desc&vote_count.gte=100" : "popularity.desc")
                    if library.genre != 0 {
                        let genre =
                            kind == "tv"
                            ? [28: 10759, 12: 10759, 14: 10765, 878: 10765][library.genre] ?? library.genre
                            : library.genre
                        path += "&with_genres=\(genre)"
                    }
                    if year > 0 {
                        path += (kind == "tv" ? "&first_air_date_year=" : "&primary_release_year=") + String(year)
                    }
                    rows += try await Catalog.shared.titles(path, page: page)
                }
                if key == marker { more = rows.count >= 20 }
            }
            guard marker == key, !Task.isCancelled else { return }
            results = (results + rows).unique()
            page += 1
        } catch { if marker == key { self.error = error.localizedDescription } }
    }
}

struct Shelf: View {
    @EnvironmentObject var library: Library
    @State private var history = false
    @AppStorage("compact") var compact = false
    var body: some View {
        VStack(spacing: 16) {
            HStack {
                Text("Bibliothek").font(.fig(26, true))
                Spacer()
                Button {
                    compact.toggle()
                } label: {
                    Image(systemName: "square.grid.3x3")
                }.accessibilityLabel("Raster wechseln")
            }.padding(.horizontal)
            Picker("Bereich", selection: $history) {
                Text("Meine Liste").tag(false)
                Text("Verlauf").tag(true)
            }.pickerStyle(.segmented).padding(.horizontal)
            if history {
                List {
                    ForEach(library.data.history) { record in
                        NavigationLink(value: record) {
                            HStack {
                                Artwork(path: record.title.poster).frame(width: 54, height: 81).clipShape(
                                    RoundedRectangle(cornerRadius: 6))
                                VStack(alignment: .leading, spacing: 7) {
                                    Text(record.title.name).font(.fig(16, true))
                                    Text(record.episode?.id ?? record.title.year).foregroundStyle(Color.dim)
                                    ProgressView(value: record.fraction)
                                }
                            }
                        }.listRowBackground(Color.card)
                    }.onDelete { library.data.history.remove(atOffsets: $0) }
                }.scrollContentBackground(.hidden).refreshable { await library.sync() }
                    .overlay {
                        if library.data.history.isEmpty { ContentUnavailableView("Verlauf leer", systemImage: "clock") }
                    }
            } else {
                ScrollView {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: compact ? 92 : 138), spacing: 10)], spacing: 16) {
                        ForEach(library.data.saved) { Poster(title: $0) }
                    }.padding(.horizontal)
                    if library.data.saved.isEmpty {
                        ContentUnavailableView(
                            "Deine Liste ist leer", systemImage: "bookmark",
                            description: Text("Merke dir Filme und Serien auf der Detailseite."))
                    }
                }.refreshable { await library.sync() }
            }
        }
    }
}
