import SwiftUI
import VLCKitSPM

struct LiveView: View {
    @ObservedObject var vm: MainViewModel
    let onDismiss: () -> Void
    @State private var selectedQuality: StreamQuality = .balanced
    @State private var snapshotTrigger = false

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            switch vm.liveState {
            case .idle:
                VStack(spacing: 18) {
                    Image(systemName: "eyeglasses").font(.system(size: 56)).foregroundStyle(.white)
                    Text("Live view").font(.title2.bold()).foregroundStyle(.white)
                    Text("Opens the glasses Wi-Fi stream and plays RTSP over TCP.")
                        .multilineTextAlignment(.center).foregroundStyle(.white.opacity(0.75))
                    Picker("Quality", selection: $selectedQuality) {
                        ForEach(StreamQuality.allCases) { Text($0.label).tag($0) }
                    }.pickerStyle(.segmented).padding(.horizontal)
                    Button("Start live view") { vm.startLive(quality: selectedQuality) }.buttonStyle(.borderedProminent)
                    Button("Close") { vm.stopLive(); onDismiss() }.foregroundStyle(.white)
                }.padding(24)

            case .preparing(let stage):
                VStack(spacing: 14) {
                    ProgressView().tint(.white)
                    Text(stage).foregroundStyle(.white)
                    if let prompt = vm.manualWifiPrompt {
                        Text(prompt.reason).font(.caption).foregroundStyle(.white.opacity(0.8)).multilineTextAlignment(.center)
                        Button("Open Wi-Fi Settings") { vm.wifiController.openWifiSettings() }.buttonStyle(.bordered)
                    }
                    Button("Cancel") { vm.stopLive(); onDismiss() }.foregroundStyle(.white)
                }.padding()

            case .waitingWifiJoin(let ssid, _):
                VStack(spacing: 12) {
                    Text("Join Wi-Fi \"\(ssid)\"").foregroundStyle(.white).font(.headline)
                    Button("Open Settings") { vm.wifiController.openWifiSettings() }.buttonStyle(.borderedProminent)
                    Button("Cancel") { vm.stopLive(); onDismiss() }.foregroundStyle(.white)
                }

            case .playing(let urlString):
                ZStack(alignment: .top) {
                    VLCPlayerView(urlString: urlString, takeSnapshot: $snapshotTrigger) { img in
                        if let img { vm.saveSnapshotToPhotos(image: img) }
                    }.ignoresSafeArea()
                    HStack {
                        Button { vm.stopLive(); onDismiss() } label: {
                            Image(systemName: "xmark.circle.fill").font(.title2).foregroundStyle(.white)
                        }
                        Spacer()
                        Button { snapshotTrigger = true } label: {
                            Image(systemName: "camera.circle.fill").font(.title2).foregroundStyle(.white)
                        }
                    }
                    .padding()
                    .background(LinearGradient(colors: [.black.opacity(0.7), .clear], startPoint: .top, endPoint: .bottom))
                }

            case .failed(let error):
                VStack(spacing: 14) {
                    Text("Live view failed").font(.title3.bold()).foregroundStyle(.white)
                    Text(error.userMessage).foregroundStyle(.white.opacity(0.8)).multilineTextAlignment(.center)
                    Button("Retry") { vm.startLive(quality: selectedQuality) }.buttonStyle(.borderedProminent)
                    Button("Close") { vm.stopLive(); onDismiss() }.foregroundStyle(.white)
                }.padding(24)
            }
        }
        .onAppear { selectedQuality = vm.settings.quality; UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }
}

private struct VLCPlayerView: UIViewRepresentable {
    let urlString: String
    @Binding var takeSnapshot: Bool
    let onSnapshot: (UIImage?) -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> UIView {
        let container = UIView(); container.backgroundColor = .black
        let player = VLCMediaPlayer(); player.drawable = container
        if let url = URL(string: urlString) {
            let media = VLCMedia(url: url)
            media.addOption(":rtsp-tcp")
            media.addOption(":network-caching=200")
            media.addOption(":clock-jitter=0")
            player.media = media; player.play()
        }
        context.coordinator.player = player
        return container
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        if takeSnapshot {
            DispatchQueue.main.async {
                takeSnapshot = false
                guard let player = context.coordinator.player else { onSnapshot(nil); return }
                let path = FileManager.default.temporaryDirectory.appendingPathComponent("snap-\(UUID().uuidString).png").path
                player.saveVideoSnapshot(at: path, withWidth: 0, andHeight: 0)
                let image = UIImage(contentsOfFile: path)
                try? FileManager.default.removeItem(atPath: path)
                onSnapshot(image)
            }
        }
    }

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) {
        coordinator.player?.stop(); coordinator.player = nil
    }

    final class Coordinator { var player: VLCMediaPlayer? }
}
