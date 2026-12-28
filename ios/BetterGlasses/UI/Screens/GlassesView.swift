import SwiftUI

struct GlassesView: View {
    @ObservedObject var vm: MainViewModel
    let onOpenDevices: () -> Void
    @State private var sliderVolume: Double = 50
    @State private var pendingWrite: (title: String, message: String, action: () -> Void)?

    var body: some View {
        NavigationStack {
            List {
                if case .ready(let name, _) = vm.connection {
                    Section("Device Info") {
                        InfoRow(label: "Name", value: name ?? "Glasses")
                        InfoRow(label: "Battery", value: vm.snapshot.batteryPercent.map { "\($0)%" } ?? "Unknown")
                        InfoRow(label: "Firmware", value: vm.snapshot.firmware ?? "Unknown")
                        InfoRow(label: "Model", value: vm.snapshot.model ?? "Unknown")
                        InfoRow(label: "Serial", value: vm.snapshot.serial ?? "Unknown")
                        InfoRow(label: "Resolution", value: DeviceText.resolutionLabel(vm.snapshot.resolution))
                        InfoRow(label: "Volume", value: vm.snapshot.volume?.display ?? "Unknown")
                        InfoRow(label: "Wi-Fi support", value: vm.snapshot.wifiSupported.map { $0 ? "Yes" : "No" } ?? "Unknown")
                        InfoRow(label: "Coprocessor", value: DeviceText.coprocessorLabel(vm.snapshot.coprocessorType))
                    }

                    Section("Volume") {
                        HStack { Text("Media volume"); Spacer(); Text("\(Int(sliderVolume.rounded()))%") }
                        Slider(value: $sliderVolume, in: 0...100, step: 1)
                        Button("Apply volume") {
                            let val = Int(sliderVolume.rounded())
                            pendingWrite = ("Apply volume?", "The glasses will store \(val)%.", { vm.setVolume(val) })
                        }.disabled(vm.commandBusy)
                    }
                    .onChange(of: vm.snapshot.volume?.media) { if let v = $0 { sliderVolume = Double(v) } }
                    .onAppear { if let m = vm.snapshot.volume?.media { sliderVolume = Double(m) } }

                    Section("Capture Resolution") {
                        ForEach([0, 1, 2], id: \.self) { mode in
                            Button {
                                pendingWrite = ("Apply capture resolution?", "Set resolution to \(DeviceText.resolutionLabel(mode))?", { vm.setResolution(mode) })
                            } label: {
                                HStack {
                                    Text(DeviceText.resolutionLabel(mode))
                                    Spacer()
                                    if vm.snapshot.resolution == mode { Image(systemName: "checkmark").foregroundStyle(.teal) }
                                }
                            }.foregroundStyle(.primary)
                        }
                    }

                    Section("Recording Limits (minutes)") {
                        Picker("Video limit", selection: Binding(
                            get: { vm.snapshot.videoLimitMinutes ?? 5 },
                            set: { m in pendingWrite = ("Set video limit?", "Stop video recordings after \(m) min?", { vm.setVideoLimit(m) }) }
                        )) { ForEach([1, 5, 10, 30, 60], id: \.self) { Text("\($0) min").tag($0) } }

                        Picker("Audio limit", selection: Binding(
                            get: { vm.snapshot.audioLimitMinutes ?? 10 },
                            set: { m in pendingWrite = ("Set audio limit?", "Stop audio recordings after \(m) min?", { vm.setAudioLimit(m) }) }
                        )) { ForEach([5, 10, 30, 60, 120], id: \.self) { Text("\($0) min").tag($0) } }
                    }
                } else {
                    Section {
                        Text("Glasses are not connected.").foregroundStyle(.secondary)
                        Button("Find glasses", action: onOpenDevices)
                    }
                }
            }
            .navigationTitle("Glasses")
            .toolbar { if case .ready = vm.connection { Button { vm.refreshInfo() } label: { Image(systemName: "arrow.clockwise") } } }
            .alert(pendingWrite?.title ?? "", isPresented: Binding(
                get: { pendingWrite != nil },
                set: { if !$0 { pendingWrite = nil } }
            )) {
                Button("Apply") { pendingWrite?.action(); pendingWrite = nil }
                Button("Cancel", role: .cancel) { pendingWrite = nil }
            } message: { Text(pendingWrite?.message ?? "") }
        }
    }
}

private struct InfoRow: View {
    let label: String; let value: String
    var body: some View { HStack { Text(label).foregroundStyle(.secondary); Spacer(); Text(value) } }
}
