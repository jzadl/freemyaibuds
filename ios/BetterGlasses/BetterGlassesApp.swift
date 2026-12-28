import SwiftUI

@main
struct BetterGlassesApp: App {
    @StateObject private var vm = MainViewModel()

    var body: some Scene {
        WindowGroup {
            RootView(vm: vm)
                .preferredColorScheme(colorScheme(for: vm.settings.theme))
        }
    }

    private func colorScheme(for pref: ThemePreference) -> ColorScheme? {
        switch pref {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}
