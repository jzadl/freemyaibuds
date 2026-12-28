import SwiftUI

struct MediaView: View {
    @ObservedObject var vm: MainViewModel
    let onOpenDevices: () -> Void
    @State private var playingEntry: MediaEntry?

    var body: some View {
        NavigationStack {
            List {
                if case .ready = vm.connection {
                    Section("Glasses Media Server") {
                        if vm.mediaStarting {
                            HStack(spacing: 12) { ProgressView(); Text(vm.mediaStage ?? "Preparing…") }
                        } else if let base = vm.mediaBaseUrl {
                            Text("Connected: \(base)").font(.caption).foregroundStyle(.secondary)
                            Button("Refresh catalogue", action: vm.refreshCatalogue)
                            Button("End session", role: .destructive, action: vm.endMediaSession)
                        } else {
                            Button("Start media session", action: vm.startMediaSession)
                        }

                        if let prompt = vm.manualWifiPrompt {
                            VStack(alignment: .leading, spacing: 6) {
                                Text("Manual Wi-Fi join required").font(.subheadline.bold())
                                Text(prompt.reason).font(.caption)
                                if !prompt.password.isEmpty { Text("Password: \(prompt.password)").font(.caption.monospaced()) }
                                Button("Open iOS Settings") { vm.wifiController.openWifiSettings() }.buttonStyle(.bordered)
                            }
                        }
                        if let err = vm.mediaError { Text(err.userMessage).foregroundStyle(.red).font(.caption) }
                    }

                    if vm.mediaBaseUrl != nil {
                        Section("Glasses Catalogue (\(vm.catalogue.count))") {
                            if vm.transfer.running {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text("\(vm.transfer.fileName) (\(vm.transfer.fileIndex)/\(vm.transfer.fileCount))")
                                    ProgressView(value: vm.transfer.fraction)
                                    Button("Cancel", role: .destructive, action: vm.cancelTransfer)
                                }
                            } else if !vm.catalogue.isEmpty {
                                Button("Download all", action: vm.downloadAll)
                            }

                            ForEach(vm.catalogue, id: \.self) { name in
                                HStack {
                                    Text(name); Spacer()
                                    if vm.library.contains(where: { $0.name.hasSuffix("/\(name)") || $0.name == name }) {
                                        Text("Saved").font(.caption).foregroundStyle(.teal)
                                    } else {
                                        Button { vm.download(name: name) } label: { Image(systemName: "arrow.down.circle") }
                                            .disabled(vm.transfer.running)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Section {
                        Text("Connect the glasses first to browse their media server.").foregroundStyle(.secondary)
                        Button("Find glasses", action: onOpenDevices)
                    }
                }

                Section("On this iPhone (\(vm.library.count))") {
                    if vm.library.isEmpty {
                        Text("No downloaded media yet.").foregroundStyle(.secondary)
                    } else {
                        ForEach(vm.library) { entry in
                            HStack {
                                VStack(alignment: .leading) {
                                    Text(URL(fileURLWithPath: entry.name).lastPathComponent)
                                    Text(ByteCountFormatter.string(fromByteCount: entry.sizeBytes, countStyle: .file))
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                Button { playingEntry = entry } label: { Image(systemName: "play.circle") }
                                Button(role: .destructive) { vm.deleteMedia(entry) } label: { Image(systemName: "trash") }
                                    .buttonStyle(.borderless)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Media")
            .toolbar { Button { vm.refreshLibrary() } label: { Image(systemName: "arrow.clockwise") } }
            .fullScreenCover(item: $playingEntry) { entry in PlayerView(entry: entry) { playingEntry = nil } }
        }
    }
}
