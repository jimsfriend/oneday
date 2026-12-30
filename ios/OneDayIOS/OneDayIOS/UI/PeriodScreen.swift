import SwiftUI

/// Port of RhythmScreen.kt: week/month grid sharing a 0–24h vertical axis, pinch/wheel zoom,
/// pan/fling, horizontal page swipe, today's red now line, and tap-to-inspect detail dialog.
struct PeriodScreen: View {
    @ObservedObject var state: AppState
    @State private var mode: Int = 0 // 0 = week, 1 = month
    @State private var pageStart: ODDate
    @State private var pxPerMinute: CGFloat = 0.65
    @State private var scrollY: CGFloat = 0
    @State private var detail: TimeSegment? = nil
    @State private var zoomScale: CGFloat = 1

    init(state: AppState) {
        self.state = state
        let today = ODDate.today(in: state.zone)
        _pageStart = State(initialValue: today.addingDays(-(today.isoWeekday - 1)))
    }

    private var columns: [ODDate] {
        if mode == 0 { return (0..<7).map { pageStart.addingDays($0) } }
        var out: [ODDate] = []
        let first = pageStart.monthFirst
        for d in 0..<first.daysInMonth { out.append(first.addingDays(d)) }
        return out
    }

    private var axisHeight: CGFloat { 1440 * pxPerMinute }
    private let hours = [0, 3, 6, 9, 12, 15, 18, 21, 24]

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                Spacer()
                Picker("", selection: $mode) {
                    Text("周").tag(0)
                    Text("月").tag(1)
                }
                .pickerStyle(.segmented)
                .frame(width: 130)
                Spacer()
                Button("今天") {
                    let t = ODDate.today(in: state.zone)
                    pageStart = mode == 0 ? t.addingDays(-(t.isoWeekday - 1)) : t.monthFirst
                }
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(OneDayColors.primary)
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            // Fixed date header
            HStack(spacing: 0) {
                Text("时间").font(.system(size: 10, weight: .bold))
                    .foregroundStyle(OneDayColors.muted).frame(width: 36)
                ForEach(columns, id: \.key) { date in
                    VStack(spacing: 2) {
                        Text("\(date.month)/\(date.day)")
                            .font(.system(size: mode == 0 ? 11 : 9, weight: .bold))
                            .foregroundStyle(date == ODDate.today(in: state.zone) ? OneDayColors.primary : OneDayColors.ink)
                        if mode == 0 { Text(weekdayZh(date)).font(.system(size: 9)).foregroundStyle(OneDayColors.muted) }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.vertical, 6)
            .background(OneDayColors.sheet)

            HStack(spacing: 0) {
                Button { pageStart = mode == 0 ? pageStart.addingDays(-7) : pageStart.addingMonths(-1) } label: {
                    Image(systemName: "chevron.left").font(.system(size: 14, weight: .bold))
                        .foregroundStyle(OneDayColors.primary).frame(width: 26)
                }
                GeometryReader { geo in
                    let colWidth = geo.size.width / CGFloat(columns.count)
                    ScrollView([.vertical]) {
                        ZStack(alignment: .topLeading) {
                            // Grid background + hour lines
                            ForEach(hours, id: \.self) { hour in
                                let y = CGFloat(hour * 60) * pxPerMinute
                                Path { p in
                                    p.move(to: CGPoint(x: 36, y: y))
                                    p.addLine(to: CGPoint(x: geo.size.width, y: y))
                                }
                                .stroke(OneDayColors.hairline, lineWidth: 0.8)
                                Text(String(format: "%02d:00", hour))
                                    .font(.system(size: 9, weight: .medium))
                                    .foregroundStyle(OneDayColors.muted)
                                    .position(x: 18, y: y)
                            }
                            ForEach(Array(columns.enumerated()), id: \.element.key) { idx, date in
                                let x = 36 + CGFloat(idx) * colWidth
                                if date == ODDate.today(in: state.zone) {
                                    Rectangle().fill(OneDayColors.primaryContainer.opacity(0.55))
                                        .frame(width: colWidth, height: axisHeight)
                                        .offset(x: x)
                                }
                                Rectangle().fill(OneDayColors.hairline)
                                    .frame(width: 0.6, height: axisHeight)
                                    .offset(x: x)
                                // Clips for this date
                                let dayStart = dayStartMillis(date, state.zone)
                                let dayEnd = dayStart + TIMELINE_LENGTH_MS
                                let clips = clipsForDay(state.timeline.segments, dayStart: dayStart,
                                                        dayEnd: dayEnd, nowMillis: state.nowMillis)
                                let eventsById = Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) })
                                ForEach(clips) { clip in
                                    let y1 = CGFloat(clip.visibleStart - dayStart) / 60_000 * pxPerMinute
                                    let y2 = CGFloat(clip.visibleEnd - dayStart) / 60_000 * pxPerMinute
                                    let cat = clip.segment.displayEvent(eventsById)
                                    let fill = clip.segment.isLive ? OneDayColors.liveFill
                                        : cat.map { Color(argb: $0.colorArgb) } ?? OneDayColors.undefinedFill
                                    let ink = cat.map { bulkInk($0.colorArgb) } ?? OneDayColors.undefinedText
                                    Button {
                                        detail = clip.segment
                                    } label: {
                                        ZStack(alignment: .topLeading) {
                                            RoundedRectangle(cornerRadius: 3)
                                                .fill(fill)
                                                .frame(width: max(3, colWidth - 3),
                                                       height: max(2, y2 - y1 - 1))
                                            if y2 - y1 > 22 && mode == 0 {
                                                Text(cat?.name ?? (clip.segment.note.isEmpty ? "未记录" : clip.segment.note))
                                                    .font(.system(size: 9, weight: .bold))
                                                    .foregroundStyle(ink)
                                                    .lineLimit(1)
                                                    .padding(.leading, 3).padding(.top, 2)
                                            }
                                        }
                                    }
                                    .position(x: x + colWidth / 2, y: (y1 + y2) / 2)
                                }
                            }
                            // Today's horizontal red now line
                            let nowMinute = CGFloat(state.nowMillis - dayStartMillis(ODDate.today(in: state.zone), state.zone)) / 60_000
                            let nowY = nowMinute * pxPerMinute
                            Path { p in
                                p.move(to: CGPoint(x: 36, y: nowY))
                                p.addLine(to: CGPoint(x: geo.size.width, y: nowY))
                            }
                            .stroke(OneDayColors.red, lineWidth: 1.2)
                            Circle().fill(OneDayColors.red).frame(width: 6, height: 6)
                                .position(x: 36, y: nowY)
                        }
                        .frame(height: axisHeight)
                    }
                    .gesture(
                        MagnificationGesture()
                            .onChanged { s in
                                let delta = s / zoomScale
                                pxPerMinute = (pxPerMinute * delta).clamped(to: 0.4...3.0)
                                zoomScale = s
                            }
                            .onEnded { _ in zoomScale = 1 }
                    )
                    .simultaneousGesture(
                        DragGesture(minimumDistance: 20)
                            .onEnded { v in
                                if abs(v.translation.width) > 56 && abs(v.translation.width) > abs(v.translation.height) {
                                    pageStart = v.translation.width < 0
                                        ? (mode == 0 ? pageStart.addingDays(7) : pageStart.addingMonths(1))
                                        : (mode == 0 ? pageStart.addingDays(-7) : pageStart.addingMonths(-1))
                                }
                            }
                    )
                }
                Button { pageStart = mode == 0 ? pageStart.addingDays(7) : pageStart.addingMonths(1) } label: {
                    Image(systemName: "chevron.right").font(.system(size: 14, weight: .bold))
                        .foregroundStyle(OneDayColors.primary).frame(width: 26)
                }
            }
            .background(OneDayColors.background)
        }
        .sheet(item: Binding(
            get: { detail.map { PeriodDetailWrapper(segment: $0) } },
            set: { if $0 == nil { detail = nil } }
        )) { wrapper in
            PeriodDetailDialog(state: state, segment: wrapper.segment) {
                state.openEditor(wrapper.segment)
                detail = nil
            }
        }
    }
}

struct PeriodDetailWrapper: Identifiable {
    var id: String { segment.id }
    let segment: TimeSegment
}

private struct PeriodDetailDialog: View {
    @ObservedObject var state: AppState
    let segment: TimeSegment
    let onEdit: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let cat = segment.displayEvent(Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) }))
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Circle().fill(cat.map { Color(argb: $0.colorArgb) } ?? OneDayColors.undefinedBorder)
                    .frame(width: 12, height: 12)
                Text(cat?.name ?? "未记录").font(.system(size: 17, weight: .heavy))
                Spacer()
                Button { dismiss() } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(OneDayColors.muted)
                }
            }
            Text(formatRange(segment.startMillis, segment.endOr(state.nowMillis), state.zone))
                .font(.system(size: 13, weight: .semibold)).foregroundStyle(OneDayColors.muted)
            Text(formatDuration(segment.endOr(state.nowMillis) - segment.startMillis))
                .font(.system(size: 13, weight: .bold)).foregroundStyle(OneDayColors.ink)
            if !segment.note.isEmpty {
                Text(segment.note).font(.system(size: 14)).foregroundStyle(OneDayColors.ink)
            }
            AuxButton(title: "在首页查看 / 编辑", action: onEdit)
        }
        .padding(18)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .presentationDetents([.height(240)])
    }
}
