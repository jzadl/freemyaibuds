import AVKit
import SwiftUI

struct DevicesView: View {
    @ObservedObject var vm: MainViewModel

    var body: some View {
        NavigationStack {
            List {
                Section("Bluetooth LE Control (fdb3)") {
                    HStack {
                        Text(vm.scan.scanning ? "Scanning nearby…" : "Scan for glasses")
                        Spacer()
                        if vm.scan.scanning { ProgressView().padding(.trailing, 6); Button("Stop", action: vm.stopScan) }
                        else { Button("Scan", action: vm.startScan) }
                    }
                    if let err = vm.scan.error { Text(err.userMessage).foregroundStyle(.red).font(.caption) }

                    ForEach(vm.scan.results) { device in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 6) {
                                    Text(device.name ?? "Unnamed device").font(.body.weight(.medium))
                                    if device.likelyGlasses {
                                        Text("Glasses").font(.caption2.bold())
                                            .padding(.horizontal, 6).padding(.vertical, 2)
                                            .background(.teal.opacity(0.18), in: Capsule())
                                    }
                                }
                                Text("\(device.identifier.uuidString.prefix(8)) · RSSI \(device.rssi)")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Button("Connect") { vm.connect(identifier: device.identifier, name: device.name) }
                                .buttonStyle(.bordered)
                        }
                    }
                }

                Section("Audio Output (A2DP / HFP)") {
                    HStack {
                        Text("Select Bluetooth audio route")
                        Spacer()
                        RoutePickerRepresentable().frame(width: 36, height: 36)
                    }
                    Text("Pair the glasses for music and calls in iOS Settings -> Bluetooth. CoreBluetooth handles control commands separately.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }.navigationTitle("Devices")
        }
    }
}

private struct RoutePickerRepresentable: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let picker = AVRoutePickerView(); picker.prioritizesVideoDevices = false; return picker
    }
    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}
