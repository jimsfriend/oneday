import SwiftUI
import Combine

enum AppDestination: Equatable {
    case today(date: ODDate?)
    case search
    case stats
    case export
    case exportResult(URL)
    case calendar
    case period
    case settings
    case about
}

struct ClipEditor: Identifiable {
    let id = UUID()
    let segmentIds: [String]
    let startMillis: Int64
    let endMillis: Int64?
    let eventId: String?
    let note: String
    let syntheticRange: (Int64, Int64)?
    let openedAt: Int64
}

struct AddClipDraft {
    var startMillis: Int64
    var endMillis: Int64
}

struct TimeEditMode {
    var selectedIds: Set<String> = []
    var frozenAt: Int64
}

/// Shared observable state (Android TodayViewModel equivalent), driven by SQLiteStore.
@MainActor
final class AppState: ObservableObject {
    let store: SQLiteStore
    var zone: TimeZone = .current
    private var ticker: Timer?
    private var observerCancel: (() -> Void)?
    private var toastTask: Task<Void, Never>?

    @Published var timeline: TimelineData
    @Published var nowMillis: Int64
    @Published var stack: [AppDestination] = [.today(date: nil)]
    @Published var toast: String? = nil
    @Published var editor: ClipEditor? = nil
    @Published var editorSaving = false
    @Published var editorError: String? = nil
    @Published var addDraft: AddClipDraft? = nil
    @Published var timeEditMode: TimeEditMode? = nil
    @Published var mergeChoice: [String]? = nil
    @Published var deleteChoice = false
    @Published var exporting = false
    @Published var categoryManagerOpen = false

    var current: AppDestination { stack.last ?? .today(date: nil) }
    var canPop: Bool { stack.count > 1 }

    init(store: SQLiteStore) {
        self.store = store
        self.timeline = store.timeline
        self.nowMillis = Int64(Date().timeIntervalSince1970 * 1000)
        _ = store.ensureInitialized(nowMillis: self.nowMillis, zone: self.zone)
        self.timeline = store.timeline
        observerCancel = store.observeTimeline { [weak self] data in
            self?.timeline = data
        }
        ticker = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
        NotificationManager.shared.requestAuthorization()
        NotificationManager.shared.onDoneAction = { [weak self] in self?.finishLive() }
    }

    deinit {
        ticker?.invalidate()
        observerCancel?()
    }

    private func tick() {
        nowMillis = Int64(Date().timeIntervalSince1970 * 1000)
        if let live = timeline.segments.first(where: { $0.isLive }) {
            NotificationManager.shared.updateLive(liveStart: live.startMillis,
                                                   categoryName: live.displayEvent(
                                                       Dictionary(uniqueKeysWithValues: timeline.events.map { ($0.id, $0) })
                                                   )?.name)
        }
    }

    func emit(_ message: String) {
        toast = message
        toastTask?.cancel()
        toastTask = Task {
            try? await Task.sleep(nanoseconds: 2_200_000_000)
            if !Task.isCancelled { toast = nil }
        }
    }

    // MARK: Navigation

    func push(_ destination: AppDestination) {
        if destination == current { return }
        stack.append(destination)
    }

    func pop() {
        if stack.count > 1 { stack.removeLast() }
    }

    func replaceRoot(_ destination: AppDestination) {
        stack = [destination]
    }

    func backToToday() {
        replaceRoot(.today(date: nil))
    }

    // MARK: Recording

    /// Android TimerDock / notification "完成": seal the live clip and start a fresh live tail.
    func finishLive() {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        guard let live = timeline.segments.first(where: { $0.isLive }) else {
            emit("时间轴还在初始化，请稍候")
            return
        }
        let liveId = live.id
        let newLiveId = "live-\(UUID().uuidString)"
        if store.confirmCut(liveId: liveId, newLiveId: newLiveId, cutAt: now,
                            eventId: nil, note: "", nowMillis: now) {
            emit("已完成 🚩")
        } else {
            emit("保存失败，请稍后再试")
        }
    }

    func completeLiveAndOpenEditor() {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        guard let live = timeline.segments.first(where: { $0.isLive }) else { return }
        guard store.confirmCut(liveId: live.id, newLiveId: "live-\(UUID().uuidString)",
                               cutAt: now, eventId: nil, note: "", nowMillis: now) else { return }
        let sealed = store.timeline.segments.first { $0.id == live.id }
        editor = ClipEditor(segmentIds: [live.id], startMillis: live.startMillis,
                            endMillis: now, eventId: nil, note: "",
                            syntheticRange: nil, openedAt: now)
        if sealed == nil { emit("已完成") }
    }

    // MARK: Sheets

    func openEditor(_ segment: TimeSegment) {
        if isVirtualGap(segment.id), let (s, e) = parseVirtualGap(segment.id) {
            editor = ClipEditor(segmentIds: [segment.id], startMillis: s, endMillis: e,
                                eventId: nil, note: "", syntheticRange: (s, e),
                                openedAt: Int64(Date().timeIntervalSince1970 * 1000))
        } else {
            editor = ClipEditor(segmentIds: [segment.id], startMillis: segment.startMillis,
                                endMillis: segment.endMillis, eventId: segment.eventId,
                                note: segment.note, syntheticRange: nil,
                                openedAt: Int64(Date().timeIntervalSince1970 * 1000))
        }
        editorError = nil
    }

    func closeEditor() {
        editor = nil
        editorError = nil
    }

    func saveEditor(eventId: String?, note: String, newStart: Int64, newEnd: Int64?) {
        guard let ed = editor else { return }
        editorSaving = true
        let error: String?
        if let (s, e) = ed.syntheticRange {
            error = store.insertDaySegment(startMillis: s, endMillis: e, eventId: eventId,
                                           note: note, nowMillis: ed.openedAt)
        } else if ed.endMillis == nil {
            error = store.editClipRange(segmentId: ed.segmentIds[0], eventId: eventId, note: note,
                                        newStart: newStart, newEnd: newEnd, nowMillis: ed.openedAt)
        } else {
            error = store.editSegment(segmentId: ed.segmentIds[0], eventId: eventId, note: note,
                                      newStart: newStart, newEnd: newEnd,
                                      nowMillis: ed.openedAt, zone: zone)
        }
        editorSaving = false
        if let error = error {
            editorError = error
        } else {
            closeEditor()
            emit("已保存")
        }
    }

    func openAddClip(startMillis: Int64? = nil, endMillis: Int64? = nil, scrollToNowOnSave: Bool = false) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let liveStart = timeline.segments.first(where: { $0.isLive })?.startMillis ?? now
        addDraft = AddClipDraft(startMillis: startMillis ?? liveStart, endMillis: endMillis ?? now)
    }

    func cancelAddClip() { addDraft = nil }

    func saveAddClip(eventId: String?, note: String, start: Int64, end: Int64) {
        let err = store.createClip(startMillis: start, endMillis: end,
                                   eventId: eventId, note: note,
                                   nowMillis: Int64(Date().timeIntervalSince1970 * 1000))
        if let err = err { emit(err) }
        else { addDraft = nil; emit("已记录") }
    }

    func enterTimeEditMode(_ segmentId: String) {
        timeEditMode = TimeEditMode(selectedIds: [segmentId],
                                    frozenAt: Int64(Date().timeIntervalSince1970 * 1000))
    }

    func exitTimeEditMode() {
        timeEditMode = nil
        mergeChoice = nil
        deleteChoice = false
    }

    func toggleSelection(_ id: String) {
        guard var mode = timeEditMode else { return }
        if mode.selectedIds.contains(id) { mode.selectedIds.remove(id) }
        else { mode.selectedIds.insert(id) }
        timeEditMode = mode
    }

    func confirmMerge(sourceId: String?) {
        guard let mode = timeEditMode else { return }
        let ok = store.mergeSegments(ids: Array(mode.selectedIds), sourceId: sourceId,
                                     nowMillis: Int64(Date().timeIntervalSince1970 * 1000))
        mergeChoice = nil
        exitTimeEditMode()
        emit(ok ? "已合并 \(mode.selectedIds.count) 段" : "合并失败，请再试一次")
    }

    func confirmClearSelection() {
        guard let mode = timeEditMode else { return }
        let n = store.clearSegments(ids: Array(mode.selectedIds),
                                    nowMillis: Int64(Date().timeIntervalSince1970 * 1000))
        deleteChoice = false
        exitTimeEditMode()
        emit("已清空 \(n) 段")
    }

    func finalizeNotificationDone() {
        finishLive()
    }
}

// MARK: - Root

struct AppRoot: View {
    @ObservedObject var state: AppState

    var body: some View {
        ZStack(alignment: .top) {
            OneDayColors.background.ignoresSafeArea()
            currentView
            if let toast = state.toast {
                Text(toast)
                    .font(.system(size: 13.5, weight: .semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(OneDayColors.ink.opacity(0.92))
                    .clipShape(Capsule())
                    .padding(.top, 54)
                    .transition(.opacity)
                    .zIndex(100)
            }
        }
        .animation(.easeOut(duration: 0.18), value: state.toast)
        .sheet(item: Binding(
            get: { state.editor.map { EditorWrapper(editor: $0) } },
            set: { if $0 == nil { state.closeEditor() } }
        )) { wrapper in
            ClipFormSheet(state: state, editor: wrapper.editor)
        }
        .sheet(item: Binding(
            get: { state.addDraft.map { AddDraftWrapper(draft: $0) } },
            set: { if $0 == nil { state.cancelAddClip() } }
        )) { wrapper in
            AddClipSheet(state: state, draft: wrapper.draft)
        }
        .fullScreenCover(isPresented: $state.categoryManagerOpen) {
            CategoryManageScreen(state: state)
        }
    }

    @ViewBuilder
    private var currentView: some View {
        switch state.current {
        case .today(let date):
            TodayScreen(state: state, initialDate: date)
        case .search:
            SearchScreen(state: state)
        case .stats:
            StatsScreen(state: state)
        case .export:
            ExportScreen(state: state)
        case .exportResult(let url):
            ExportResultScreen(state: state, url: url)
        case .calendar:
            CalendarScreen(state: state)
        case .period:
            PeriodScreen(state: state)
        case .settings:
            SettingsScreen(state: state)
        case .about:
            AboutScreen(state: state)
        }
    }
}

struct EditorWrapper: Identifiable {
    var id: UUID { editor.id }
    let editor: ClipEditor
}

struct AddDraftWrapper: Identifiable {
    var id: String { "\(draft.startMillis)-\(draft.endMillis)" }
    let draft: AddClipDraft
}
