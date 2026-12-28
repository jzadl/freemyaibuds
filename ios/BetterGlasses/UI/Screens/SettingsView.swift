import SwiftUI

struct SettingsView: View {
    @ObservedObject var vm: MainViewModel
    @State private var shareURL: URL?

    var body: some View {
        NavigationStack {
            Form {
                Section("Appearance") {
                    Picker("Theme", selection: Binding(
                        get: { vm.settings.theme },
                        set: { m in vm.settingsStore.update { $0.theme = m } }
                    )) { ForEach(ThemePreference.allCases) { Text($0.label).tag($0) } }
                }

                Section("Live Video") {
                    Picker("Preferred quality", selection: Binding(
                        get: { vm.settings.quality },
                        set: { q in vm.settingsStore.update { $0.quality = q } }
                    )) { ForEach(StreamQuality.allCases) { Text($0.label).tag($0) } }
                }

                Section("Wi-Fi Mode (0xE6)") {
                    Picker("Mode", selection: Binding(
                        get: { vm.settings.wifiMode },
                        set: { m in vm.settingsStore.update { $0.wifiMode = m } }
                    )) { ForEach(WifiConfigMode.allCases) { Text($0.label).tag($0) } }

                    if vm.settings.wifiMode == .station {
                        TextField("Wi-Fi SSID", text: Binding(
                            get: { vm.settings.stationSsid },
                            set: { s in vm.settingsStore.update { $0.stationSsid = s } }
                        ))
                        SecureField("Wi-Fi Password", text: Binding(
                            get: { vm.settings.stationPassword },
                            set: { p in vm.settingsStore.update { $0.stationPassword = p } }
                        ))
                    }
                }

                Section("Media Sync") {
                    Toggle("Delete from glasses after download", isOn: Binding(
                        get: { vm.settings.deleteAfterSync },
                        set: { v in vm.settingsStore.update { $0.deleteAfterSync = v } }
                    ))
                }

                Section("Device") {
                    LabeledContent("Saved glasses", value: vm.settings.lastName ?? "None")
                    LabeledContent("State", value: vm.connection.label)
                    Button("Disconnect", action: vm.disconnect).disabled(vm.connection == .disconnected)
                    Button("Forget saved glasses", role: .destructive) {
                        vm.settingsStore.forgetDevice(); vm.disconnect()
                    }.disabled(vm.settings.lastIdentifier == nil)
                }

                Section("Diagnostics") {
                    Button("Export diagnostics report") { shareURL = vm.buildDiagnosticsReport() }
                    Button("Show onboarding again") { vm.settingsStore.update { $0.onboardingDone = false } }
                }
            }
            .navigationTitle("Settings")
            .sheet(item: Binding(
                get: { shareURL.map(ShareItem.init(url:)) },
                set: { if $0 == nil { shareURL = nil } }
            )) { ShareSheet(url: $0.url) }
        }
    }
}

private struct ShareItem: Identifiable { let id = UUID(); let url: URL }

private struct ShareSheet: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
