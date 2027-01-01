import SwiftUI
import Combine

/// Shared header-date polling clock (Android polls every 250ms). Kept outside `body` so a
/// re-render never tears down and recreates the timer.
private let HEADER_DATE_CLOCK = Timer.publish(every: 0.25, on: .main, in: .common).autoconnect()

struct TodayScreen: View {
    @ObservedObject var state: AppState
    let initialDate: ODDate?
    /// Plain reference on purpose: TimelineController publishes scroll/zoom on every gesture
    /// frame (60x/s). Observing it here rebuilt the whole page — header, docks, canvas
    /// representable — on every frame, which is what made taps feel unresponsive. Only the
    /// canvas and the "NOW" chip observe it now.
    let controller: TimelineController
    @State private var viewingDate: ODDate
    @State private var showShare = false
    @State private var showMore = false

    init(state: AppState, initialDate: ODDate?, controller: TimelineController) {
        self.state = state
        self.initialDate = initialDate
        self.controller = controller
        _viewingDate = State(initialValue: initialDate ?? ODDate.today(in: state.zone))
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
                        onOpenCalendar: { state.push(.calendar) },
                        onSearch: { state.push(.search) },
                        onStats: { state.push(.stats) },
                        onOpenMore: { showMore = true }
                    )
                }

                TimelineCanvasView(
                    state: state, controller: controller, zone: state.zone,
                    segments: state.timeline.segments, events: state.timeline.events,
                    selectedIds: state.timeEditMode?.selectedIds ?? [],
                    isEditing: state.timeEditMode != nil,
                    initialMinute: Float((state.nowMillis - controller.anchorMillis) / 60_000),
                    onTap: { clip in
                        let isLiveChip = state.timeline.segments.first { $0.isLive }?.id == clip.segment.id
                        if isLiveChip {
                            // Live chip: opens the add sheet on live start → now (add mode).
                            if state.timeEditMode == nil { state.openAddClip() }
                        } else if state.timeEditMode != nil {
                            state.toggleSelection(clip.segment.id)
                        } else {
                            // Blank slots, pending-edit clips and normal clips all open the
                            // unified edit sheet (Android openClipEditor).
                            state.openEditor(clip.segment)
                        }
                    },
                    onLongPress: { clip in
                        guard !clip.segment.isLive, !isVirtualFuture(clip.segment.id) else { return }
                        if state.timeEditMode == nil {
                            _ = state.enterTimeEditMode(clip.segment.id)
                        } else {
                            state.toggleSelection(clip.segment.id)
                        }
                    }
                )
            }
            .ignoresSafeArea(edges: .bottom)

            // Back-to-now chip + TimerDock: hidden in multi-select (Android shows the edit dock).
            if state.timeEditMode == nil && !state.shareCapture {
                BackToNowChip(controller: controller,
                              onTap: { controller.goToNow(state.nowMillis) })
                    .padding(.leading, 12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.bottom, 20)

                // Android TimerDock: 190x62pt, centred in the lane right of the 92pt hour rail.
                TimerDock(liveStart: liveSegment?.startMillis ?? state.nowMillis,
                          nowMillis: state.nowMillis,
                          onAdd: { state.openAddClip(scrollToNowOnSave: true) })
                    .padding(.leading, 92)
                    .padding(.bottom, 20)
            }

            if let mode = state.timeEditMode, !state.shareCapture {
                TimeEditDock(state: state, mode: mode)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 12)
            }

            // Delete confirmation: in-page centred card (Android overlay, not a system dialog).
            if state.deleteChoice, let mode = state.timeEditMode, !state.shareCapture {
                DeleteConfirmOverlay(
                    count: mode.selectedIds.count,
                    saving: state.editorSaving,
                    onCancel: { state.cancelDeleteChoice() },
                    onConfirm: { state.confirmDeleteSelected() }
                )
                .zIndex(45)
            }

            // "更多" dropdown: Android DropdownMenu anchored to the header's More button.
            if showMore {
                MoreDropdownMenu(
                    onSettings: { showMore = false; state.push(.settings) },
                    onCategoryManager: { showMore = false; state.categoryManagerOpen = true },
                    onResetScale: {
                        showMore = false
                        controller.resetToDefaultScale()
                        state.emit("已恢复默认比例")
                    },
                    onExport: { showMore = false; state.push(.export) },
                    onShare: { showMore = false; showShare = true },
                    onDismiss: { showMore = false }
                )
                .zIndex(46)
            }
        }
        .sheet(isPresented: $showShare) {
            ShareSheet(items: ["OneDay · \(formatDateHeader(viewingDate))"])
        }
        .onAppear {
            handlePendingScroll()
            // Controller keeps its scroll position across pages (shared with AppRoot); no
            // goToNow on every re-appear — Android only frames "now" on first layout.
            controller.autoFollow(state.nowMillis)
        }
        .onChange(of: state.pendingScrollDate) { _, pending in
            if pending != nil { handlePendingScroll() }
        }
        .onReceive(HEADER_DATE_CLOCK) { _ in
            // Header date follows the centre of the viewport, so scrolling across midnight
            // updates it naturally (Android LaunchedEffect polling every 250ms).
            guard controller.isReady, controller.viewportSize.height > 1 else { return }
            let center = controller.millisForY(Float(controller.viewportSize.height) / 2)
            let d = dateComponents(center, state.zone)
            if d != viewingDate { viewingDate = d }
        }
    }

    /// Calendar day tap (Android LaunchedEffect(pendingScrollDate)): glide the shared timeline
    /// from wherever it currently is to that day's 00:00 at the top of the viewport.
    private func handlePendingScroll() {
        guard let date = state.pendingScrollDate else { return }
        Task { @MainActor in
            while !controller.isReady {
                try? await Task.sleep(nanoseconds: 16_000_000)
            }
            if state.consumePendingScrollDate() != nil {
                controller.animateToMillis(dayStartMillis(date, state.zone), viewportFraction: 0)
            }
        }
    }
}

/// Floating "NOW" pill shown only while the current moment is scrolled out of view.
/// Subscribes to `nowVisible` with `removeDuplicates`, so per-frame scroll updates never
/// re-render this button or the page around it.
private struct BackToNowChip: View {
    let controller: TimelineController
    let onTap: () -> Void
    @State private var visible: Bool

    init(controller: TimelineController, onTap: @escaping () -> Void) {
        self.controller = controller
        self.onTap = onTap
        _visible = State(initialValue: controller.nowVisible)
    }

    var body: some View {
        Group {
            if visible {
                Button(action: onTap) {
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
                .buttonStyle(PressScaleButtonStyle(scale: 0.94))
            }
        }
        .onReceive(controller.$nowVisible.removeDuplicates()) { visible = $0 }
    }
}

private struct TodayHeader: View {
    let date: ODDate
    let onOpenCalendar: () -> Void
    let onSearch: () -> Void
    let onStats: () -> Void
    let onOpenMore: () -> Void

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
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(OneDayColors.inkSoft)
                        .padding(.leading, -2)
                }
                .padding(.vertical, 4)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Spacer(minLength: 4)
            AuxIconButton(icon: "magnifyingglass", action: onSearch)
            Spacer().frame(width: 4)
            AuxIconButton(icon: "chart.bar.xaxis", action: onStats)
            Spacer().frame(width: 4)
            AuxIconButton(icon: "ellipsis", action: onOpenMore)
        }
        .padding(.leading, 16)
        .padding(.trailing, 10)
        .frame(height: 60)
        .background(OneDayColors.background)
    }
}

/// Android HeaderIconButton(MoreHoriz) + DropdownMenu: a self-drawn popup instead of SwiftUI
/// `Menu` (whose hit testing under the timeline gesture host was unreliable and delayed).
private struct MoreDropdownMenu: View {
    let onSettings: () -> Void
    let onCategoryManager: () -> Void
    let onResetScale: () -> Void
    let onExport: () -> Void
    let onShare: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.opacity(0.001)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture { onDismiss() }

            VStack(spacing: 0) {
                MoreMenuRow(icon: "gearshape", title: "设置", action: onSettings)
                MoreMenuRow(icon: "square.grid.3x3", title: "分类设置", action: onCategoryManager)
                MoreMenuRow(icon: "aspectratio", title: "恢复默认比例", action: onResetScale)
                MoreMenuRow(icon: "square.and.arrow.down", title: "导出表格", action: onExport)
                MoreMenuRow(icon: "square.and.arrow.up", title: "分享", action: onShare)
            }
            .padding(.vertical, 8)
            .frame(width: 176)
            .background(OneDayColors.sheet)
            .clipShape(RoundedRectangle(cornerRadius: 4))
            .shadow(color: Color.black.opacity(0.18), radius: 8, y: 3)
            .padding(.top, 58)
            .padding(.trailing, 8)
        }
    }
}

private struct MoreMenuRow: View {
    let icon: String
    let title: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 18, weight: .regular))
                    .foregroundStyle(OneDayColors.muted)
                    .frame(width: 24, height: 24)
                Text(title)
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(OneDayColors.ink)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12)
            .frame(height: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Android delete-choice overlay: centred 22pt-radius card with title, description and two
/// equal-width buttons (Soft 取消 / Danger 确认清空).
private struct DeleteConfirmOverlay: View {
    let count: Int
    let saving: Bool
    let onCancel: () -> Void
    let onConfirm: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(0.45)
                .ignoresSafeArea()
                .onTapGesture { onCancel() }

            VStack(alignment: .leading, spacing: 0) {
                Text("清空选中的 \(count) 段？")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(OneDayColors.ink)
                Spacer().frame(height: 12)
                Text("将清空这些时间段的分类与说明信息，原时间恢复为空白，可再次补录。")
                    .font(.system(size: 13.5))
                    .foregroundStyle(OneDayColors.inkSoft)
                    .lineSpacing(5)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer().frame(height: 20)
                HStack(spacing: 10) {
                    AuxButton(title: "取消", tone: .soft, action: onCancel)
                    AuxButton(title: saving ? "清空中…" : "确认清空", tone: .danger,
                              disabled: saving, action: onConfirm)
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 22)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(OneDayColors.sheet)
            .clipShape(RoundedRectangle(cornerRadius: 22))
            .padding(.horizontal, 24)
        }
    }
}

/// Android TimerDock: 190x62pt gradient + breathing ring, elapsed | "完成" + flag.
/// The whole dock opens the add sheet for live start → now (same as Android).
private struct TimerDock: View {
    let liveStart: Int64
    let nowMillis: Int64
    let onAdd: () -> Void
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
            .buttonStyle(PressScaleButtonStyle(scale: 0.94, duration: 0.11))
        }
        .onAppear {
            withAnimation(.easeInOut(duration: 1.4).repeatForever(autoreverses: true)) { pulse = true }
        }
    }
}

/// Android TimeEditTopBar: 64pt, "退出" AuxButton(Soft, 44pt) leading, 17pt ExtraBold title
/// centred, "已选 N 段" 13.5pt Bold trailing.
private struct TimeEditTopBar: View {
    let count: Int
    let onDone: () -> Void

    var body: some View {
        ZStack {
            HStack {
                Button(action: onDone) {
                    HStack(spacing: 6) {
                        Image(systemName: "xmark").font(.system(size: 18, weight: .semibold))
                        Text("退出").font(.system(size: 14.5, weight: .heavy))
                    }
                    .foregroundStyle(OneDayColors.ink)
                    .padding(.horizontal, 16)
                    .frame(height: 44)
                    .background(OneDayColors.field)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                Spacer()
                Text("已选 \(count) 段")
                    .font(.system(size: 13.5, weight: .bold))
                    .foregroundStyle(OneDayColors.inkSoft)
            }
            Text("编辑片段")
                .font(.system(size: 17, weight: .heavy))
                .foregroundStyle(OneDayColors.ink)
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
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.leading, 4)
            HStack(spacing: 8) {
                AuxButton(title: state.editorSaving ? "合并中…" : "合并",
                          icon: "arrow.triangle.merge", tone: .tinted,
                          disabled: mode.selectedIds.count < 2 || state.editorSaving) {
                    state.openMergeChoice()
                }
                AuxButton(title: "清空", icon: "trash", tone: .dangerSoft,
                          disabled: !canDelete || state.editorSaving) {
                    state.openDeleteChoice()
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 26))
        .overlay(RoundedRectangle(cornerRadius: 26).stroke(OneDayColors.border, lineWidth: 1))
        .shadow(color: OneDayColors.scrim, radius: 12, y: 4)
    }
}
