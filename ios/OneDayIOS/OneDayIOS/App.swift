import SwiftUI

@main
struct OneDayIOSApp: App {
    @StateObject private var state: AppState

    init() {
        let store = SQLiteStore()
        _state = StateObject(wrappedValue: AppState(store: store))
    }

    var body: some Scene {
        WindowGroup {
            AppRoot(state: state)
                .preferredColorScheme(.light)
        }
    }
}
