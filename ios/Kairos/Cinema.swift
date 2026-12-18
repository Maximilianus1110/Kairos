import AVKit
#if !SWIFT_PACKAGE
import GoogleCast
#endif
import MediaPlayer
import SwiftUI

private final class VideoSurface: UIView {
    var video: AVPlayerLayer?
    override func layoutSubviews() {
        super.layoutSubviews()
        video?.frame = bounds
    }
}
private struct Video: UIViewRepresentable {
    let layer: AVPlayerLayer
    func makeUIView(context: Context) -> VideoSurface {
        let surface = VideoSurface()
        surface.video = layer
        surface.layer.addSublayer(layer)
        return surface
    }
    func updateUIView(_ uiView: VideoSurface, context: Context) { uiView.setNeedsLayout() }
}
private struct AirPlay: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let route = AVRoutePickerView()
        route.prioritizesVideoDevices = true
        route.tintColor = .white
        return route
    }
    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}
#if !SWIFT_PACKAGE
private struct CastButton: UIViewRepresentable {
    func makeUIView(context: Context) -> GCKUICastButton {
        let button = GCKUICastButton(frame: CGRect(x: 0, y: 0, width: 36, height: 36))
        button.tintColor = .white
        return button
    }
    func updateUIView(_ uiView: GCKUICastButton, context: Context) {}
}
#endif
private struct Volume: UIViewRepresentable {
    let slider: MPVolumeView
    func makeUIView(context: Context) -> MPVolumeView { slider }
    func updateUIView(_ view: MPVolumeView, context: Context) {}
}
struct Cinema: View {
    @ObservedObject var session: Playback
    @State private var visible = true
    @State private var hideAt = Date()
    @State private var tv = false
    @State private var volume = MPVolumeView()
    @State private var startingLevel: CGFloat?
    @State private var initialBrightness = UIScreen.main.brightness
    @State private var message = ""
    @AppStorage("speed") private var speed = 1.0
    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            Video(layer: session.layer).ignoresSafeArea()
            Volume(slider: volume).frame(width: 1, height: 1).opacity(0.01).allowsHitTesting(false)
            GeometryReader { proxy in
                Color.clear.contentShape(Rectangle())
                    .onTapGesture(count: 2) { point in
                        session.seek(session.record.position + (point.x < proxy.size.width / 2 ? -10 : 10))
                        showControls()
                    }
                    .onTapGesture { if visible { visible = false } else { showControls() } }
                    .gesture(
                        DragGesture(minimumDistance: 18).onChanged { drag in
                            guard abs(drag.translation.height) > abs(drag.translation.width) else { return }
                            let left = drag.startLocation.x < proxy.size.width / 2
                            let slider = volume.subviews.compactMap { $0 as? UISlider }.first
                            let initial =
                                startingLevel ?? (left ? UIScreen.main.brightness : CGFloat(slider?.value ?? 0))
                            startingLevel = initial
                            let value = min(1, max(0, initial - drag.translation.height / proxy.size.height))
                            if left {
                                UIScreen.main.brightness = value
                            } else {
                                slider?.setValue(Float(value), animated: false)
                                slider?.sendActions(for: .valueChanged)
                            }
                        }.onEnded { _ in startingLevel = nil })
            }
            if !session.ready {
                ProgressView(session.current == nil ? "Quellen werden gesucht …" : "Video wird geladen …").tint(.white)
            }
            if visible || !session.playing {
                controls.transition(.opacity)
            }
            VStack {
                Spacer()
                if let segment = session.segments.first(where: {
                    $0.start <= session.record.position && $0.end > session.record.position
                }) {
                    Button(segment.name) { session.seek(segment.end) }.buttonStyle(.borderedProminent)
                }
                if let n = session.countdown, let next = session.next {
                    HStack {
                        Button("Nächste Folge in \(n) s") { session.change(next) }
                        Button("Abbrechen") { session.cancelNext() }
                    }.buttonStyle(.borderedProminent)
                }
            }.padding(.bottom, 125)
        }.foregroundStyle(.white).tint(.white).statusBarHidden()
            .onAppear { showControls() }
            .onDisappear { UIScreen.main.brightness = initialBrightness }
            .task(id: hideAt) {
                do { try await Task.sleep(for: .seconds(5)) } catch { return }
                withAnimation { visible = false }
            }
            .sheet(
                isPresented: $session.picking,
                onDismiss: { if session.current == nil && session.picking == false { session.finish() } }
            ) {
                PlaybackChoices(session: session, search: session.search)
            }
            #if !SWIFT_PACKAGE
            .sheet(isPresented: $tv) { TVPicker(session: session) }
            #endif
            .alert("Wiedergabe", isPresented: Binding(get: { !message.isEmpty }, set: { _ in message = "" })) {
                Button("OK") {}
            } message: {
                Text(message)
            }
    }
    func showControls() {
        visible = true
        hideAt = Date()
    }
    var controls: some View {
        VStack(spacing: 4) {
            HStack(spacing: 14) {
                Button {
                    session.finish()
                } label: {
                    Image(systemName: "xmark").padding(8)
                }.accessibilityLabel("Schließen")
                Text(session.record.title.name).font(.fig(17, true)).lineLimit(1)
                Spacer()
                #if !SWIFT_PACKAGE
                if let pip = session.pip {
                    Button {
                        pip.startPictureInPicture()
                    } label: {
                        Image(systemName: "pip.enter")
                    }
                }
                #endif
                AirPlay().frame(width: 32, height: 36)
                #if !SWIFT_PACKAGE
                CastButton().frame(width: 32, height: 36)
                #endif
                Menu {
                    #if !SWIFT_PACKAGE
                    Button("Kairos TV") { tv = true }
                    Button("An verbundenen Chromecast senden") { Task { await cast() } }
                    #endif
                    Button("Quellen") { session.picking = true }
                    Menu("Tempo") {
                        ForEach([0.75, 1, 1.25, 1.5, 1.75, 2], id: \.self) { value in
                            Button(String(format: "%.2f×", value)) {
                                speed = value
                                if session.playing { session.play() }
                            }
                        }
                    }
                    trackMenu("Tonspur", .audible)
                    trackMenu("Untertitel", .legible)
                    if !session.episodes.isEmpty {
                        Menu("Folgen") {
                            ForEach(session.episodes.filter(\.aired)) { ep in
                                Button(ep.id + " · " + ep.name) { session.change(ep) }
                            }
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
            }.font(.title3).padding(.horizontal)
                .background(LinearGradient(colors: [.black.opacity(0.7), .clear], startPoint: .top, endPoint: .bottom))
            Spacer()
            if session.ready {
                HStack(spacing: 38) {
                    Button {
                        session.seek(session.record.position - 10)
                        showControls()
                    } label: {
                        Image(systemName: "gobackward.10")
                    }
                    Button {
                        session.toggle()
                        showControls()
                    } label: {
                        Image(systemName: session.playing ? "pause.circle.fill" : "play.circle.fill").font(
                            .system(size: 62))
                    }
                    Button {
                        session.seek(session.record.position + 10)
                        showControls()
                    } label: {
                        Image(systemName: "goforward.10")
                    }
                }.font(.largeTitle).shadow(radius: 8)
            }
            Spacer()
            VStack(spacing: 4) {
                HStack {
                    Text(time(session.record.position))
                    Slider(
                        value: Binding(
                            get: { session.record.fraction },
                            set: {
                                session.seek($0 * session.record.duration)
                                showControls()
                            }), in: 0...1
                    ).tint(.brand)
                    Text(time(session.record.duration))
                }.monospacedDigit()
                HStack {
                    Button {
                        session.picking = true
                    } label: {
                        Label(session.current?.name ?? "Quellen", systemImage: "server.rack").lineLimit(1)
                    }
                    Spacer()
                    if let next = session.next {
                        Button {
                            session.change(next)
                        } label: {
                            Label(next.id, systemImage: "forward.end.fill")
                        }
                    }
                }.frame(height: 38)
            }.padding(.horizontal).background(
                LinearGradient(colors: [.clear, .black.opacity(0.8)], startPoint: .top, endPoint: .bottom))
        }
    }
    @ViewBuilder func trackMenu(_ name: String, _ type: AVMediaCharacteristic) -> some View {
        if let item = session.av.currentItem, let group = (type == .audible ? session.audio : session.subtitles) {
            Menu(name) {
                if group.allowsEmptySelection { Button("Aus") { item.select(nil, in: group) } }
                ForEach(group.options.indices, id: \.self) { i in
                    Button(group.options[i].displayName) { item.select(group.options[i], in: group) }
                }
            }
        }
    }
    func time(_ seconds: Double) -> String {
        String(format: "%d:%02d", Int(seconds) / 60, Int(seconds) % 60)
    }
    #if !SWIFT_PACKAGE
    func cast() async {
        let context = GCKCastContext.sharedInstance()
        guard let source = session.current, let client = context.sessionManager.currentCastSession?.remoteMediaClient
        else {
            message = "Verbinde zuerst ein Gerät über das Cast-Symbol."
            return
        }
        do {
            let url = try await session.casting.start(source, lan: true)
            let meta = GCKMediaMetadata(metadataType: .movie)
            meta.setString(session.record.title.name, forKey: kGCKMetadataKeyTitle)
            let media = GCKMediaInformationBuilder(contentURL: url)
            media.contentType = source.mime
            media.streamType = .buffered
            media.metadata = meta
            let request = GCKMediaLoadRequestDataBuilder()
            request.mediaInformation = media.build()
            request.startTime = session.record.position
            client.loadMedia(with: request.build())
            if session.playing { session.toggle() }
            context.presentDefaultExpandedMediaControls()
        } catch { message = error.localizedDescription }
    }
    #endif
}
private struct PlaybackChoices: View {
    @ObservedObject var session: Playback
    @ObservedObject var search: SearchSession
    @State private var gate: Verification?
    var body: some View {
        NavigationStack {
            List {
                if !session.problem.isEmpty { Text(session.problem).foregroundStyle(.orange) }
                if !search.finished && session.list.isEmpty { ProgressView("Suche …") }
                ForEach(session.list) { source in
                    Button(source.name) { session.select(source) }
                }
                ForEach(search.checks, id: \.provider) { result in
                    if let verification = result.gate {
                        Button(result.provider.rawValue + " · Bestätigen") { gate = verification }
                    } else {
                        Text(result.provider.rawValue + " · " + result.message).font(.caption)
                    }
                }
                Button("Erneut suchen") { session.prepare() }
            }.navigationTitle("Quellen").toolbar { Button("Schließen") { session.picking = false } }
                .sheet(item: $gate) { item in Browser(url: item.url) { session.prepare() } }
        }
    }
}
