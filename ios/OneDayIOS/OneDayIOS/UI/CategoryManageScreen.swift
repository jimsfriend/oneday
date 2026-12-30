import SwiftUI
import UIKit

struct CategoryManageScreen: View {
    @ObservedObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State private var editing: EventType? = nil
    @State private var isNew = false
    @State private var showResetConfirm = false
    @State private var dragId: String? = nil
    @State private var orderedIds: [String] = []
    @State private var dragLocation: CGPoint = .zero

    private var visible: [EventType] { state.timeline.events.visibleEvents }

    private var defaultColorDiffs: [(name: String, from: UInt64, to: UInt64)] {
        let byId = Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) })
        return DEFAULT_EVENTS.compactMap { def in
            guard def.id != PENDING_EVENT_ID, let cur = byId[def.id], cur.colorArgb != def.colorArgb else { return nil }
            return (cur.name, cur.colorArgb, def.colorArgb)
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text("长按分类拖动排序，点击编辑")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(OneDayColors.muted)
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 5), count: 3), spacing: 7) {
                        ForEach(visible) { event in
                            CategoryManageCell(
                                event: event,
                                isDragging: dragId == event.id,
                                onEdit: { editing = event; isNew = false },
                                onDragStart: { dragId = event.id; orderedIds = visible.map { $0.id } },
                                onDragMove: { loc in dragLocation = loc },
                                onDragEnd: { handleDrop(event.id) }
                            )
                        }
                    }
                    Button {
                        let maxOrder = visible.map { $0.sortOrder }.max() ?? -1
                        editing = EventType(id: "custom-\(UUID().uuidString)", name: "", colorArgb: 0xFF94A3B8,
                                            iconKey: "label", sortOrder: maxOrder + 1, builtin: false)
                        isNew = true
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "plus")
                            Text("添加分类")
                        }
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(OneDayColors.primary)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(OneDayColors.field)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                }
                .padding(16)
            }
            .background(OneDayColors.background)
            .navigationTitle("分类设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("返回") { dismiss() }.foregroundStyle(OneDayColors.primary)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("恢复默认配色") {
                        let diffs = defaultColorDiffs
                        if diffs.isEmpty {
                            state.emit("已是默认配色")
                        } else {
                            showResetConfirm = true
                        }
                    }
                    .font(.system(size: 14, weight: .regular))
                    .foregroundStyle(OneDayColors.primary)
                }
            }
            .alert("恢复默认配色？", isPresented: $showResetConfirm) {
                Button("恢复", role: .destructive) {
                    let n = state.store.resetDefaultEventColors()
                    state.emit("已恢复 \(n) 项默认配色")
                }
                Button("取消", role: .cancel) {}
            } message: {
                VStack(alignment: .leading, spacing: 6) {
                    Text("将按内建分类恢复颜色，名称、排序与自定义分类不变：")
                    ForEach(defaultColorDiffs, id: \.name) { d in
                        Text("\(d.name)  #\(String(format: "%06X", d.from & 0xFFFFFF)) → #\(String(format: "%06X", d.to & 0xFFFFFF))")
                    }
                }
            }
        }
        .sheet(item: Binding(
            get: { editing.map { CategoryEditorWrapper(event: $0, isNew: isNew) } },
            set: { if $0 == nil { editing = nil } }
        )) { wrapper in
            CategoryDialog(state: state, event: wrapper.event, isNew: wrapper.isNew) {
                editing = nil
            }
        }
    }

    private func handleDrop(_ id: String) {
        guard var ids = orderedIds.isEmpty ? visible.map({ $0.id }) : orderedIds else { return }
        guard let from = ids.firstIndex(of: id) else { dragId = nil; return }
        ids.remove(at: from)
        // 3-column row/column mapping from the drag location.
        let columnWidth = UIScreen.main.bounds.width / 3
        let col = min(2, max(0, Int(dragLocation.x / columnWidth)))
        let row = max(0, Int((dragLocation.y - 110) / 51))
        let target = min(ids.count, row * 3 + col)
        ids.insert(id, at: target)
        state.store.reorderEventTypes(ids)
        dragId = nil
        orderedIds = []
    }
}

private struct CategoryEditorWrapper: Identifiable {
    var id: String { "\(event.id)-\(isNew ? "new" : "edit")" }
    let event: EventType
    let isNew: Bool
}

private struct CategoryManageCell: View {
    let event: EventType
    let isDragging: Bool
    let onEdit: () -> Void
    let onDragStart: () -> Void
    let onDragMove: (CGPoint) -> Void
    let onDragEnd: () -> Void

    var body: some View {
        Button(action: onEdit) {
            HStack(spacing: 5) {
                Circle().fill(Color(argb: event.colorArgb)).frame(width: 6, height: 6)
                Text(event.name).font(.system(size: 14, weight: .medium))
                    .foregroundStyle(OneDayColors.ink).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .background(OneDayColors.field)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(OneDayColors.border, lineWidth: 0.6))
        }
        .scaleEffect(isDragging ? 1.05 : 1)
        .simultaneousGesture(
            DragGesture(minimumDistance: 8)
                .onChanged { v in
                    if !isDragging { onDragStart() }
                    onDragMove(v.location)
                }
                .onEnded { _ in onDragEnd() }
        )
    }
}

// MARK: - CategoryDialog: name + #RRGGBB + always-expanded presets & HSV picker

private let FLAT_PALETTE_COLORS: [UInt64] = [
    0xFF3B82F6, 0xFF4F46E5, 0xFFF4511E, 0xFFA66BFF, 0xFF34D399, 0xFFFACC15,
    0xFF94A3B8, 0xFFFB7185, 0xFFF97316, 0xFF22C9B0, 0xFF8B5CF6, 0xFF60A5FA,
]

struct CategoryDialog: View {
    @ObservedObject var state: AppState
    let event: EventType
    let isNew: Bool
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var name: String
    @State private var color: Color
    @State private var hexText: String
    @State private var hue: Double = 0
    @State private var saturation: Double = 1
    @State private var brightness: Double = 1
    @State private var showDelete = false

    init(state: AppState, event: EventType, isNew: Bool, onDone: @escaping () -> Void) {
        self.state = state
        self.event = event
        self.isNew = isNew
        self.onDone = onDone
        _name = State(initialValue: event.name)
        _color = State(initialValue: Color(argb: event.colorArgb))
        _hexText = State(initialValue: String(format: "#%06X", event.colorArgb & 0xFFFFFF))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("名称").font(.system(size: 13, weight: .bold)).foregroundStyle(OneDayColors.muted)
                        TextField("分类名称", text: $name)
                            .font(.system(size: 15))
                            .padding(12)
                            .background(OneDayColors.field)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    VStack(alignment: .leading, spacing: 6) {
                        Text("颜色").font(.system(size: 13, weight: .bold)).foregroundStyle(OneDayColors.muted)
                        HStack(spacing: 10) {
                            RoundedRectangle(cornerRadius: 10).fill(color)
                                .frame(width: 44, height: 44)
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(OneDayColors.border, lineWidth: 1))
                            TextField("#RRGGBB", text: $hexText)
                                .font(.system(size: 14, weight: .semibold, design: .monospaced))
                                .padding(10)
                                .background(OneDayColors.field)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                                .onChange(of: hexText) { _, value in
                                    if let parsed = parseHex(value) {
                                        color = Color(argb: parsed)
                                        syncHsv(parsed)
                                    }
                                }
                        }
                        // Preset swatches, always expanded (6 per row)
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 6), spacing: 8) {
                            ForEach(FLAT_PALETTE_COLORS, id: \.self) { argb in
                                Button {
                                    color = Color(argb: argb)
                                    hexText = String(format: "#%06X", argb & 0xFFFFFF)
                                    syncHsv(argb)
                                } label: {
                                    RoundedRectangle(cornerRadius: 8)
                                        .fill(Color(argb: argb))
                                        .frame(height: 32)
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 8)
                                                .stroke((color.argbUInt64 == argb) ? OneDayColors.ink : Color.clear,
                                                        lineWidth: 2)
                                        )
                                }
                            }
                        }
                        // Hue strip + Saturation/Brightness square
                        HStack(spacing: 10) {
                            VStack(spacing: 4) {
                                ColorSlider(value: $hue, range: 0...360, color: Color(hue: hue / 360, saturation: 1, brightness: 1))
                                    .frame(height: 22)
                                Text("色相").font(.system(size: 10)).foregroundStyle(OneDayColors.muted)
                            }
                            Spacer()
                        }
                        HStack(spacing: 10) {
                            VStack(spacing: 4) {
                                SaturationBrightnessPad(hue: $hue, saturation: $saturation, brightness: $brightness)
                                    .frame(height: 110)
                                Text("饱和度 / 亮度").font(.system(size: 10)).foregroundStyle(OneDayColors.muted)
                            }
                        }
                    }
                    if !isNew && !event.builtin {
                        Button("删除分类", role: .destructive) { showDelete = true }
                            .font(.system(size: 14, weight: .bold))
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .background(OneDayColors.dangerContainer)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                }
                .padding(16)
            }
            .background(OneDayColors.sheet)
            .navigationTitle(isNew ? "添加分类" : "编辑分类")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }.foregroundStyle(OneDayColors.muted)
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存") {
                        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        if trimmed.isEmpty { state.emit("名称不能为空"); return }
                        let argb = color.argbUInt64 | 0xFF000000
                        let updated = EventType(id: event.id, name: trimmed, colorArgb: argb,
                                                iconKey: event.iconKey, sortOrder: event.sortOrder,
                                                builtin: event.builtin, groupId: event.groupId, hidden: false)
                        if let err = state.store.upsertEventType(event: updated) {
                            state.emit(err)
                        } else {
                            state.emit("已保存分类「\(trimmed)」")
                            onDone()
                            dismiss()
                        }
                    }
                    .font(.system(size: 15, weight: .heavy))
                    .foregroundStyle(OneDayColors.primary)
                }
            }
            .alert("删除分类？", isPresented: $showDelete) {
                Button("删除", role: .destructive) {
                    _ = state.store.hideEventType(id: event.id)
                    state.emit("已删除分类")
                    onDone()
                    dismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("历史记录仍会保留原分类名称与颜色。")
            }
        }
        .presentationDetents([.large])
        .onChange(of: hue) { _, _ in applyHsv() }
        .onChange(of: saturation) { _, _ in applyHsv() }
        .onChange(of: brightness) { _, _ in applyHsv() }
    }

    private func parseHex(_ text: String) -> UInt64? {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "#", with: "")
        guard cleaned.count == 6, let v = UInt64(cleaned, radix: 16) else { return nil }
        return 0xFF000000 | v
    }

    private func syncHsv(_ argb: UInt64) {
        let r = Double((argb >> 16) & 0xFF) / 255
        let g = Double((argb >> 8) & 0xFF) / 255
        let b = Double(argb & 0xFF) / 255
        let maxV = max(r, g, b), minV = min(r, g, b), delta = maxV - minV
        hue = delta == 0 ? 0 : (maxV == r ? (60 * ((g - b) / delta).truncatingRemainder(dividingBy: 6))
            : maxV == g ? 60 * ((b - r) / delta + 2) : 60 * ((r - g) / delta + 4))
        saturation = maxV == 0 ? 0 : delta / maxV
        brightness = maxV
    }

    private func applyHsv() {
        let c = Color(hue: hue / 360, saturation: saturation, brightness: brightness)
        let argb = c.argbUInt64 | 0xFF000000
        color = c
        hexText = String(format: "#%06X", argb & 0xFFFFFF)
    }
}

private struct ColorSlider: View {
    @Binding var value: Double
    let range: ClosedRange<Double>
    let color: Color
    var body: some View {
        GeometryReader { geo in
            let w = max(1, geo.size.width)
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 6)
                    .fill(LinearGradient(
                        colors: (0...12).map { Color(hue: Double($0) / 12, saturation: 1, brightness: 1) },
                        startPoint: .leading, endPoint: .trailing))
                Circle().fill(.white).frame(width: 14, height: 14)
                    .shadow(radius: 1)
                    .offset(x: (value / 360) * (w - 14))
            }
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { v in value = (v.location.x / w) * 360 }
                .onEnded { v in value = (v.location.x / w) * 360 })
        }
    }
}

private struct SaturationBrightnessPad: View {
    @Binding var hue: Double
    @Binding var saturation: Double
    @Binding var brightness: Double
    var body: some View {
        GeometryReader { geo in
            let size = geo.size
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 8)
                    .fill(LinearGradient(colors: [.white, Color(hue: hue / 360, saturation: 1, brightness: 1)],
                                         startPoint: .leading, endPoint: .trailing))
                    .overlay(
                        LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom)
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    )
                Circle().fill(.white).frame(width: 12, height: 12)
                    .overlay(Circle().stroke(OneDayColors.ink, lineWidth: 1))
                    .offset(x: saturation * (size.width - 12), y: (1 - brightness) * (size.height - 12))
            }
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { v in
                    saturation = (v.location.x / max(1, size.width)).clamped(to: 0...1)
                    brightness = (1 - v.location.y / max(1, size.height)).clamped(to: 0...1)
                })
        }
    }
}
