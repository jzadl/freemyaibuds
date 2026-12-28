import SwiftUI

struct RootView: View {
    @ObservedObject var vm: MainViewModel
    @State private var selectedTab = 0
    @State private var showLive = false

    var body: some View {
        Group {
            if !vm.settings.onboardingDone {
                OnboardingView(vm: vm)
            } else {
                TabView(selection: $selectedTab) {
                    HomeView(vm: vm, onOpenDevices: { selectedTab = 1 }, onOpenLive: { showLive = true }, onOpenMedia: { selectedTab = 3 })
                        .tabItem { Label("Home", systemImage: "house") }.tag(0)
                    DevicesView(vm: vm)
                        .tabItem { Label("Devices", systemImage: "dot.radiowaves.left.and.right") }.tag(1)
                    GlassesView(vm: vm, onOpenDevices: { selectedTab = 1 })
                        .tabItem { Label("Glasses", systemImage: "eyeglasses") }.tag(2)
                    MediaView(vm: vm, onOpenDevices: { selectedTab = 1 })
                        .tabItem { Label("Media", systemImage: "photo.on.rectangle.angled") }.tag(3)
                    SettingsView(vm: vm)
                        .tabItem { Label("Settings", systemImage: "gearshape") }.tag(4)
                }
                .fullScreenCover(isPresented: $showLive) { LiveView(vm: vm, onDismiss: { showLive = false }) }
            }
        }
        .overlay(alignment: .bottom) {
            if let msg = vm.toastMessage {
                Text(msg)
                    .font(.footnote.weight(.medium))
                    .foregroundColor(.white)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(.black.opacity(0.82), in: Capsule())
                    .padding(.bottom, 64)
                    .onTapGesture { vm.toastMessage = nil }
                    .task(id: msg) {
                        try? await Task.sleep(nanoseconds: 3_000_000_000)
                        if vm.toastMessage == msg { vm.toastMessage = nil }
                    }
            }
        }
    }
}
