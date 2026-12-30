import SwiftUI

struct CalendarScreen: View {
    @ObservedObject var state: AppState
    @State private var month: ODDate
    private let weekdays = ["一", "二", "三", "四", "五", "六", "日"]

    init(state: AppState) {
        self.state = state
        _month = State(initialValue: ODDate.today(in: state.zone).monthFirst)
    }

    private var markers: [Int: [Color]] {
        let eventsById = Dictionary(uniqueKeysWithValues: state.timeline.events.map { ($0.id, $0) })
        var map: [Int: [Color]] = [:]
        for seg in state.timeline.segments {
            let d = dateComponents(seg.startMillis, state.zone)
            guard d.year == month.year && d.month == month.month else { continue }
            let color = seg.displayEvent(eventsById).map { Color(argb: $0.colorArgb) }
                ?? OneDayColors.undefinedBorder
            var list = map[d.day] ?? []
            if !list.contains(color) { list.append(color) }
            map[d.day] = list
        }
        return map
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                Spacer()
                Text("\(month.year)年\(month.month)月")
                    .font(.system(size: 18, weight: .heavy))
                    .foregroundStyle(OneDayColors.ink)
                Spacer()
                Button("回到今天") {
                    let today = ODDate.today(in: state.zone)
                    month = today.monthFirst
                    state.replaceRoot(.today(date: today))
                }
                .font(.system(size: 12.5, weight: .bold))
                .foregroundStyle(OneDayColors.primary)
                .padding(.horizontal, 8)
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            HStack {
                Button { month = month.addingMonths(-1) } label: {
                    Image(systemName: "chevron.left").foregroundStyle(OneDayColors.ink)
                        .frame(width: 40, height: 40)
                }
                Spacer()
                HStack(spacing: 0) {
                    ForEach(weekdays, id: \.self) { w in
                        Text(w).font(.system(size: 12, weight: .bold))
                            .foregroundStyle(OneDayColors.muted)
                            .frame(width: 44)
                    }
                }
                Spacer()
                Button { month = month.addingMonths(1) } label: {
                    Image(systemName: "chevron.right").foregroundStyle(OneDayColors.ink)
                        .frame(width: 40, height: 40)
                }
            }
            .background(OneDayColors.sheet)

            ScrollView {
                let firstColumn = month.monthFirst.isoWeekday - 1
                let days = month.daysInMonth
                let today = ODDate.today(in: state.zone)
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 7), spacing: 4) {
                    ForEach(0..<firstColumn, id: \.self) { _ in Color.clear.frame(height: 64) }
                    ForEach(1...days, id: \.self) { d in
                        let date = ODDate(year: month.year, month: month.month, day: d)
                        let label = LunarCalendar.labelFor(date)
                        let dots = markers[d] ?? []
                        Button {
                            state.replaceRoot(.today(date: date))
                        } label: {
                            VStack(spacing: 3) {
                                Text("\(d)")
                                    .font(.system(size: 14, weight: date == today ? .heavy : .semibold))
                                    .foregroundStyle(date == today ? OneDayColors.primary : OneDayColors.ink)
                                Text(label.text)
                                    .font(.system(size: 9.5, weight: label.highlight ? .bold : .regular))
                                    .foregroundStyle(label.highlight ? OneDayColors.primary : OneDayColors.muted)
                                    .lineLimit(1)
                                HStack(spacing: 2) {
                                    ForEach(Array(dots.prefix(5).enumerated()), id: \.offset) { _, c in
                                        Circle().fill(c).frame(width: 4, height: 4)
                                    }
                                }
                                .frame(height: 6)
                            }
                            .frame(maxWidth: .infinity, minHeight: 64)
                            .background(date == today ? OneDayColors.primaryContainer : OneDayColors.sheet)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                        }
                    }
                }
                .padding(10)
            }
            .background(OneDayColors.background)
        }
    }
}
