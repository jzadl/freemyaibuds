import SwiftUI

struct OnboardingView: View {
    @ObservedObject var vm: MainViewModel
    @State private var accepted = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Image(systemName: "eyeglasses").font(.system(size: 54)).foregroundStyle(.teal).padding(.top, 16)
                Text("Better Glasses").font(.largeTitle.bold())
                Text("An independent companion for AI camera glasses. Talks directly to the glasses over Bluetooth LE and local Wi-Fi—no vendor account or telemetry.")
                    .foregroundStyle(.secondary)
                VStack(alignment: .leading, spacing: 12) {
                    Label("Experimental software reconstructed from the stock app. Keep the stock app available while testing.", systemImage: "exclamationmark.shield")
                    Divider()
                    Label("Safety policy: firmware flashing (0xED), factory reset (0x24), and pair wipe (0x2F) are blocked.", systemImage: "checkmark.shield")
                    Divider()
                    Label("No vendor cloud: photos, video, and controls stay between your iPhone and the glasses.", systemImage: "wifi")
                }
                .font(.subheadline).padding()
                .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 16))

                Toggle("I understand this is experimental and accept responsibility for the commands sent.", isOn: $accepted)
                    .font(.subheadline)
                Button { vm.settingsStore.update { $0.onboardingDone = true } } label: {
                    Text("Get started").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent).disabled(!accepted)
            }.padding(24)
        }
    }
}
