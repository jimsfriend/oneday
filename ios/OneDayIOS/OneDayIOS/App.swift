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
                .onAppear { Self.applyDebugLaunchScreenIfNeeded(state) }
        }
    }

    /// Debug-only hook used by the Codemagic `ios-preview` workflow: lets CI boot the
    /// simulator straight into a given screen/sheet so layout can be verified by screenshot
    /// without a TestFlight round trip. Never runs in Release builds.
    private static func applyDebugLaunchScreenIfNeeded(_ state: AppState) {
        #if DEBUG
        guard let mode = ProcessInfo.processInfo.environment["ONEDAY_DEBUG_SCREEN"],
              !mode.isEmpty else { return }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 800_000_000)
            switch mode {
            case "add":
                state.openAddClip()
            case "edit":
                if let seg = state.timeline.segments.first(where: { !$0.isLive && $0.endMillis != nil }) {
                    state.openEditor(seg)
                } else {
                    state.openAddClip()
                }
            case "calendar":
                state.push(.calendar)
            case "search":
                state.push(.search)
            case "settings":
                state.push(.settings)
            case "stats":
                state.push(.stats)
            case "export":
                state.push(.export)
            default:
                break
            }
        }
        #endif
    }
}
