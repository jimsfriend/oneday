import SwiftUI

struct TodayScreen: View {
    @ObservedObject var state: AppState
    let initialDate: ODDate?
    @StateObject private var controller: TimelineController
    @State private var viewingDate: ODDate
    @State private var showShare = false

    init(state: AppState, initialDate: ODDate?) {
        self.state = state
        self.initialDate = initialDate
        let date = initialDate ?? ODDate.today(in: state.zone)
        _viewingDate = State(initialValue: date)
        let c = TimelineController()
        // Set the anchor before onGeometryChange so initial scrollY / NOW framing is
        // never computed against anchorMillis = 0 (1970) when geometry fires first.
        c.anchorMillis = dayStartMillis(date, state.zone)
        _controller = StateObject(wrappedValue: c)
    }

    private var liveSegment: TimeSegment? {
        state.timeline.segments.first { $0.isLive }
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            OneDayColors.background.ignoresSafeArea()

            VStack(spacing: 0) {
                if let mode = state.timeEditMode {
                    TimeEditTopBar(count: mode.selectedIds.count) { state.exitTimeEditMode() }
                } else {
                    TodayHeader(
                        date: viewingDate,
                        zone: state.zone,
                        onOpenCalendar: { state.push(.calendar) },
                        onResetScale: { controller.zoomToStop(3, focusY: Float(controller.viewportSize.height) / 2) },
                        onSearch: { state.push(.search) },
                        onStats: { state.push(.stats) },
                        onMore: {
                            state.push(.settings)
                        },
                        onOpenCategoryManager: { state.categoryManagerOpen = true },
                        onOpenExport: { state.push(.export) },
                        onExport: { showShare = true }
                    )
                }

                TimelineCanvasView(
                    state: state, controller: controller, zone: state.zone,
                    segments: state.timeline.segments, events: state.timeline.events,
                    initialMinute: Float((state.nowMillis - controller.anchorMillis) / 60_000),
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

            // Back-to-now chip: Sun yellow, 34pt tall, dot + "NOW" (Android BackToNowChip).
            if !controller.nowVisible {
                Button { controller.goToNow(state.nowMillis) } label: {
                    HStack(spacing: 6) {
                        Circle().fill(OneDayColors.ink).frame(width: 7, height: 7)
                        Text("NOW")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(OneDayColors.ink)
                    }
                    .frame(height: 34)
                    .padding(.horizontal, 12)
                    .background(OneDayColors.sun)
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                    .overlay(RoundedRectangle(cornerRadius: 18)
                        .stroke(OneDayColors.ink.opacity(0.08), lineWidth: 1))
                    .shadow(color: OneDayColors.scrim, radius: 2, y: 1)
                }
                .buttonStyle(.plain)
                .padding(.leading, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.bottom, 20)
            }

            if let mode = state.timeEditMode {
                TimeEditDock(state: state, mode: mode)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 12)
            } else {
                // Android TimerDock: 190x62pt, centred in the lane right of the 92pt hour rail.
                TimerDock(liveStart: liveSegment?.startMillis ?? state.nowMillis,
                          nowMillis: state.nowMillis,
                          onAdd: { state.openAddClip(scrollToNowOnSave: true) })
                    .padding(.leading, 92)
                    .padding(.bottom, 20)
            }
        }
        .sheet(isPresented: $showShare) {
            ShareSheet(items: ["OneDay · \(formatDateHeader(viewingDate))"])
        }
        .onAppear {
            controller.goToNow(state.nowMillis)
        }
    }
}

private struct TodayHeader: View {
    let date: ODDate
    let zone: TimeZone
    let onOpenCalendar: () -> Void
    let onResetScale: () -> Void
    let onSearch: () -> Void
    let onStats: () -> Void
    let onMore: () -> Void
    let onOpenCategoryManager: () -> Void
    let onOpenExport: () -> Void
    let onExport: () -> Void

    var body: some View {
        HStack(spacing: 4) {
            Button(action: onOpenCalendar) {
                HStack(spacing: 7) {
                    Circle()
                        .fill(LinearGradient(colors: [OneDayColors.red, OneDayColors.primary],
                                             startPoint: .leading, endPoint: .trailing))
                        .frame(width: 10, height: 10)
                    Text(formatDateHeader(date))
                        .font(.system(size: 22, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 18, weight: .medium))
                        .foregroundStyle(OneDayColors.inkSoft)
                }
                .padding(.vertical, 4)
            }
            .buttonStyle(.plain)
            Spacer(minLength: 4)
            AuxIconButton(icon: "magnifyingglass", action: onSearch)
            AuxIconButton(icon: "chart.bar.xaxis", action: onStats)
            Menu {
                Button { onOpenCategoryManager() } label: {
                    Label("分类设置", systemImage: "square.grid.3x3")
                }
                Button { onResetScale() } label: {
                    Label("恢复默认比例", systemImage: "aspectratio")
                }
                Button { onOpenExport() } label: {
                    Label("导出表格", systemImage: "square.and.arrow.down")
                }
                Button { onExport() } label: {
                    Label("分享", systemImage: "square.and.arrow.up")
                }
                Button { onMore() } label: {
                    Label("设置", systemImage: "gearshape")
                }
            } label: {
                AuxIconGlyph(icon: "ellipsis")
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, 10)
        .frame(height: 60)
        .background(OneDayColors.background)
    }
}

/// Android TimerDock: 190x62pt gradient + breathing ring, elapsed | "完成" + flag.
/// The whole dock opens the add sheet for live start → now (same as Android).
private struct TimerDock: View {
    let liveStart: Int64
    let nowMillis: Int64
    let onAdd: () -> Void
    @State private var pressed = false
    @State private var pulse = false

    var body: some View {
        ZStack {
            // Breathing halo: 190x62, scale 1 -> 1.13, alpha 0.45 -> 0, 1400ms reverse.
            RoundedRectangle(cornerRadius: 30)
                .fill(OneDayColors.primary)
                .frame(width: 190, height: 62)
                .scaleEffect(pulse ? 1.13 : 1)
                .opacity(pulse ? 0 : 0.45)

            Button(action: onAdd) {
                HStack(spacing: 12) {
                    Text(formatElapsed(nowMillis - liveStart))
                        .font(.system(size: 16.5, weight: .heavy, design: .monospaced))
                        .foregroundStyle(.white)
                    Rectangle().fill(Color.white.opacity(0.45)).frame(width: 1, height: 22)
                    HStack(spacing: 6) {
                        Text("完成")
                            .font(.system(size: 15.5, weight: .regular))
                            .foregroundStyle(.white)
                        Image(systemName: "flag.fill")
                            .font(.system(size: 19, weight: .semibold))
                            .foregroundStyle(.white)
                    }
                }
                .frame(width: 190, height: 62)
                .background(LinearGradient(colors: [OneDayColors.primary, OneDayColors.pink, OneDayColors.red],
                                           startPoint: .leading, endPoint: .trailing))
                .clipShape(RoundedRectangle(cornerRadius: 30))
                .overlay(RoundedRectangle(cornerRadius: 30)
                    .stroke(Color.white.opacity(0.75), lineWidth: 1.5))
                .shadow(color: OneDayColors.primary.opacity(0.28), radius: 14, y: 4)
            }
            .buttonStyle(.plain)
            .scaleEffect(pressed ? 0.94 : 1)
            .animation(.easeOut(duration: 0.11), value: pressed)
            .simultaneousGesture(DragGesture(minimumDistance: 0)
                .onChanged { _ in pressed = true }
                .onEnded { _ in pressed = false })
        }
        .onAppear {
            withAnimation(.easeInOut(duration: 1.4).repeatForever(autoreverses: true)) { pulse = true }
        }
    }
}

/// Android TimeEditTopBar: 64pt, "退出" AuxButton(Soft, 44pt) left, 17pt bold title, count right.
private struct TimeEditTopBar: View {
    let count: Int
    let onDone: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            AuxButton(title: "退出", icon: "xmark", tone: .soft, height: 44, action: onDone)
                .frame(width: 96)
            Spacer()
            Text("编辑片段")
                .font(.system(size: 17, weight: .heavy))
                .foregroundStyle(OneDayColors.ink)
            Spacer()
            Text("已选 \(count) 段")
                .font(.system(size: 13.5, weight: .bold))
                .foregroundStyle(OneDayColors.inkSoft)
                .frame(minWidth: 96, alignment: .trailing)
        }
        .padding(.horizontal, 16)
        .frame(height: 64)
        .background(OneDayColors.background)
    }
}

/// Android TimeEditDock: 26pt corners, 1pt Border, hint + two 48pt AuxButtons (Tinted / DangerSoft).
private struct TimeEditDock: View {
    @ObservedObject var state: AppState
    let mode: TimeEditMode

    private var canDelete: Bool {
        state.timeline.segments.contains { mode.selectedIds.contains($0.id) && $0.endMillis != nil }
    }

    var body: some View {
        VStack(spacing: 8) {
            Text(mode.selectedIds.count >= 2 ? "已选 \(mode.selectedIds.count) 段 · 可合并或清空"
                                             : "可跨选合并（覆盖中间）· 可清空")
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(OneDayColors.muted)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.leading, 4)
            HStack(spacing: 8) {
                AuxButton(title: "合并", icon: "arrow.triangle.merge", tone: .tinted,
                          disabled: mode.selectedIds.count < 2) {
                    let selected = state.timeline.segments.filter { mode.selectedIds.contains($0.id) && !$0.isBlankSlot }
                    let catIds = Set(selected.map { $0.eventId ?? "" })
                    if catIds.count > 1 {
                        state.mergeChoice = Array(mode.selectedIds)
                    } else {
                        state.confirmMerge(sourceId: nil)
                    }
                }
                AuxButton(title: "清空", icon: "trash", tone: .dangerSoft, disabled: !canDelete) {
                    state.deleteChoice = true
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 26))
        .overlay(RoundedRectangle(cornerRadius: 26).stroke(OneDayColors.border, lineWidth: 1))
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
