import CoreText
#if !SWIFT_PACKAGE
import GoogleCast
#endif
import SwiftUI

@main
struct KairosApp: App {
    @StateObject private var library = Library()
    @Environment(\.scenePhase) private var phase
    init() {
        (ResolverDNS(rawValue: UserDefaults.standard.string(forKey: "dns") ?? "") ?? .cloudflare).apply()
        #if SWIFT_PACKAGE
        for font in ["figtree_regular", "figtree_bold"] {
            if let url = Bundle.module.url(forResource: font, withExtension: "ttf") {
                CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
            }
        }
        #else
        let discovery = GCKDiscoveryCriteria(applicationID: kGCKDefaultMediaReceiverApplicationID)
        GCKCastContext.setSharedInstanceWith(GCKCastOptions(discoveryCriteria: discovery))
        GCKCastContext.sharedInstance().useDefaultExpandedMediaControls = true
        #endif
    }
    var body: some Scene {
        WindowGroup {
            Group {
                if !library.loaded {
                    ProgressView()
                } else if library.configured {
                    Tabs().id(library.catalogVersion)
                } else {
                    TokenSetup()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.ink.ignoresSafeArea())
            .environmentObject(library)
            .preferredColorScheme(.dark)
            .font(.fig(15))
            .tint(.brand)
            .task { if !library.loaded { await library.start() } }
            .onChange(of: phase) { _, state in
                if state == .active && library.loaded && library.player == nil { Task { await library.sync() } }
            }
        }
    }
}

extension Color {
    static let ink = Color(red: 7 / 255, green: 11 / 255, blue: 18 / 255)
    static let card = Color(red: 16 / 255, green: 23 / 255, blue: 34 / 255)
    static let border = Color(red: 41 / 255, green: 53 / 255, blue: 68 / 255)
    static let raised = Color(red: 26 / 255, green: 35 / 255, blue: 48 / 255)
    static let brand = Color(red: 50 / 255, green: 155 / 255, blue: 1)
    static let dim = Color(red: 180 / 255, green: 189 / 255, blue: 203 / 255)
}
extension Font {
    static func fig(_ size: CGFloat, _ bold: Bool = false) -> Font {
        .custom(bold ? "Figtree-Bold" : "Figtree-Regular", size: size, relativeTo: .body)
    }
}
private var kairosMark: Image {
    #if SWIFT_PACKAGE
    Image("KairosMark", bundle: .module)
    #else
    Image("KairosMark")
    #endif
}
struct Brand: View {
    var body: some View {
        HStack(spacing: 8) {
            kairosMark.resizable().frame(width: 28, height: 28)
            Text("Kairos").font(.fig(21, true)).tracking(0.4)
        }.foregroundStyle(.white)
    }
}
struct Solid: ButtonStyle {
    var white = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.fig(16, true)).foregroundStyle(white ? Color.ink : Color.white)
            .frame(maxWidth: .infinity, minHeight: 48).background(
                white ? Color.white : Color.brand, in: RoundedRectangle(cornerRadius: 10)
            )
            .opacity(configuration.isPressed ? 0.65 : 1)
    }
}
struct Chip: View {
    var label: String
    var active: Bool
    var body: some View {
        Text(label).font(.fig(14, active)).foregroundStyle(active ? Color.white : Color.dim)
            .padding(.horizontal, 16).frame(minHeight: 38)
            .background(active ? Color.brand.opacity(0.16) : Color.card, in: Capsule())
            .overlay(Capsule().stroke(active ? Color.brand : Color.border, lineWidth: 1))
            .animation(.easeInOut(duration: 0.13), value: active)
    }
}
struct Artwork: View {
    var path: String
    var wide = false
    var body: some View {
        GeometryReader { proxy in
            let url = path.isEmpty ? nil : URL(string: "https://image.tmdb.org/t/p/" + (wide ? "w1280" : "w500") + path)
            AsyncImage(url: url, transaction: Transaction(animation: .easeIn(duration: 0.22))) { state in
                if let image = state.image {
                    image.resizable().scaledToFill()
                } else {
                    ZStack {
                        Color.raised
                        kairosMark.opacity(0.35)
                    }
                }
            }.frame(width: proxy.size.width, height: proxy.size.height).clipped()
        }
    }
}
struct TokenSetup: View {
    @EnvironmentObject var library: Library
    @Environment(\.dismiss) var dismiss
    @State private var token = ""
    @State private var error = ""
    @State private var busy = false
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                Brand().padding(.bottom, 32)
                Text("Dein Filmabend beginnt hier.").font(.fig(34, true))
                Text(
                    "Kairos lädt Filme und Serien aus The Movie Database. Gib dafür deinen persönlichen API Read Access Token (v4) ein."
                ).foregroundStyle(Color.dim)
                SecureField("TMDB-Token", text: $token).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .padding().background(Color.raised, in: RoundedRectangle(cornerRadius: 12))
                if !error.isEmpty { Text(error).foregroundStyle(.red) }
                Button(busy ? "Wird geprüft …" : "Verbinden") {
                    busy = true
                    Task {
                        defer { busy = false }
                        do {
                            let changing = library.configured
                            try await library.setToken(token)
                            if changing { dismiss() }
                        } catch { self.error = error.localizedDescription }
                    }
                }.buttonStyle(Solid()).disabled(busy || token.trimmed.isEmpty)
                Link("TMDB-Zugang einrichten ↗", destination: URL(string: "https://www.themoviedb.org/settings/api")!)
                if library.configured { Button("Abbrechen") { dismiss() } }
            }.padding(24).frame(maxWidth: 510).padding(.top, 40)
        }.background(
            RadialGradient(colors: [.brand.opacity(0.23), .ink], center: .topLeading, startRadius: 5, endRadius: 480)
                .ignoresSafeArea())
    }
}
struct Tabs: View {
    @EnvironmentObject var library: Library
    let names = ["Start", "Entdecken", "Bibliothek", "Profil"]
    let icons = ["house.fill", "magnifyingglass", "rectangle.stack.fill", "person.crop.circle"]
    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                ForEach(names.indices, id: \.self) { i in
                    NavigationStack {
                        Group {
                            switch i {
                            case 0: Home()
                            case 1: Discover()
                            case 2: Shelf()
                            default: Profile()
                            }
                        }
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        .background(Color.ink.ignoresSafeArea())
                        .navigationDestination(for: Title.self) { Details(title: $0) }
                        .navigationDestination(for: Record.self) { Details(title: $0.title, requested: $0.episode) }
                    }
                    .opacity(i == library.tab ? 1 : 0).allowsHitTesting(i == library.tab).accessibilityHidden(
                        i != library.tab)
                }
            }
            if let player = library.player, !library.playingFullScreen {
                Button {
                    library.playingFullScreen = true
                } label: {
                    Label(player.record.title.name, systemImage: "play.rectangle").lineLimit(1).padding(10)
                }
            }
            HStack(spacing: 0) {
                ForEach(names.indices, id: \.self) { i in
                    Button {
                        library.tab = i
                    } label: {
                        VStack(spacing: 5) {
                            Image(systemName: icons[i]).font(.system(size: 20))
                            Text(names[i]).font(.fig(11, true))
                        }.frame(maxWidth: .infinity, minHeight: 60).contentShape(Rectangle())
                    }.foregroundStyle(library.tab == i ? Color.brand : Color.dim)
                        .accessibilityAddTraits(library.tab == i ? .isSelected : [])
                }
            }.background(Color.card)
        }
        .fullScreenCover(isPresented: $library.playingFullScreen) {
            if let player = library.player { Cinema(session: player) }
        }
        .alert(
            "Kairos", isPresented: Binding(get: { !library.message.isEmpty }, set: { if !$0 { library.message = "" } })
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(library.message)
        }
    }
}
struct Poster: View {
    let title: Title
    var body: some View {
        NavigationLink(value: title) {
            VStack(alignment: .leading, spacing: 6) {
                Artwork(path: title.poster).aspectRatio(2 / 3, contentMode: .fit).clipShape(
                    RoundedRectangle(cornerRadius: 8))
                Text(title.name).font(.fig(15, true)).lineLimit(1)
                HStack(spacing: 6) {
                    Text(title.year.or(title.series ? "Serie" : "Film"))
                    if title.rating > 0 {
                        Image(systemName: "star.fill").foregroundStyle(.yellow)
                        Text(String(format: "%.1f", title.rating))
                    }
                }.font(.fig(12)).foregroundStyle(Color.dim)
            }
        }.buttonStyle(.plain)
    }
}
struct Rail: View {
    let name: String
    let items: [Title]
    var next: (() -> Void)? = nil
    @Environment(\.horizontalSizeClass) var width
    var body: some View {
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                Text(name).font(.fig(20, true)).padding(.horizontal)
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 10) {
                        ForEach(items) { title in
                            Poster(title: title).frame(width: width == .regular ? 164 : 124)
                                .onAppear { if title.id == items.last?.id { next?() } }
                        }
                    }.padding(.horizontal)
                }.scrollIndicators(.hidden)
            }
        }
    }
}
struct ContinueRow: View {
    let items: [Record]
    var body: some View {
        if !items.isEmpty {
            VStack(alignment: .leading) {
                Text("Weiterschauen").font(.fig(20, true)).padding(.horizontal)
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 10) {
                        ForEach(items) { r in
                            NavigationLink(value: r) {
                                VStack(alignment: .leading) {
                                    Artwork(path: r.episode?.still.or(r.title.backdrop) ?? r.title.backdrop, wide: true)
                                        .frame(height: 128).overlay(
                                            Image(systemName: "play.circle.fill").font(.largeTitle).shadow(radius: 6)
                                        )
                                        .overlay(alignment: .bottom) { if !r.next { ProgressView(value: r.fraction) } }
                                        .clipShape(RoundedRectangle(cornerRadius: 10))
                                    Text(r.title.name).lineLimit(1).font(.fig(15, true))
                                    Text(
                                        (r.next ? "Nächste Folge · " : "")
                                            + (r.episode?.id ?? "\(Int(r.fraction*100)) %")
                                    ).foregroundStyle(Color.dim)
                                }.frame(width: 228)
                            }.buttonStyle(.plain)
                        }
                    }.padding(.horizontal)
                }.scrollIndicators(.hidden)
            }
        }
    }
}
