import SwiftUI

struct TodayScreen: View {
    @ObservedObject var state: AppState
    let initialDate: ODDate?
    @StateObject private var controller = TimelineController()
    @State private var viewingDate: ODDate
    @State private var showMore = false
    @State private var showShare = false

    init(state: AppState, initialDate: ODDate?) {
        self.state = state
        self.initialDate = initialDate
        _viewingDate = State(initialValue: initialDate ?? ODDate.today(in: state.zone))
    }

    private var liveSegment: TimeSegment? {
        state.timeline.segments.first { $0.isLive }
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            OneDayColors.background.ignoresSafeArea()

            VStack(spacing: 0) {
                TodayHeader(
                    date: viewingDate,
                    zone: state.zone,
                    backToToday: { viewingDate = ODDate.today(in: state.zone); controller.goToNow(state.nowMillis) },
                    onSearch: { state.push(.search) },
                    onStats: { state.push(.stats) },
                    onMore: { showMore = true }
                )
                .padding(.top, 8)
                .background(OneDayColors.background)

                TimelineCanvasView(
                    state: state, controller: controller, zone: state.zone,
                    segments: state.timeline.segments, events: state.timeline.events,
                    initialMinute: 0,
                    onTap: { clip in
                        if state.timeEditMode != nil {
                            if clip.segment.isBlankSlot || isVirtualGap(clip.segment.id) {
                                state.emit("未记录的时间请先补录分类或备注，再调整时间")
                            } else {
                                state.toggleSelection(clip.segment.id)
                            }
                        } else if clip.segment.isLive {
                            state.openAddClip()
                        } else {
                            state.openEditor(clip.segment)
                        }
                    },
                    onLongPress: { clip in
                        guard !clip.segment.isLive, !isVirtualFuture(clip.segment.id) else { return }
                        if state.timeEditMode == nil {
                            state.enterTimeEditMode(clip.segment.id)
                        } else {
                            state.toggleSelection(clip.segment.id)
                        }
                    }
                )
            }
            .ignoresSafeArea(edges: .bottom)

            // Back-to-now chip (bottom-left of the timeline, above the dock)
            if controller.nowVisible == false {
                Button {
                    controller.goToNow(state.nowMillis)
                } label: {
                    Text("回到现在")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundStyle(OneDayColors.primary)
                        .padding(.horizontal, 12).padding(.vertical, 7)
                        .background(OneDayColors.primaryContainer)
                        .clipShape(Capsule())
                }
                .padding(.leading, 14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.bottom, 92)
            }

            if let mode = state.timeEditMode {
                TimeEditDock(state: state, mode: mode)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 24)
            } else {
                TimerDock(
                    liveStart: liveSegment?.startMillis ?? state.nowMillis,
                    nowMillis: state.nowMillis,
                    liveColor: liveSegment.flatMap { seg in
                        state.timeline.events.first { $0.id == seg.eventId }.map { Color(argb: $0.colorArgb) }
                    } ?? OneDayColors.liveDot,
                    onFinish: { state.finishLive() },
                    onAdd: { state.openAddClip(scrollToNowOnSave: true) }
                )
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
        }
        .confirmationDialog("更多", isPresented: $showMore, titleVisibility: .hidden) {
            Button("分类设置") { state.categoryManagerOpen = true }
            Button("导出表格") { state.push(.export) }
            Button("分享今天") { showShare = true }
            Button("设置") { state.push(.settings) }
            Button("取消", role: .cancel) {}
        }
        .sheet(isPresented: $showShare) {
            ShareSheet(items: ["OneDay · \(formatDateHeader(viewingDate))"])
        }
        .onAppear {
            controller.anchorMillis = dayStartMillis(viewingDate, state.zone)
            let initialMinute = Float(state.nowMillis - controller.anchorMillis) / 60_000
            controller.goToNow(state.nowMillis)
            _ = initialMinute
        }
    }
}

private struct TodayHeader: View {
    let date: ODDate
    let zone: TimeZone
    let backToToday: () -> Void
    let onSearch: () -> Void
    let onStats: () -> Void
    let onMore: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Button(action: backToToday) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(formatDateHeader(date))
                        .font(.system(size: 20, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                    Text(LunarCalendar.labelFor(date).text)
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(OneDayColors.muted)
                }
            }
            Spacer()
            HeaderIconButton(icon: "magnifyingglass", action: onSearch)
            HeaderIconButton(icon: "chart.bar", action: onStats)
            HeaderIconButton(icon: "ellipsis.circle", action: onMore)
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 8)
    }
}

private struct HeaderIconButton: View {
    let icon: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(OneDayColors.inkSoft)
                .frame(width: 36, height: 36)
                .background(OneDayColors.field)
                .clipShape(Circle())
        }
    }
}

/// Android TimerDock: 204x62pt gradient + breathing ring, stopwatch + timer | "完成" + flag.
struct TimerDock: View {
    let liveStart: Int64
    let nowMillis: Int64
    let liveColor: Color
    let onFinish: () -> Void
    var onAdd: (() -> Void)? = nil
    @State private var pulse = false

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: 8) {
                Image(systemName: "stopwatch")
                    .font(.system(size: 19, weight: .bold))
                    .foregroundStyle(.white)
                Text(formatElapsed(nowMillis - liveStart))
                    .font(.system(size: 18, weight: .heavy, design: .monospaced))
                    .foregroundStyle(.white)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
            .onTapGesture { onAdd?() }

            Rectangle()
                .fill(Color.white.opacity(0.45))
                .frame(width: 1, height: 28)

            Button(action: onFinish) {
                HStack(spacing: 6) {
                    Text("完成")
                        .font(.system(size: 15, weight: .heavy))
                    Image(systemName: "flag.fill")
                        .font(.system(size: 16, weight: .bold))
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
            }
        }
        .frame(height: 62)
        .background(
            LinearGradient(colors: [OneDayColors.primary, OneDayColors.primaryDark],
                           startPoint: .leading, endPoint: .trailing)
        )
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .overlay(
            RoundedRectangle(cornerRadius: 18)
                .stroke(liveColor.opacity(pulse ? 0.85 : 0.25), lineWidth: pulse ? 2.5 : 1.2)
                .scaleEffect(pulse ? 1.015 : 1)
        )
        .shadow(color: OneDayColors.primary.opacity(0.28), radius: 12, y: 5)
        .onAppear { withAnimation(.easeInOut(duration: 1.2).repeatForever(autoreverses: true)) { pulse = true } }
    }
}

private struct TimeEditDock: View {
    @ObservedObject var state: AppState
    let mode: TimeEditMode

    var body: some View {
        VStack(spacing: 10) {
            HStack {
                Text("已选 \(mode.selectedIds.count) 段")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(OneDayColors.muted)
                Spacer()
                Button("取消") { state.exitTimeEditMode() }
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(OneDayColors.primary)
            }
            HStack(spacing: 10) {
                AuxButton(title: "合并", icon: "arrow.merge", tone: .primary) {
                    let selected = state.timeline.segments.filter { mode.selectedIds.contains($0.id) && !$0.isBlankSlot() }
                    let catIds = Set(selected.map { $0.eventId ?? "" })
                    if catIds.count > 1 {
                        state.mergeChoice = Array(mode.selectedIds)
                    } else {
                        state.confirmMerge(sourceId: nil)
                    }
                }
                AuxButton(title: "清空", icon: "trash", tone: .dangerSoft) {
                    state.deleteChoice = true
                }
            }
        }
        .padding(14)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .shadow(color: OneDayColors.scrim, radius: 12, y: 4)
        .alert("清空所选片段？", isPresented: $state.deleteChoice) {
            Button("清空", role: .destructive) { state.confirmClearSelection() }
            Button("取消", role: .cancel) {}
        }
        .sheet(item: Binding(
            get: { state.mergeChoice.map { MergeWrapper(ids: $0) } },
            set: { if $0 == nil { state.mergeChoice = nil } }
        )) { wrapper in
            MergeSourceDialog(state: state, ids: wrapper.ids)
        }
    }
}

struct MergeWrapper: Identifiable {
    var id: String { ids.joined(separator: ",") }
    let ids: [String]
}
