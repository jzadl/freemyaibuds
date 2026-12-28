import Foundation

@MainActor
final class SettingsStore: ObservableObject {
    @Published private(set) var settings: AppSettings
    private let key = "better_glasses_settings_v1"
    private let defaults = UserDefaults.standard

    init() {
        if let data = defaults.data(forKey: key), let decoded = try? JSONDecoder().decode(AppSettings.self, from: data) {
            self.settings = decoded
        } else {
            self.settings = AppSettings()
        }
    }

    func update(_ mutate: (inout AppSettings) -> Void) {
        var copy = settings
        mutate(&copy)
        settings = copy
        if let data = try? JSONEncoder().encode(copy) { defaults.set(data, forKey: key) }
    }

    func rememberDevice(identifier: UUID, name: String?) {
        update { $0.lastIdentifier = identifier.uuidString; $0.lastName = name }
    }

    func forgetDevice() {
        update { $0.lastIdentifier = nil; $0.lastName = nil }
    }
}
