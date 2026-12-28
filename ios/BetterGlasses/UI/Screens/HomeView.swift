import SwiftUI

struct HomeView: View {
    @ObservedObject var vm: MainViewModel
    let onOpenDevices: () -> Void
    let onOpenLive: () -> Void
    let onOpenMedia: () -> Void

    var body: some View {
        NavigationStack {
            List {
                Section {
                    switch vm.connection {
                    case .ready(let name, let id):
                        VStack(alignment: .leading, spacing: 10) {
                            HStack {
                                Label(name ?? "Glasses", systemImage: "eyeglasses").font(.headline)
                                Spacer()
                                if vm.commandBusy { ProgressView() }
                                else { Button { vm.refreshInfo() } label: { Image(systemName: "arrow.clockwise") } }
                            }
                            Text("Connected · \(id.uuidString.suffix(6))").font(.caption).foregroundStyle(.secondary)
                            HStack(spacing: 12) {
                                MetricTile(title: "Battery", value: vm.snapshot.batteryPercent.map { "\($0)%" } ?? "—")
                                MetricTile(title: "Firmware", value: vm.snapshot.firmware ?? "—")
                            }
                            Text([vm.snapshot.model, vm.snapshot.serial].compactMap { $0 }.joined(separator: " · "))
                                .font(.caption).foregroundStyle(.secondary)
                        }.padding(.vertical, 4)

                    case .connecting, .discovering:
                        HStack(spacing: 12) { ProgressView(); Text(vm.connection.label) }

                    case .failed(let error):
                        VStack(alignment: .leading, spacing: 8) {
                            Text(error.userMessage).foregroundStyle(.red)
                            HStack {
                                Button("Find glasses", action: onOpenDevices)
                                if vm.settings.lastIdentifier != nil { Button("Reconnect", action: vm.connectLast) }
                            }.buttonStyle(.bordered)
                        }

                    case .disconnected:
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Connect your glasses").font(.headline)
                            Text("Scan for the fdb3 Bluetooth LE service, then connect. Classic audio is paired separately in iOS Settings -> Bluetooth.")
                                .font(.subheadline).foregroundStyle(.secondary)
                            HStack {
                                Button("Find glasses", action: onOpenDevices).buttonStyle(.borderedProminent)
                                if vm.settings.lastIdentifier != nil {
                                    Button("Reconnect", action: vm.connectLast).buttonStyle(.bordered)
                                }
                            }
                        }.padding(.vertical, 4)
                    }
                }

                if case .ready = vm.connection {
                    Section("Actions") {
                        Button(action: onOpenLive) { Label("Live view (RTSP)", systemImage: "video") }
                        Button(action: onOpenMedia) { Label("Media browser & download", systemImage: "photo.on.rectangle") }
                        Button(action: vm.takePhoto) { Label("Take photo", systemImage: "camera") }.disabled(vm.captureBusy)
                        Button(action: vm.toggleVideoRecording) {
                            Label(vm.isRecording ? "Stop video recording" : "Start video recording",
                                  systemImage: vm.isRecording ? "stop.circle" : "record.circle")
                        }.disabled(vm.captureBusy)
                    }
                }
            }.navigationTitle("Better Glasses")
        }
    }
}

private struct MetricTile: View {
    let title: String; let value: String
    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.caption).foregroundStyle(.secondary)
            Text(value).font(.headline)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(10)
        .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 10))
    }
}
