import AVKit
import SwiftUI

struct PlayerView: View {
    let entry: MediaEntry
    let onClose: () -> Void

    private var fileURL: URL? { entry.localPath.map { URL(fileURLWithPath: $0) } }
    private var isImage: Bool {
        ["jpg", "jpeg", "png", "webp", "bmp", "gif"].contains(fileURL?.pathExtension.lowercased() ?? "")
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.black.ignoresSafeArea()
            if let fileURL {
                if isImage, let uiImage = UIImage(contentsOfFile: fileURL.path) {
                    Image(uiImage: uiImage).resizable().scaledToFit().frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    VideoPlayer(player: AVPlayer(url: fileURL)).ignoresSafeArea()
                }
            }
            Button(action: onClose) {
                Image(systemName: "xmark.circle.fill").font(.title).foregroundStyle(.white).padding()
            }
        }
    }
}
