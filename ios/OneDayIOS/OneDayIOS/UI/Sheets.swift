import SwiftUI

// MARK: - Category 3x3 grid (chipGap 5pt, rowGap 7pt, chipHeight 44pt, 14pt font, 6pt dot)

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
                        .font(.system(size: 12.5, weight: .bold))
                        .foregroundStyle(OneDayColors.primary)
                }
            }
            LazyVGrid(columns: columns, spacing: 7) {
                ForEach(events) { event in
                    let isSelected = selectedId == event.id
                    Button {
                        onSelect(isSelected ? nil : event)
                    } label: {
                        HStack(spacing: 5) {
                            Circle()
                                .fill(Color(argb: event.colorArgb))
                                .frame(width: 6, height: 6)
                            Text(event.name)
                                .font(.system(size: 14, weight: isSelected ? .bold : .medium))
                                .foregroundStyle(isSelected ? bulkInk(event.colorArgb) : OneDayColors.ink)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(isSelected ? Color(argb: event.colorArgb) : OneDayColors.field)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12)
                                .stroke(isSelected ? Color(argb: event.colorArgb).opacity(0.8) : OneDayColors.border,
                                        lineWidth: isSelected ? 1.5 : 0.6)
                        )
                    }
                }
            }
        }
    }
}

// MARK: - Clip form sheet (ClipFormSheet / AddClipSheet)

struct ClipFormSheet: View {
    @ObservedObject var state: AppState
    let editor: ClipEditor
    @Environment(\.dismiss) private var dismiss

    @State private var selectedId: String?
    @State private var note: String
    @State private var startMillis: Int64
    @State private var endMillis: Int64?
    @State private var startText: String = ""
    @State private var endText: String = ""
    @State private var showError = false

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
        .alert("无法保存", isPresented: $showError) {
            Button("好", role: .cancel) {}
        } message: {
            Text(state.editorError ?? "")
        }
        .onChange(of: state.editorError) { _, err in showError = err != nil }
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

    @State private var showTimePicker = false
    @State private var showCategoryManager = false

    private var duration: Int64 {
        (endMillis ?? state.nowMillis) - startMillis
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    CategoryGrid(events: state.timeline.events.selectableEvents,
                                 selectedId: selectedId,
                                 onSelect: { selectedId = $0?.id },
                                 onEdit: { showCategoryManager = true })

                    VStack(alignment: .leading, spacing: 6) {
                        Text("完成的事情")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundStyle(OneDayColors.muted)
                        TextField("选填，写点什么…", text: $note, axis: .vertical)
                            .font(.system(size: 14))
                            .padding(12)
                            .frame(minHeight: 124, alignment: .top)
                            .background(OneDayColors.field)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("时长(\(formatDuration(max(0, duration))))")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundStyle(OneDayColors.muted)
                            Spacer()
                            Button("调整时间") { showTimePicker = true }
                                .font(.system(size: 12.5, weight: .bold))
                                .foregroundStyle(OneDayColors.primary)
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
                            zone: state.zone)
                        HStack {
                            Text(formatHm(startMillis, state.zone))
                            Spacer()
                            Text(live ? "进行中" : formatHm(endMillis ?? state.nowMillis, state.zone))
                        }
                        .font(.system(size: 11.5, weight: .medium))
                        .foregroundStyle(OneDayColors.muted)
                    }
                }
                .padding(16)
            }
            .background(OneDayColors.sheet)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消", action: onClose).foregroundStyle(OneDayColors.muted)
                }
                ToolbarItem(placement: .principal) {
                    Text(live ? "记录中" : "编辑记录")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存", action: onSave)
                        .font(.system(size: 15, weight: .heavy))
                        .foregroundStyle(OneDayColors.primary)
                }
            }
        }
        .presentationDetents([.fraction(0.70), .large])
        .sheet(isPresented: $showCategoryManager) { CategoryManageScreen(state: state) }
        .sheet(isPresented: $showTimePicker) {
            TimeRangePicker(startMillis: $startMillis, endMillis: $endMillis,
                            live: live, zone: state.zone, nowMillis: state.nowMillis)
        }
    }
}

/// 46pt RangeTrack: colour fill + white draggable handles, 1:1 follow, snap to minute on release.
private struct RangeTrack: View {
    @Binding var startMillis: Int64
    @Binding var endMillis: Int64?
    let originalStart: Int64
    let originalEnd: Int64?
    let live: Bool
    let color: Color
    let zone: TimeZone

    @State private var drag: (start: Bool, origin: Int64, startX: CGFloat)? = nil
    @State private var trackWidth: CGFloat = 1
    private let span: Int64 = 12 * 60 * MINUTE_MS

    var body: some View {
        GeometryReader { geo in
            let width = max(1, geo.size.width)
            let baseStart = min(originalStart - MINUTE_MS * 30, startMillis - MINUTE_MS * 30)
            let baseEnd = max((originalEnd ?? originalStart) + MINUTE_MS * 30,
                              (endMillis ?? originalStart) + MINUTE_MS * 30)
            let total = max(1, baseEnd - baseStart)
            let sFrac = CGFloat(Double((startMillis - baseStart)) / Double(total))
            let eFrac = CGFloat(Double(((endMillis ?? (baseEnd - MINUTE_MS)) - baseStart)) / Double(total))
            let x1 = sFrac * width
            let x2 = max(x1 + 2, eFrac * width)

            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 12).fill(OneDayColors.field).frame(height: 46)
                RoundedRectangle(cornerRadius: 12).fill(color)
                    .frame(width: max(2, x2 - x1), height: 46)
                    .offset(x: x1)
                // handles (28pt hit area, white 5pt bar)
                HandleView().frame(width: 28, height: 46).offset(x: x1 - 14)
                    .gesture(DragGesture(minimumDistance: 0)
                        .onChanged { v in
                            if drag == nil { drag = (true, startMillis, v.startLocation.x) }
                            let deltaMs = Int64(Double(v.location.x - (drag?.startX ?? 0)) / Double(width) * Double(total))
                            let candidate = (drag?.origin ?? startMillis) + deltaMs
                            startMillis = min(candidate, (endMillis ?? baseEnd) - MIN_SEGMENT_DURATION_MS)
                        }
                        .onEnded { _ in
                            startMillis = floorToMinute(startMillis)
                            drag = nil
                        })
                if !live {
                    HandleView().frame(width: 28, height: 46).offset(x: x2 - 14)
                        .gesture(DragGesture(minimumDistance: 0)
                            .onChanged { v in
                                if drag == nil { drag = (false, endMillis ?? baseEnd, v.startLocation.x) }
                                let deltaMs = Int64(Double(v.location.x - (drag?.startX ?? 0)) / Double(width) * Double(total))
                                let candidate = (drag?.origin ?? baseEnd) + deltaMs
                                endMillis = max(candidate, startMillis + MIN_SEGMENT_DURATION_MS)
                            }
                            .onEnded { _ in
                                if let e = endMillis { endMillis = floorToMinute(e) }
                                drag = nil
                            })
                }
            }
            .onAppear { trackWidth = width }
        }
        .frame(height: 46)
    }
}

private struct HandleView: View {
    var body: some View {
        VStack { Spacer()
            RoundedRectangle(cornerRadius: 2.5).fill(.white).frame(width: 5, height: 30)
            Spacer()
        }
    }
}

/// Minute-precision start/end picker for the sheet's "调整时间" action.
private struct TimeRangePicker: View {
    @Binding var startMillis: Int64
    @Binding var endMillis: Int64?
    let live: Bool
    let zone: TimeZone
    let nowMillis: Int64
    @Environment(\.dismiss) private var dismiss
    @State private var startDate = Date()
    @State private var endDate = Date()

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                DatePicker("开始", selection: $startDate, displayedComponents: [.date, .hourAndMinute])
                if !live {
                    DatePicker("结束", selection: $endDate, displayedComponents: [.date, .hourAndMinute])
                }
                Spacer()
            }
            .padding(20)
            .navigationTitle("调整时间")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("确定") {
                        startMillis = floorToMinute(Int64(startDate.timeIntervalSince1970 * 1000))
                        if !live {
                            endMillis = floorToMinute(Int64(endDate.timeIntervalSince1970 * 1000))
                        }
                        dismiss()
                    }.foregroundStyle(OneDayColors.primary)
                }
            }
        }
        .presentationDetents([.medium])
        .onAppear {
            startDate = Date(timeIntervalSince1970: Double(startMillis) / 1000)
            endDate = Date(timeIntervalSince1970: Double(endMillis ?? nowMillis) / 1000)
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
