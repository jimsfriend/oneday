import SwiftUI

private let CALENDAR_WEEKDAYS = ["一", "二", "三", "四", "五", "六", "日"]
/// ±120 months around the entry month (241 sections): plenty to browse, cheap to lay out.
private let CALENDAR_MONTH_RADIUS = 120
private let CALENDAR_MONTH_COUNT = CALENDAR_MONTH_RADIUS * 2 + 1
let CALENDAR_CENTER_INDEX = CALENDAR_MONTH_RADIUS

/// 1:1 port of Android ui/calendar/CalendarScreen.kt: one continuous vertically scrolling
/// list of months (not a paged single month), sticky top bar showing the visible month and a
/// floating "今" button that glides back to the current month. Always opens on the current
/// month (the fixed centre index) and only spans ±120 months.
struct CalendarScreen: View {
    @ObservedObject var state: AppState
    @State private var anchorMonth: ODDate
    /// Month index currently at the top of the viewport, derived from real layout frames
    /// (never from an estimate), so the header always matches what is on screen.
    @State private var visibleIndex: Int = CALENDAR_CENTER_INDEX
    /// Index the initial centring loop last observed; nil until the first layout pass.
    @State private var observedTop: Int? = nil
    @State private var centering = false

    init(state: AppState) {
        self.state = state
        let today = ODDate.today(in: state.zone)
        _anchorMonth = State(initialValue: today.monthFirst)
    }

    private func monthAt(_ index: Int) -> ODDate {
        anchorMonth.addingMonths(index - CALENDAR_CENTER_INDEX)
    }

    /// LazyVStack estimates offsets for unrealised rows, so a single scrollTo(centre) can land
    /// a few months off. Re-issue it until the measured top index is the centre month.
    private func centerOnAppear(_ proxy: ScrollViewProxy) {
        guard !centering else { return }
        centering = true
        let delays: [Double] = [0.05, 0.18, 0.36, 0.65]
        for (i, delay) in delays.enumerated() {
            DispatchQueue.main.asyncAfter(deadline: .now() + delay) {
                let atCentre = observedTop == CALENDAR_CENTER_INDEX && visibleIndex == CALENDAR_CENTER_INDEX
                if atCentre { return }
                // After the last pass leave the user alone (they may have started scrolling).
                if i == delays.count - 1 && observedTop != nil && abs((observedTop ?? 0) - CALENDAR_CENTER_INDEX) <= 2 {
                    return
                }
                proxy.scrollTo(CALENDAR_CENTER_INDEX, anchor: .top)
                visibleIndex = CALENDAR_CENTER_INDEX
            }
        }
    }

    var body: some View {
        let today = ODDate.today(in: state.zone)
        let currentMonth = today.monthFirst
        let visibleMonth = monthAt(min(max(visibleIndex, 0), CALENDAR_MONTH_COUNT - 1))
        let palette = Dictionary(uniqueKeysWithValues: state.timeline.events.map {
            ($0.id, Color(argb: $0.colorArgb))
        })
        let markers = buildDayMarkers(state.timeline.segments, nowMillis: state.nowMillis,
                                      zone: state.zone)

        ScrollViewReader { proxy in
            ZStack(alignment: .bottomTrailing) {
                OneDayColors.background.ignoresSafeArea()

                VStack(spacing: 0) {
                    CalendarTopBar(month: visibleMonth, onBackToToday: { state.backToToday() })
                    ScrollView {
                        LazyVStack(spacing: 0) {
                            ForEach(0..<CALENDAR_MONTH_COUNT, id: \.self) { index in
                                MonthSection(
                                    month: monthAt(index),
                                    today: today,
                                    currentMonth: currentMonth,
                                    markers: markers,
                                    palette: palette,
                                    onOpenDay: { date in state.openDayFromCalendar(date) }
                                )
                                .background(GeometryReader { geo in
                                    Color.clear.preference(
                                        key: MonthTopPreferenceKey.self,
                                        value: [index: geo.frame(in: .named("calendarScroll")).minY]
                                    )
                                })
                                .id(index)
                            }
                        }
                    }
                    .coordinateSpace(name: "calendarScroll")
                    .onPreferenceChange(MonthTopPreferenceKey.self) { tops in
                        guard !tops.isEmpty else { return }
                        // The top-most visible month: largest index whose top is still above
                        // the viewport's leading edge; otherwise the closest one below it.
                        let above = tops.filter { $0.value <= 1 }
                        if let hit = above.max(by: { $0.value < $1.value }) {
                            observedTop = hit.key
                            if visibleIndex != hit.key { visibleIndex = hit.key }
                        } else if let first = tops.min(by: { $0.value < $1.value }) {
                            observedTop = first.key
                            if visibleIndex != first.key { visibleIndex = first.key }
                        }
                    }
                    .onAppear { centerOnAppear(proxy) }
                }

                // Floating "今" button: one tap glides back to the current month.
                Button {
                    withAnimation(.easeOut(duration: 0.3)) {
                        proxy.scrollTo(CALENDAR_CENTER_INDEX, anchor: .top)
                    }
                    visibleIndex = CALENDAR_CENTER_INDEX
                    observedTop = CALENDAR_CENTER_INDEX
                } label: {
                    Text("今")
                        .font(.system(size: 19, weight: .bold))
                        .foregroundStyle(OneDayColors.white)
                        .frame(width: 52, height: 52)
                        .background(OneDayColors.primary)
                        .clipShape(Circle())
                        .shadow(color: Color.black.opacity(0.22), radius: 10, y: 4)
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.94))
                .padding(.trailing, 20)
                .padding(.bottom, 24)
            }
        }
    }
}

private struct MonthTopPreferenceKey: PreferenceKey {
    static let defaultValue: [Int: CGFloat] = [:]
    static func reduce(value: inout [Int: CGFloat], nextValue: () -> [Int: CGFloat]) {
        value.merge(nextValue(), uniquingKeysWith: { _, new in new })
    }
}

private struct CalendarTopBar: View {
    let month: ODDate
    let onBackToToday: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Button(action: onBackToToday) {
                Image(systemName: "arrow.left")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(OneDayColors.ink)
                    .frame(width: 36, height: 36)
                    .background(OneDayColors.field)
                    .clipShape(Circle())
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.92))
            Text("\(month.year)年\(month.month)月")
                .font(.system(size: 22, weight: .heavy))
                .foregroundStyle(OneDayColors.ink)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 18)
        .frame(height: 52)
    }
}

private struct CalendarWeekdayRow: View {
    var body: some View {
        HStack(spacing: 0) {
            ForEach(CALENDAR_WEEKDAYS, id: \.self) { day in
                Text(day)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(OneDayColors.axisText)
                    .frame(maxWidth: .infinity)
            }
        }
        .padding(.vertical, 6)
    }
}

private struct MonthSection: View {
    let month: ODDate
    let today: ODDate
    let currentMonth: ODDate
    let markers: [ODDate: [String]]
    let palette: [String: Color]
    let onOpenDay: (ODDate) -> Void

    var body: some View {
        let first = month.monthFirst
        let leading = first.isoWeekday - 1
        let days = first.daysInMonth
        let rows = max(1, (leading + days + 6) / 7)

        VStack(alignment: .leading, spacing: 0) {
            Spacer().frame(height: 14)
            Text("\(month.year)年\(month.month)月")
                .font(.system(size: 15, weight: month == currentMonth ? .bold : .medium))
                .foregroundStyle(OneDayColors.ink)
            Spacer().frame(height: 8)
            CalendarWeekdayRow()

            ForEach(0..<rows, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(0..<7, id: \.self) { col in
                        let offset = row * 7 + col - leading
                        let dayNum = offset + 1
                        ZStack {
                            if offset >= 0 && dayNum <= days {
                                let date = ODDate(year: month.year, month: month.month, day: dayNum)
                                CalendarDayCell(
                                    date: date,
                                    isToday: date == today,
                                    eventIds: markers[date] ?? [],
                                    palette: palette,
                                    onOpenDay: onOpenDay
                                )
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
                Spacer().frame(height: 2)
            }
            Spacer().frame(height: 10)
            Rectangle()
                .fill(OneDayColors.border)
                .frame(height: 1)
        }
        .padding(.horizontal, 10)
    }
}

private struct CalendarDayCell: View {
    let date: ODDate
    let isToday: Bool
    let eventIds: [String]
    let palette: [String: Color]
    let onOpenDay: (ODDate) -> Void

    var body: some View {
        let lunar = LunarCalendar.labelFor(date)
        Button {
            onOpenDay(date)
        } label: {
            VStack(spacing: 0) {
                Text("\(date.day)")
                    .font(.system(size: 13, weight: isToday ? .bold : .medium))
                    .foregroundStyle(isToday ? OneDayColors.white : OneDayColors.ink)
                    .frame(width: 24, height: 24)
                    .background(isToday ? OneDayColors.primary : Color.clear)
                    .clipShape(Circle())
                Spacer().frame(height: 2)
                if !lunar.text.isEmpty {
                    Text(lunar.text)
                        .font(.system(size: 9, weight: lunar.highlight ? .semibold : .regular))
                        .foregroundStyle(lunar.highlight ? OneDayColors.primary : OneDayColors.muted)
                        .lineLimit(1)
                } else {
                    Spacer().frame(height: 11)
                }
                Spacer().frame(height: 2)
                HStack(spacing: 2) {
                    ForEach(Array(eventIds.prefix(3).enumerated()), id: \.offset) { _, id in
                        Circle()
                            .fill(palette[id] ?? OneDayColors.undefinedBorder)
                            .frame(width: 4, height: 4)
                    }
                }
                .frame(height: 5)
            }
            .frame(width: 46, height: 62)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Maps every date a segment touches to the event ids seen that day, so one clip can colour
/// several days (Android buildDayMarkers).
private func buildDayMarkers(_ segments: [TimeSegment], nowMillis: Int64,
                             zone: TimeZone) -> [ODDate: [String]] {
    var byDate: [ODDate: [String]] = [:]
    for segment in segments {
        let end = segment.endMillis ?? nowMillis
        if end <= segment.startMillis { continue }
        var date = dateComponents(segment.startMillis, zone)
        let lastDate = dateComponents(end, zone)
        var guardCount = 0
        while date <= lastDate && guardCount < 400 {
            guardCount += 1
            if let eid = segment.eventId, !(byDate[date]?.contains(eid) ?? false) {
                byDate[date, default: []].append(eid)
            }
            date = date.addingDays(1)
        }
    }
    return byDate
}
