import SwiftUI

/// 1:1 port of Android ui/search/SearchRoute.kt: typing alone shows nothing; only a submitted
/// query renders the frozen timeline with hit highlighting, status line, and prev/next stepper.
struct SearchScreen: View {
    @ObservedObject var state: AppState
    @StateObject private var controller: TimelineController
    @State private var query = ""
    @State private var submittedQuery = ""
    @State private var activeId: String? = nil
    @FocusState private var focused: Bool

    private let openedNow: Int64
    private let dayStart: Int64
    private let initialMinute: Float

    init(state: AppState) {
        self.state = state
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        self.openedNow = now
        let start = dayStartMillis(ODDate.today(in: state.zone), state.zone)
        self.dayStart = start
        self.initialMinute = Float(now - start) / 60_000
        let c = TimelineController()
        c.anchorMillis = start
        c.frozenNow = now
        _controller = StateObject(wrappedValue: c)
    }

    private var searched: Bool { !submittedQuery.isEmpty }
    private var pendingInput: Bool {
        query.trimmingCharacters(in: .whitespacesAndNewlines) != submittedQuery
    }
    private var actionLabel: String { searched && !pendingInput ? "取消" : "搜索" }
    private var actionEnabled: Bool { actionLabel == "取消" || !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    private var hits: [SearchHit] {
        searchTimeline(state.timeline.segments, state.timeline.events,
                       query: submittedQuery, nowMillis: openedNow)
    }
    private var tokens: [String] { searchTokens(submittedQuery) }
    private var hitIds: Set<String> { Set(hits.map { $0.segmentId }) }
    private var currentIndex: Int {
        guard !hits.isEmpty else { return -1 }
        if let idx = hits.firstIndex(where: { $0.segmentId == activeId }) { return idx }
        return hits.count - 1
    }
    private var activeHit: SearchHit? {
        currentIndex >= 0 ? hits[currentIndex] : nil
    }

    private var eventById: [String: EventType] {
        Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) })
    }
    private var activeSegment: TimeSegment? {
        guard let id = activeHit?.segmentId else { return nil }
        return state.timeline.segments.first { $0.id == id }
    }
    private var statusText: String {
        guard searched else { return "" }
        if hits.isEmpty { return "没有找到包含「\(submittedQuery)」的记录" }
        guard let hit = activeHit else { return "" }
        let day = dateComponents(hit.startMillis, state.zone)
        let name = activeSegment?.displayEvent(eventById)?.name ?? ""
        let prefix = "\(day.month)月\(day.day)日 \(formatRange(hit.startMillis, hit.endMillis, state.zone))"
        return name.isEmpty ? prefix : "\(prefix) · \(name)"
    }

    var body: some View {
        VStack(spacing: 0) {
            SearchHeader(
                query: $query, focused: $focused,
                searched: searched, statusText: statusText,
                counter: hits.isEmpty ? "0/0" : "\(currentIndex + 1)/\(hits.count)",
                canPrev: currentIndex > 0,
                canNext: currentIndex >= 0 && currentIndex < hits.count - 1,
                actionLabel: actionLabel, actionEnabled: actionEnabled,
                onBack: { state.pop() },
                onPrev: { if currentIndex > 0 { activeId = hits[currentIndex - 1].segmentId } },
                onNext: { if currentIndex >= 0 && currentIndex < hits.count - 1 { activeId = hits[currentIndex + 1].segmentId } },
                onClear: {
                    query = ""
                    submittedQuery = ""
                    activeId = nil
                },
                onAction: {
                    if actionLabel == "取消" {
                        query = ""
                        submittedQuery = ""
                        activeId = nil
                    } else {
                        submitSearch()
                    }
                }
            )

            if !searched {
                Text("输入关键词后点击搜索")
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(OneDayColors.muted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.bottom, 96)
            } else if hits.isEmpty {
                VStack(spacing: 6) {
                    Text("没有找到相关记录")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                    Text("试试其他关键词，或按分类名称搜索")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(OneDayColors.muted)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.bottom, 96)
            } else {
                TimelineCanvasView(
                    state: state, controller: controller, zone: state.zone,
                    segments: state.timeline.segments, events: state.timeline.events,
                    hideLiveChip: true, searchTokens: tokens, hitIds: hitIds,
                    activeHitId: activeId,
                    initialMinute: initialMinute, minZoomFit: true,
                    onTap: { clip in
                        guard hitIds.contains(clip.segment.id) else { return }
                        guard let seg = state.timeline.segments.first(where: { $0.id == clip.segment.id }) else { return }
                        state.openEditor(seg)
                    },
                    onLongPress: { clip in
                        guard hitIds.contains(clip.segment.id) else { return }
                        guard let seg = state.timeline.segments.first(where: { $0.id == clip.segment.id }) else { return }
                        state.openEditor(seg)
                    }
                )
            }
        }
        .background(OneDayColors.background)
        .onAppear {
            Task {
                try? await Task.sleep(nanoseconds: 320_000_000)
                focused = true
            }
        }
        .onChange(of: submittedQuery) { _ in syncActiveHit() }
        .onChange(of: activeId) { _ in focusActiveHit() }
    }

    private func submitSearch() {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        submittedQuery = trimmed
        focused = false
        syncActiveHit()
        focusActiveHit()
    }

    private func syncActiveHit() {
        if submittedQuery.isEmpty || hits.isEmpty {
            activeId = nil
        } else if !hits.contains(where: { $0.segmentId == activeId }) {
            activeId = hits.last?.segmentId
        }
    }

    private func focusActiveHit() {
        guard let hit = activeId.flatMap({ id in hits.first(where: { $0.segmentId == id }) }) else { return }
        Task {
            while !controller.isReady {
                try? await Task.sleep(nanoseconds: 16_000_000)
            }
            controller.focusRange(startMillis: hit.startMillis, endMillis: hit.endMillis,
                                  viewportFraction: 0.5)
        }
    }
}

private struct SearchHeader: View {
    @Binding var query: String
    @FocusState.Binding var focused: Bool
    let searched: Bool
    let statusText: String
    let counter: String
    let canPrev: Bool
    let canNext: Bool
    let actionLabel: String
    let actionEnabled: Bool
    let onBack: () -> Void
    let onPrev: () -> Void
    let onNext: () -> Void
    let onClear: () -> Void
    let onAction: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Button(action: onBack) {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(OneDayColors.ink)
                        .frame(width: 32, height: 32)
                        .background(OneDayColors.field)
                        .clipShape(Circle())
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.92))
                Spacer().frame(width: 8)
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 18))
                        .foregroundStyle(OneDayColors.muted)
                    ZStack(alignment: .leading) {
                        if query.isEmpty {
                            Text("搜索备注或分类")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(OneDayColors.muted)
                                .lineLimit(1)
                        }
                        TextField("", text: $query)
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(OneDayColors.ink)
                            .focused($focused)
                            .submitLabel(.search)
                            .onSubmit { if actionEnabled { onAction() } }
                    }
                    if !query.isEmpty {
                        Button(action: onClear) {
                            Image(systemName: "xmark")
                                .font(.system(size: 16))
                                .foregroundStyle(OneDayColors.muted)
                                .frame(width: 26, height: 26)
                                .clipShape(Circle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 12)
                .frame(height: 42)
                .background(OneDayColors.field)
                .clipShape(Capsule())
                Spacer().frame(width: 4)
                Button(action: onAction) {
                    Text(actionLabel)
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(actionEnabled ? OneDayColors.primaryDark : OneDayColors.muted)
                        .lineLimit(1)
                        .padding(.horizontal, 8)
                        .frame(minWidth: 52, height: 42)
                        .contentShape(RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.96))
                .disabled(!actionEnabled)
                .id(actionEnabled)
            }
            .padding(.horizontal, 12)
            .frame(height: 46)

            Spacer().frame(height: 2)
            HStack(spacing: 0) {
                Text(statusText)
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(OneDayColors.muted)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if searched {
                    AuxIconButton(icon: "chevron.up", tone: .tinted, disabled: !canPrev, action: onPrev)
                    Text(counter)
                        .font(.system(size: 12, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                        .padding(.horizontal, 8)
                    AuxIconButton(icon: "chevron.down", tone: .tinted, disabled: !canNext, action: onNext)
                }
            }
            .padding(.horizontal, 16)
            .frame(height: 32)
        }
        .background(OneDayColors.background)
        .padding(.top, 8)
        .padding(.bottom, 4)
    }
}
