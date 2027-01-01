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
                        .overlay(RoundedRectangle(cornerRadius: 10)
                            .stroke(isSelected ? Color.clear : Color(hex: 0xFFEEE6F8), lineWidth: 0.5))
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
            frozenEnd: editor.endMillis ?? editor.openedAt,
            live: editor.endMillis == nil,
            onClose: { state.closeEditor() },
            onSave: {
                state.saveEditor(eventId: selectedId, note: note, newStart: startMillis, newEnd: endMillis)
            }
        )
    }
}

struct AddClipSheet: View {
    @ObservedObject var state: AppState
    let draft: AddClipDraft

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
            frozenEnd: draft.endMillis,
            live: draft.isLiveRange,
            onClose: { state.cancelAddClip() },
            onSave: {
                let end = endMillis ?? draft.endMillis
                state.saveAddClip(eventId: selectedId, note: note, start: startMillis, end: end)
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
    let frozenEnd: Int64
    let live: Bool
    let onClose: () -> Void
    let onSave: () -> Void

    @State private var dragging = false
    @State private var activeHandle: Int? = nil

    private var duration: Int64 {
        (endMillis ?? frozenEnd) - startMillis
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
                        Button { state.categoryManagerOpen = true } label: {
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
                        TextField("说明信息", text: $note, axis: .vertical)
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(OneDayColors.ink)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .frame(height: 110, alignment: .top)
                            .background(OneDayColors.field)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .onChange(of: note) { _, value in
                                if value.count > 300 { note = String(value.prefix(300)) }
                            }
                    }

                    // 3 · Time range: "时长(x)" + 46pt RangeTrack + two bounds below, pinned to handles
                    VStack(alignment: .leading, spacing: 8) {
                        Text("时长(\(formatDuration(max(0, duration))))")
                            .font(.system(size: 12.5, weight: .heavy))
                            .foregroundStyle(OneDayColors.ink)

                        VStack(spacing: 4) {
                            RangeTrack(
                                baseStart: originalStart,
                                baseEnd: frozenEnd,
                                startMillis: $startMillis,
                                endMillis: $endMillis,
                                live: live,
                                color: selectedId.flatMap { id in
                                    state.timeline.events.first { $0.id == id }.map { Color(argb: $0.colorArgb) }
                                },
                                title: selectedId.flatMap { id in
                                    state.timeline.events.first { $0.id == id }?.name
                                },
                                dragging: $dragging,
                                activeHandle: $activeHandle
                            )

                            // Android ClipFormSheet: only the two current bounds, 4pt below the
                            // track, each following its handle live. No top row, no original range.
                            GeometryReader { geo in
                                let width = max(1, geo.size.width)
                                let total = max(1, frozenEnd - originalStart)
                                let curEnd = endMillis ?? frozenEnd
                                let x1 = width * CGFloat(Double(startMillis - originalStart) / Double(total))
                                let x2 = width * CGFloat(Double(curEnd - originalStart) / Double(total))
                                let labelW: CGFloat = 56
                                ZStack(alignment: .topLeading) {
                                    Text(formatHm(startMillis, state.zone))
                                        .font(.system(size: 10.5, weight: dragging ? .heavy : .semibold))
                                        .foregroundStyle(dragging ? OneDayColors.primaryDark : OneDayColors.inkSoft)
                                        .frame(width: labelW, alignment: x1 >= labelW ? .trailing : .leading)
                                        .offset(x: max(0, x1 - labelW))
                                    Text(formatHm(curEnd, state.zone))
                                        .font(.system(size: 10.5, weight: dragging ? .heavy : .semibold))
                                        .foregroundStyle(dragging ? OneDayColors.primaryDark : OneDayColors.inkSoft)
                                        .frame(width: labelW, alignment: x2 <= width - labelW ? .leading : .trailing)
                                        .offset(x: min(x2, width - labelW))
                                }
                            }
                            .frame(height: 16)
                        }
                        .padding(.horizontal, 8)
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
    }
}

/// 46pt RangeTrack: Android ClipFormSheet semantics — the chosen chip fills the entire
/// original [baseStart, baseEnd] span on open, with both grips at the two extreme ends.
/// Dragging either grip inward shrinks the chip; the freed time on both sides becomes
/// two "待编辑" chips on save (three chips total). Base is frozen at open so a live
/// chip's end never drifts with the clock while editing.
private struct RangeTrack: View {
    let baseStart: Int64
    let baseEnd: Int64
    @Binding var startMillis: Int64
    @Binding var endMillis: Int64?
    let live: Bool
    let color: Color?
    let title: String?
    @Binding var dragging: Bool
    @Binding var activeHandle: Int?

    private var total: Int64 { max(1, baseEnd - baseStart) }

    var body: some View {
        GeometryReader { geo in
            let width = max(1, geo.size.width)
            let curEnd = endMillis ?? baseEnd
            let sFrac = CGFloat(Double(startMillis - baseStart) / Double(total))
            let eFrac = CGFloat(Double(curEnd - baseStart) / Double(total))
            let x1 = (sFrac * width).clamped(to: 0...width)
            let x2 = max(x1 + 2, eFrac * width).clamped(to: 0...width)
            let fill = color ?? (live ? OneDayColors.liveFill : OneDayColors.undefinedFill.opacity(0.38))
            let startMin = baseStart
            let startMax = max(baseStart, curEnd - MIN_SEGMENT_DURATION_MS)
            let endMin = min(baseEnd, max(baseStart, startMillis + MIN_SEGMENT_DURATION_MS))
            let endMax = baseEnd

            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 12).fill(OneDayColors.field).frame(height: 46)
                ZStack(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 11).fill(fill)
                    if color == nil {
                        // Android RangeTrack: live = LiveBorder 2pt dashed 7/5; unselected chip
                        // ("待编辑") = UndefinedBorder 1.1pt dashed 6/5 on a 0.38 grey body.
                        let stroke = live ? OneDayColors.liveBorder : OneDayColors.undefinedBorder
                        let lineW: CGFloat = live ? 2 : 1.1
                        dashedRoundedRectPath(
                            CGRect(x: 1, y: 1, width: max(2, (x2 - x1) - 2), height: 44),
                            radius: 10, dash: live ? 7 : 6, gap: 5
                        )
                        .stroke(stroke, lineWidth: lineW)
                    }
                    if x2 - x1 >= 48, let label = chipLabel {
                        Text(label)
                            .font(.system(size: 11.5, weight: .heavy))
                            .foregroundStyle(chipInk)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .center)
                    }
                }
                .frame(width: max(2, x2 - x1), height: 46)
                .offset(x: x1)

                RangeHandle(isStart: true, width: width, total: total,
                            value: $startMillis, minValue: startMin, maxValue: startMax,
                            dragging: $dragging, activeHandle: $activeHandle)
                    .frame(width: 28, height: 46)
                    .offset(x: x1 - 14)
                RangeHandle(isStart: false, width: width, total: total,
                            value: Binding(
                                get: { endMillis ?? baseEnd },
                                set: { endMillis = $0 }),
                            minValue: endMin, maxValue: endMax,
                            dragging: $dragging, activeHandle: $activeHandle)
                    .frame(width: 28, height: 46)
                    .offset(x: x2 - 14)
            }
        }
        .frame(height: 46)
    }

    private var chipLabel: String? {
        if let title = title { return title }
        return live ? "进行中" : "待编辑"
    }

    private var chipInk: Color {
        if color != nil { return .white }
        return live ? OneDayColors.liveText : OneDayColors.undefinedText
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
    let minValue: Int64
    let maxValue: Int64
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
        /// Captured once when the drag begins. Computing value = startValue + total window
        /// translation (instead of accumulating parent.value + dx) makes the gesture immune
        /// to SwiftUI Binding updates lagging a frame, which previously made both ends move.
        private var startValue: Int64 = 0

        init(parent: RangeHandle) { self.parent = parent }

        @objc func handlePan(_ g: UIPanGestureRecognizer) {
            // Window coordinates are unaffected by SwiftUI's .offset on the handle/track,
            // so translation(in: nil) stays 1:1 even when the handle itself moves.
            let tx = g.translation(in: nil).x
            switch g.state {
            case .began:
                startValue = parent.value
                parent.dragging = true
                parent.activeHandle = parent.handleIndex
            case .changed:
                let deltaMs = Int64(Double(tx / parent.width) * Double(parent.total))
                // Never construct an inverted ClosedRange: Swift traps with
                // "Range requires lowerBound <= upperBound" if minValue > maxValue.
                let lo = min(parent.minValue, parent.maxValue)
                let hi = max(parent.minValue, parent.maxValue)
                parent.value = (startValue + deltaMs).clamped(to: lo...hi)
            case .ended, .cancelled:
                parent.dragging = false
                parent.activeHandle = nil
            default: break
            }
        }
    }
}

// MARK: - Merge source picker

/// Android MergeSourceDialog: Material3 AlertDialog (rounded 10pt, Sheet surface, title
/// 17pt ExtraBold, muted body copy, Field candidate rows with 12pt colour dot, range + note,
/// trailing 16pt chevron) and a single Soft "取消" button. Rendered as a centred overlay card.
struct MergeSourceDialog: View {
    @ObservedObject var state: AppState
    let ids: [String]

    private var candidates: [TimeSegment] {
        state.timeline.segments
            .filter { !$0.isBlankSlot && ids.contains($0.id) }
            .sorted { $0.startMillis < $1.startMillis }
    }

    var body: some View {
        ZStack {
            Color.black.opacity(0.45)
                .ignoresSafeArea()
                .onTapGesture { state.mergeChoice = nil }

            VStack(alignment: .leading, spacing: 0) {
                Text("合并后保留哪一段的数据？")
                    .font(.system(size: 17, weight: .heavy))
                    .foregroundStyle(OneDayColors.ink)
                Spacer().frame(height: 12)
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("分类为单选，合并后只继承所选一段的分类与说明信息，中间被跨过的片段会被覆盖。")
                            .font(.system(size: 12.5))
                            .foregroundStyle(OneDayColors.muted)
                            .lineSpacing(4)
                            .fixedSize(horizontal: false, vertical: true)
                        ForEach(candidates) { seg in
                            candidateRow(seg)
                        }
                    }
                }
                .frame(maxHeight: 320)
                Spacer().frame(height: 14)
                HStack {
                    Spacer()
                    Button {
                        state.mergeChoice = nil
                    } label: {
                        Text("取消")
                            .font(.system(size: 14.5, weight: .heavy))
                            .foregroundStyle(OneDayColors.ink)
                            .padding(.horizontal, 20)
                            .frame(height: 48)
                            .background(OneDayColors.field)
                            .clipShape(RoundedRectangle(cornerRadius: 14))
                    }
                    .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                }
            }
            .padding(.horizontal, 22)
            .padding(.top, 22)
            .padding(.bottom, 18)
            .background(OneDayColors.sheet)
            .clipShape(RoundedRectangle(cornerRadius: 10))
            .padding(.horizontal, 24)
        }
    }

    @ViewBuilder
    private func candidateRow(_ seg: TimeSegment) -> some View {
        let eventById = Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) })
        let segEnd = seg.endMillis ?? seg.startMillis
        let primary = seg.displayEvent(eventById)
        let color: Color = primary.map { Color(argb: $0.colorArgb) } ?? OneDayColors.undefinedFill
        let category = primary?.name ?? "仅说明"
        let noteText = seg.note.trimmingCharacters(in: .whitespacesAndNewlines)
        let suffix = noteText.isEmpty ? "" : " · \(noteText)"
        Button {
            state.confirmMerge(sourceId: seg.id)
        } label: {
            HStack(spacing: 0) {
                Circle().fill(color).frame(width: 12, height: 12)
                Spacer().frame(width: 10)
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(formatRange(seg.startMillis, segEnd, state.zone)) · \(formatDuration(segEnd - seg.startMillis))")
                        .font(.system(size: 12.5, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                        .lineLimit(1)
                    Text("\(category)\(suffix)")
                        .font(.system(size: 12.5))
                        .foregroundStyle(OneDayColors.muted)
                        .lineLimit(1)
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(OneDayColors.muted)
                    .frame(width: 16, height: 16)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(OneDayColors.field)
            .clipShape(RoundedRectangle(cornerRadius: 14))
        }
        .buttonStyle(.plain)
    }
}
