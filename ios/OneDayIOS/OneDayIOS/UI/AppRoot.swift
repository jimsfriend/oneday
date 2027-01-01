import SwiftUI
import Combine

enum AppDestination: Equatable {
    case today(date: ODDate?)
    case search
    case stats
    case export
    case exportResult(ExportOutcome)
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
    var openedAt: Int64
    /// True when opened from the live clip / bottom button: range keeps the live chip colour.
    var isLiveRange: Bool = false
    var scrollToNowOnSave: Bool = false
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
    /// Direction of the last stack change, so page transitions slide the same way as Android.
    @Published var forward = true
    @Published var pendingScrollDate: ODDate? = nil
    @Published var shareCapture = false
    let timelineController: TimelineController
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

    /// True when launched by the Codemagic `ios-preview` workflow with a debug screen
    /// override: skip the notification permission alert so it does not cover screenshots.
    #if DEBUG
    private static let isPreviewRun = ProcessInfo.processInfo.environment["ONEDAY_DEBUG_SCREEN"] != nil
    #else
    private static let isPreviewRun = false
    #endif

    var current: AppDestination { stack.last ?? .today(date: nil) }
    var canPop: Bool { stack.count > 1 }
    var routeKey: String {
        switch current {
        case .today(let date):
            if let date = date { return "today-\(date.key)" }
            return "today"
        case .search: return "search"
        case .stats: return "stats"
        case .export: return "export"
        case .exportResult(let outcome): return "exportResult-\(outcome.url.lastPathComponent)"
        case .calendar: return "calendar"
        case .period: return "period"
        case .settings: return "settings"
        case .about: return "about"
        }
    }

    init(store: SQLiteStore) {
        self.store = store
        self.timeline = store.timeline
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        self.nowMillis = now
        let controller = TimelineController()
        controller.anchorMillis = dayStartMillis(ODDate.today(in: TimeZone.current), TimeZone.current)
        self.timelineController = controller
        _ = store.ensureInitialized(nowMillis: self.nowMillis, zone: self.zone)
        self.timeline = store.timeline
        observerCancel = store.observeTimeline { [weak self] data in
            self?.timeline = data
        }
        ticker = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
        if !AppState.isPreviewRun {
            NotificationManager.shared.requestAuthorization()
        }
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
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            if !Task.isCancelled { toast = nil }
        }
    }

    // MARK: Navigation

    func push(_ destination: AppDestination) {
        if destination == current { return }
        forward = true
        stack.append(destination)
    }

    func pop() {
        guard stack.count > 1 else { return }
        forward = false
        stack.removeLast()
    }

    func replaceRoot(_ destination: AppDestination) {
        forward = false
        stack = [destination]
    }

    func backToToday() {
        replaceRoot(.today(date: nil))
    }

    /// Calendar day tap: pop back to Today and let the shared timeline glide to that day's 00:00.
    func openDayFromCalendar(_ date: ODDate) {
        pendingScrollDate = date
        pop()
    }

    func consumePendingScrollDate() -> ODDate? {
        let date = pendingScrollDate
        pendingScrollDate = nil
        return date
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
        } else {
            // Android saveEditedClips always routes through editClipRange: shrinking a chip
            // stores the freed time on both sides as "待编辑" fringes (three chips total),
            // never stretching neighbouring segments.
            error = store.editClipRange(segmentId: ed.segmentIds[0], eventId: eventId, note: note,
                                        newStart: newStart, newEnd: newEnd, nowMillis: ed.openedAt)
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
        let live = timeline.segments.first(where: { $0.isLive })
        let liveStart = live?.startMillis ?? now
        addDraft = AddClipDraft(startMillis: startMillis ?? liveStart, endMillis: endMillis ?? now,
                                openedAt: now,
                                isLiveRange: startMillis == nil && endMillis == nil && live != nil,
                                scrollToNowOnSave: scrollToNowOnSave)
    }

    func cancelAddClip() { addDraft = nil }

    func saveAddClip(eventId: String?, note: String, start: Int64, end: Int64) {
        let scrollToNow = addDraft?.scrollToNowOnSave ?? false
        let err = store.createClip(startMillis: start, endMillis: end,
                                   eventId: eventId, note: note,
                                   nowMillis: Int64(Date().timeIntervalSince1970 * 1000))
        if let err = err { emit(err) }
        else {
            addDraft = nil
            emit("已记录")
            // Android addSavedScrollToNow: glide back to "now" only after a successful save.
            if scrollToNow {
                Task { @MainActor in
                    while !timelineController.isReady {
                        try? await Task.sleep(nanoseconds: 16_000_000)
                    }
                    timelineController.animateToMillis(
                        Int64(Date().timeIntervalSince1970 * 1000), viewportFraction: 0.68)
                }
            }
        }
    }

    func enterTimeEditMode(_ segmentId: String) -> Bool {
        guard editor == nil, timeEditMode == nil else { return false }
        if isVirtualFuture(segmentId) { return false }
        let all = timeline.segments
        let seg = all.first { $0.id == segmentId }
        // Virtual gaps are selectable too — they share the "待编辑" state with blank clips.
        if seg == nil && !isVirtualGap(segmentId) { return false }
        if let seg = seg, seg.endMillis == nil {
            emit("持续中的时间段不能编辑，请先记下一段")
            return false
        }
        timeEditMode = TimeEditMode(selectedIds: [segmentId],
                                    frozenAt: Int64(Date().timeIntervalSince1970 * 1000))
        return true
    }

    func exitTimeEditMode() {
        timeEditMode = nil
        mergeChoice = nil
        deleteChoice = false
    }

    func toggleSelection(_ id: String) {
        guard !isVirtualFuture(id) else { return }
        guard var mode = timeEditMode else { return }
        if mode.selectedIds.contains(id) { mode.selectedIds.remove(id) }
        else { mode.selectedIds.insert(id) }
        timeEditMode = mode
    }

    /// Android TodayViewModel.openMergeChoice: >=2 selected, no live clip selected or crossed,
    /// same category → merge immediately, otherwise open the data-source picker.
    func openMergeChoice() {
        guard let mode = timeEditMode else { return }
        let ids = Array(mode.selectedIds)
        if ids.count < 2 { emit("请至少选择两个时间段"); return }
        let all = timeline.segments
        struct Resolved { let id: String; let start: Int64; let end: Int64?; let stored: TimeSegment? }
        var resolved: [Resolved] = []
        for id in ids {
            if let seg = all.first(where: { $0.id == id }) {
                resolved.append(Resolved(id: id, start: seg.startMillis, end: seg.endMillis, stored: seg))
            } else if let gap = parseVirtualGap(id) {
                resolved.append(Resolved(id: id, start: gap.0, end: gap.1, stored: nil))
            }
        }
        if resolved.count != ids.count { emit("选中的时间段已变化，请重新选择"); return }
        if resolved.contains(where: { $0.end == nil }) { emit("持续中的时间段不能合并"); return }
        let firstStart = resolved.map { $0.start }.min() ?? 0
        let lastEnd = resolved.compactMap { $0.end }.max() ?? 0
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        if all.contains(where: { $0.startMillis < lastEnd && $0.endOr(now) > firstStart && $0.endMillis == nil }) {
            emit("持续中的时间段不能合并")
            return
        }
        let recorded = resolved.filter { $0.stored != nil && !($0.stored!.isBlankSlot) }
        let primary = recorded.first?.stored?.eventId
        if primary == nil || recorded.allSatisfy({ $0.stored!.eventId == primary }) {
            confirmMerge(sourceId: nil)
        } else {
            mergeChoice = ids
        }
    }

    func confirmMerge(sourceId: String?) {
        guard let mode = timeEditMode else { return }
        let ok = store.mergeSegments(ids: Array(mode.selectedIds), sourceId: sourceId,
                                     nowMillis: Int64(Date().timeIntervalSince1970 * 1000))
        mergeChoice = nil
        exitTimeEditMode()
        emit(ok ? "已合并 \(mode.selectedIds.count) 段" : "合并失败，请再试一次")
    }

    /// Android openDeleteChoice: only real (sealed) clips can be cleared.
    func openDeleteChoice() {
        guard let mode = timeEditMode else { return }
        let hasReal = timeline.segments.contains { mode.selectedIds.contains($0.id) && $0.endMillis != nil }
        if !hasReal {
            if !mode.selectedIds.isEmpty {
                timeEditMode = TimeEditMode(selectedIds: [], frozenAt: mode.frozenAt)
            }
            emit("空白时间段无需清空")
            return
        }
        deleteChoice = true
    }

    func cancelDeleteChoice() { deleteChoice = false }

    func confirmDeleteSelected() {
        guard let mode = timeEditMode else { return }
        if editorSaving { return }
        let all = timeline.segments
        let ids = all.filter { mode.selectedIds.contains($0.id) && $0.endMillis != nil }.map { $0.id }
        if ids.isEmpty {
            deleteChoice = false
            if !mode.selectedIds.isEmpty {
                timeEditMode = TimeEditMode(selectedIds: [], frozenAt: mode.frozenAt)
            }
            emit("空白时间段无需清空")
            return
        }
        // Android confirmDeleteSelected: delete the rows (time falls back to blank/待编辑
        // slots), then keep editing mode focused on the next clip after the removed range.
        let removed = all.filter { ids.contains($0.id) }
        let removedEnd = removed.map { $0.endMillis ?? 0 }.max() ?? 0
        let remaining = all.filter { !ids.contains($0.id) }
        let focus = remaining.first { $0.startMillis >= removedEnd }
            ?? remaining.last { $0.endMillis != nil }
        editorSaving = true
        let count = store.deleteSegments(ids: ids)
        editorSaving = false
        deleteChoice = false
        if count > 0 {
            if let focus = focus {
                timeEditMode = TimeEditMode(selectedIds: [focus.id], frozenAt: mode.frozenAt)
            } else {
                exitTimeEditMode()
            }
            emit("已清空 \(count) 段，恢复为空白")
        } else {
            emit("清空失败，请再试一次")
        }
    }

    func finalizeNotificationDone() {
        finishLive()
    }
}

// MARK: - Root

struct AppRoot: View {
    @ObservedObject var state: AppState

    var body: some View {
        ZStack(alignment: .bottom) {
            OneDayColors.background.ignoresSafeArea()
            // Android AppRoot: 260ms slide + fade between pages. Forward pushes enter from the
            // trailing edge; pops enter from the leading edge.
            currentView
                .id(state.routeKey)
                .transition(.asymmetric(
                    insertion: .move(edge: state.forward ? .trailing : .leading).combined(with: .opacity),
                    removal: .move(edge: state.forward ? .leading : .trailing).combined(with: .opacity)
                ))
            if let editor = state.editor {
                OneDaySheet(onDismiss: { state.closeEditor() }) {
                    ClipFormSheet(state: state, editor: editor)
                }
                .zIndex(50)
            }
            if let draft = state.addDraft {
                OneDaySheet(onDismiss: { state.cancelAddClip() }) {
                    AddClipSheet(state: state, draft: draft)
                }
                .zIndex(50)
            }
            if let ids = state.mergeChoice, !state.shareCapture {
                MergeSourceDialog(state: state, ids: ids)
                    .zIndex(60)
            }
            if !state.shareCapture, let toast = state.toast {
                Text(toast)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(OneDayColors.sheet)
                    .padding(.horizontal, 16).padding(.vertical, 8)
                    .background(OneDayColors.ink.opacity(0.92))
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                    .padding(.bottom, 94)
                    .transition(.opacity)
                    .zIndex(100)
            }
        }
        .animation(.easeOut(duration: 0.26), value: state.stack)
        .animation(.easeOut(duration: 0.18), value: state.toast)
        .fullScreenCover(isPresented: $state.categoryManagerOpen) {
            CategoryManageScreen(state: state)
        }
    }

    @ViewBuilder
    private var currentView: some View {
        switch state.current {
        case .today(let date):
            TodayScreen(state: state, initialDate: date, controller: state.timelineController)
        case .search:
            SearchScreen(state: state)
        case .stats:
            StatsScreen(state: state)
        case .export:
            ExportScreen(state: state)
        case .exportResult(let outcome):
            ExportResultScreen(state: state, outcome: outcome)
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

