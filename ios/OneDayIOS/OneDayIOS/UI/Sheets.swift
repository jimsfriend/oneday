import SwiftUI
import UIKit

// MARK: - Category 3x3 grid (chipGap 5pt, rowGap 7pt, chipHeight 36pt, 14pt font, 6pt dot)

struct CategoryGrid: View {
    let events: [EventType]
    let selectedId: String?
    let onSelect: (EventType?) -> Void
    let onEdit: (() -> Void)?

    private var columns: [GridItem] {
        Array(repeating: GridItem(.flexible(), spacing: 5), count: 3)
    }

    var body: some View {
        VStack(spacing: 7) {
            if let onEdit = onEdit {
                HStack {
                    Spacer()
                    Button("编辑", action: onEdit)
                        .buttonStyle(.plain)
                        .font(.system(size: 12.5, weight: .bold))
                        .foregroundStyle(OneDayColors.primary)
                }
            }
            LazyVGrid(columns: columns, spacing: 7) {
                ForEach(events) { event in
                    let isSelected = selectedId == event.id
                    let ink: Color = isSelected ? .white : OneDayColors.ink
                    Button {
                        onSelect(isSelected ? nil : event)
                    } label: {
                        HStack(spacing: 3) {
                            Circle()
                                .fill(isSelected ? ink.opacity(0.55) : Color(argb: event.colorArgb))
                                .frame(width: 6, height: 6)
                            Text(event.name)
                                .font(.system(size: 14, weight: .bold))
                                .foregroundStyle(ink)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .background(isSelected ? Color(argb: event.colorArgb) : Color(hex: 0xFFFAF7FE))
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                        .overlay(
                            RoundedRectangle(cornerRadius: 10)
                                .stroke(isSelected ? Color.clear : Color(hex: 0xFFEEE6F8), lineWidth: isSelected ? 0 : 0.5)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

// MARK: - Clip form sheet (ClipFormSheet / AddClipSheet) — exact Android layout

struct ClipFormSheet: View {
    @ObservedObject var state: AppState
    let editor: ClipEditor
    @Environment(\.dismiss) private var dismiss

    @State private var selectedId: String?
    @State private var note: String
    @State private var startMillis: Int64
    @State private var endMillis: Int64?

    init(state: AppState, editor: ClipEditor) {
        self.state = state
        self.editor = editor
        _selectedId = State(initialValue: editor.eventId)
        _note = State(initialValue: editor.note)
        _startMillis = State(initialValue: editor.startMillis)
        _endMillis = State(initialValue: editor.endMillis)
    }

    var body: some View {
        ClipFormContent(
            state: state,
            selectedId: $selectedId,
            note: $note,
            startMillis: $startMillis,
            endMillis: $endMillis,
            originalStart: editor.startMillis,
            originalEnd: editor.endMillis,
            live: editor.endMillis == nil,
            onClose: { state.closeEditor(); dismiss() },
            onSave: {
                state.saveEditor(eventId: selectedId, note: note, newStart: startMillis, newEnd: endMillis)
                if state.editor == nil { dismiss() }
            }
        )
    }
}

struct AddClipSheet: View {
    @ObservedObject var state: AppState
    let draft: AddClipDraft
    @Environment(\.dismiss) private var dismiss

    @State private var selectedId: String? = nil
    @State private var note: String = ""
    @State private var startMillis: Int64
    @State private var endMillis: Int64?

    init(state: AppState, draft: AddClipDraft) {
        self.state = state
        self.draft = draft
        _startMillis = State(initialValue: draft.startMillis)
        _endMillis = State(initialValue: draft.endMillis)
    }

    var body: some View {
        ClipFormContent(
            state: state,
            selectedId: $selectedId,
            note: $note,
            startMillis: $startMillis,
            endMillis: $endMillis,
            originalStart: draft.startMillis,
            originalEnd: draft.endMillis,
            live: false,
            onClose: { state.cancelAddClip(); dismiss() },
            onSave: {
                let end = endMillis ?? draft.endMillis
                state.saveAddClip(eventId: selectedId, note: note, start: startMillis, end: end)
                if state.addDraft == nil { dismiss() }
            }
        )
    }
}

private struct ClipFormContent: View {
    @ObservedObject var state: AppState
    @Binding var selectedId: String?
    @Binding var note: String
    @Binding var startMillis: Int64
    @Binding var endMillis: Int64?
    let originalStart: Int64
    let originalEnd: Int64?
    let live: Bool
    let onClose: () -> Void
    let onSave: () -> Void

    @State private var showCategoryManager = false
    @State private var dragging = false
    @State private var activeHandle: Int? = nil

    private var duration: Int64 {
        (endMillis ?? state.nowMillis) - startMillis
    }

    var body: some View {
        VStack(spacing: 0) {
            // Header: 48pt, only top-right close button (Android SheetCloseButton).
            HStack {
                Spacer()
                CloseIconButton(action: onClose)
            }
            .frame(height: 48)
            .padding(.horizontal, 16)

            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    // 1 · "完成的事情" + "编辑" pill right next to the title
                    HStack(spacing: 8) {
                        Text("完成的事情")
                            .font(.system(size: 12.5, weight: .heavy))
                            .foregroundStyle(OneDayColors.ink)
                        Button { showCategoryManager = true } label: {
                            HStack(spacing: 3) {
                                Image(systemName: "square.and.pencil")
                                    .font(.system(size: 13, weight: .semibold))
                                Text("编辑")
                                    .font(.system(size: 11.5, weight: .bold))
                            }
                            .foregroundStyle(OneDayColors.primary)
                        }
                        .buttonStyle(.plain)
                    }

                    CategoryGrid(events: state.timeline.events.selectableEvents,
                                 selectedId: selectedId,
                                 onSelect: { selectedId = $0?.id },
                                 onEdit: nil)

                    // 2 · "说明信息" (110pt field, 15pt medium ink)
                    VStack(alignment: .leading, spacing: 6) {
                        Text("说明信息")
                            .font(.system(size: 12.5, weight: .heavy))
                            .foregroundStyle(OneDayColors.ink)
                        TextField("写点什么…", text: $note, axis: .vertical)
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(OneDayColors.ink)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .frame(height: 110, alignment: .top)
                            .background(OneDayColors.field)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }

                    // 3 · Time range: dynamic "时长(x)" + 46pt RangeTrack + original start/end
                    VStack(alignment: .leading, spacing: 8) {
                        Text("时长(\(formatDuration(max(0, duration))))")
                            .font(.system(size: 12.5, weight: .bold))
                            .foregroundStyle(OneDayColors.muted)

                        if dragging {
                            HStack {
                                Text(formatHm(startMillis, state.zone))
                                Spacer()
                                Text(live ? "进行中" : formatHm(endMillis ?? state.nowMillis, state.zone))
                            }
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(OneDayColors.ink)
                        }

                        RangeTrack(
                            startMillis: $startMillis,
                            endMillis: $endMillis,
                            originalStart: originalStart,
                            originalEnd: originalEnd,
                            live: live,
                            color: selectedId.flatMap { id in
                                state.timeline.events.first { $0.id == id }.map { Color(argb: $0.colorArgb) }
                            } ?? OneDayColors.undefinedBorder,
                            nowMillis: state.nowMillis,
                            dragging: $dragging,
                            activeHandle: $activeHandle
                        )

                        HStack {
                            Text(formatHm(originalStart, state.zone))
                            Spacer()
                            Text(live ? "进行中" : formatHm(originalEnd ?? state.nowMillis, state.zone))
                        }
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(OneDayColors.muted)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 12)
            }

            // Footer: full-width 48pt Primary "保存" (Android SolidButton).
            VStack(spacing: 6) {
                if let err = state.editorError, !err.isEmpty {
                    Text(err)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(OneDayColors.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                AuxButton(title: "保存", tone: .primary, disabled: selectedId == nil || state.editorSaving,
                          action: onSave)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 12)
            .background(OneDayColors.sheet)
        }
        .background(OneDayColors.sheet)
        .presentationDetents([.fraction(0.70), .large])
        .sheet(isPresented: $showCategoryManager) { CategoryManageScreen(state: state) }
    }
}

/// 46pt RangeTrack: fixed time base + two Android-style grips, 1:1 draggable.
private struct RangeTrack: View {
    let baseStart: Int64
    let baseEnd: Int64
    @Binding var startMillis: Int64
    @Binding var endMillis: Int64?
    let originalStart: Int64
    let originalEnd: Int64?
    let live: Bool
    let color: Color
    let nowMillis: Int64
    @Binding var dragging: Bool
    @Binding var activeHandle: Int?

    init(startMillis: Binding<Int64>, endMillis: Binding<Int64?>,
         originalStart: Int64, originalEnd: Int64?, live: Bool, color: Color,
         nowMillis: Int64, dragging: Binding<Bool>, activeHandle: Binding<Int?>) {
        self._startMillis = startMillis
        self._endMillis = endMillis
        self.originalStart = originalStart
        self.originalEnd = originalEnd
        self.live = live
        self.color = color
        self.nowMillis = nowMillis
        self._dragging = dragging
        self._activeHandle = activeHandle
        let origEnd = originalEnd ?? originalStart
        // Fixed from construction, not .onAppear: before onAppear total was 1 and both
        // handles were placed at epoch-scale x, so one side could be laid out off-screen.
        self.baseStart = min(originalStart, startMillis.wrappedValue) - MINUTE_MS * 30
        self.baseEnd = max(origEnd, endMillis?.wrappedValue ?? nowMillis) + MINUTE_MS * 30
    }

    private var total: Int64 { max(1, baseEnd - baseStart) }

    var body: some View {
        GeometryReader { geo in
            let width = max(1, geo.size.width)
            let sFrac = CGFloat(Double(startMillis - baseStart) / Double(total))
            let eFrac = CGFloat(Double((endMillis ?? nowMillis) - baseStart) / Double(total))
            let x1 = (sFrac * width).clamped(to: 0...width)
            let x2 = max(x1 + 2, eFrac * width).clamped(to: 0...width)

            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 12).fill(OneDayColors.field).frame(height: 46)
                RoundedRectangle(cornerRadius: 11).fill(color)
                    .frame(width: max(2, x2 - x1), height: 46)
                    .offset(x: x1)
                RangeHandle(isStart: true, width: width, total: total,
                            value: $startMillis,
                            limit: { max(min((endMillis ?? nowMillis) - MIN_SEGMENT_DURATION_MS, baseEnd), baseStart) },
                            dragging: $dragging, activeHandle: $activeHandle)
                    .frame(width: 28, height: 46)
                    .offset(x: x1 - 14)
                if !live {
                    RangeHandle(isStart: false, width: width, total: total,
                                value: Binding(
                                    get: { endMillis ?? nowMillis },
                                    set: { endMillis = $0 }),
                                limit: { min(max(startMillis + MIN_SEGMENT_DURATION_MS, baseStart), baseEnd) },
                                dragging: $dragging, activeHandle: $activeHandle)
                        .frame(width: 28, height: 46)
                        .offset(x: x2 - 14)
                }
            }
        }
        .frame(height: 46)
    }
}

/// UIKit pan recognizer gives exact translation from gesture start — no @State lag.
/// Frame is owned by SwiftUI (.frame + .offset); never mutate uiView.frame in updateUIView,
/// otherwise SwiftUI layout resets the representable and one grip disappears.
private struct RangeHandle: UIViewRepresentable {
    let isStart: Bool
    let width: CGFloat
    let total: Int64
    @Binding var value: Int64
    let limit: () -> Int64
    @Binding var dragging: Bool
    @Binding var activeHandle: Int?

    private var handleIndex: Int { isStart ? 0 : 1 }
    private var isActive: Bool { activeHandle == handleIndex }

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }

    func makeUIView(context: Context) -> UIView {
        let view = UIView(frame: CGRect(x: 0, y: 0, width: 28, height: 46))
        view.backgroundColor = .clear
        view.isUserInteractionEnabled = true
        // Android RangeTrack grip: 13x34pt white pill, 2pt primary outline, 2x13pt primary bar.
        let grip = UIView(frame: CGRect(x: 7.5, y: 6, width: 13, height: 34))
        grip.backgroundColor = .white
        grip.layer.cornerRadius = 7
        grip.layer.borderWidth = 2
        grip.layer.borderColor = UIColor(OneDayColors.primary).cgColor
        grip.layer.shadowColor = UIColor.black.cgColor
        grip.layer.shadowOpacity = 0.16
        grip.layer.shadowRadius = 3
        grip.layer.shadowOffset = CGSize(width: 0, height: 1)
        let bar = UIView(frame: CGRect(x: 5.5, y: 10.5, width: 2, height: 13))
        bar.backgroundColor = UIColor(OneDayColors.primary)
        bar.layer.cornerRadius = 1
        grip.addSubview(bar)
        view.addSubview(grip)
        let pan = UIPanGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.handlePan(_:)))
        view.addGestureRecognizer(pan)
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        context.coordinator.parent = self
        guard let grip = uiView.subviews.first, let bar = grip.subviews.first else { return }
        grip.backgroundColor = isActive ? UIColor(OneDayColors.primary) : .white
        bar.backgroundColor = isActive ? .white : UIColor(OneDayColors.primary)
    }

    @MainActor
    final class Coordinator: NSObject {
        var parent: RangeHandle
        private var lastX: CGFloat = 0

        init(parent: RangeHandle) { self.parent = parent }

        @objc func handlePan(_ g: UIPanGestureRecognizer) {
            guard let view = g.view else { return }
            // Translation is measured in the fixed track (superview), not in the moving handle.
            let reference = view.superview ?? view
            let tx = g.translation(in: reference).x
            switch g.state {
            case .began:
                lastX = 0
                parent.dragging = true
                parent.activeHandle = parent.handleIndex
            case .changed:
                let dx = tx - lastX
                lastX = tx
                let deltaMs = Int64(Double(dx / parent.width) * Double(parent.total))
                let cand = parent.value + deltaMs
                let bound = parent.limit()
                parent.value = parent.isStart ? min(cand, bound) : max(cand, bound)
            case .ended, .cancelled:
                parent.value = floorToMinute(parent.value)
                parent.dragging = false
                parent.activeHandle = nil
            default: break
            }
        }
    }
}

// MARK: - Merge source picker

struct MergeSourceDialog: View {
    @ObservedObject var state: AppState
    let ids: [String]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let candidates = state.timeline.segments.filter { ids.contains($0.id) }
        NavigationStack {
            List {
                ForEach(candidates) { seg in
                    let cat = seg.displayEvent(Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) }))
                    Button {
                        state.confirmMerge(sourceId: seg.id)
                        dismiss()
                    } label: {
                        HStack {
                            Circle().fill(cat.map { Color(argb: $0.colorArgb) } ?? OneDayColors.undefinedBorder)
                                .frame(width: 10, height: 10)
                            VStack(alignment: .leading) {
                                Text(cat?.name ?? "未记录").font(.system(size: 14, weight: .semibold))
                                if !seg.note.isEmpty {
                                    Text(seg.note).font(.system(size: 12)).foregroundStyle(OneDayColors.muted)
                                }
                            }
                            Spacer()
                            Text(formatRange(seg.startMillis, seg.endOr(state.nowMillis), state.zone))
                                .font(.system(size: 12)).foregroundStyle(OneDayColors.muted)
                        }
                    }
                }
            }
            .navigationTitle("选择合并后保留的分类与说明")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { state.mergeChoice = nil; dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
