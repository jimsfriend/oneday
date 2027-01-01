import SwiftUI

private let PICKER_WEEKDAYS = ["一", "二", "三", "四", "五", "六", "日"]

/// 1:1 port of Android ui/calendar/CalendarPickerSheet.kt: a standalone single-date control
/// shown in a bottom sheet (OneDaySheet maxHeight 0.92). One month per view with weekday
/// header, day numbers in circles (selected = Primary fill, today = PrimaryContainer) and the
/// lunar label underneath. Tapping a day picks it and closes.
struct CalendarPickerSheet: View {
    let title: String
    let initial: ODDate
    let today: ODDate
    let onDismiss: () -> Void
    let onPick: (ODDate) -> Void

    @State private var month: ODDate

    init(title: String, initial: ODDate, today: ODDate,
         onDismiss: @escaping () -> Void, onPick: @escaping (ODDate) -> Void) {
        self.title = title
        self.initial = initial
        self.today = today
        self.onDismiss = onDismiss
        self.onPick = onPick
        _month = State(initialValue: initial.monthFirst)
    }

    var body: some View {
        OneDaySheet(onDismiss: onDismiss, fixedHeightFraction: nil, maxHeightFraction: 0.92) {
            VStack(alignment: .leading, spacing: 0) {
                Spacer().frame(height: 16)
                Text(title)
                    .font(.system(size: 20, weight: .heavy))
                    .foregroundStyle(OneDayColors.ink)
                Spacer().frame(height: 10)
                HStack(spacing: 0) {
                    AuxIconButton(icon: "chevron.left", action: { month = month.addingMonths(-1) })
                    Text(verbatim: "\(month.year)年\(month.month)月")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                        .frame(maxWidth: .infinity)
                    AuxIconButton(icon: "chevron.right", action: { month = month.addingMonths(1) })
                }
                Spacer().frame(height: 6)
                HStack(spacing: 0) {
                    ForEach(PICKER_WEEKDAYS, id: \.self) { day in
                        Text(day)
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(OneDayColors.axisText)
                            .frame(maxWidth: .infinity)
                    }
                }
                .padding(.vertical, 6)

                // Always six rows of seven cells so the sheet keeps one fixed height for every
                // month (a 4-week month would otherwise make the sheet shorter than a 5-week one).
                let first = month.monthFirst
                let leading = first.isoWeekday - 1
                let days = first.daysInMonth
                ForEach(0..<6, id: \.self) { row in
                    HStack(spacing: 0) {
                        ForEach(0..<7, id: \.self) { col in
                            let offset = row * 7 + col - leading
                            let dayNum = offset + 1
                            ZStack {
                                if offset >= 0 && dayNum <= days {
                                    let date = ODDate(year: month.year, month: month.month, day: dayNum)
                                    CalendarPickerDayCell(
                                        date: date,
                                        selected: date == initial,
                                        isToday: date == today,
                                        onClick: { onPick(date) }
                                    )
                                }
                            }
                            .frame(maxWidth: .infinity, minHeight: 54)
                        }
                    }
                }
                Spacer().frame(height: 14)
            }
            .padding(.horizontal, 18)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

private struct CalendarPickerDayCell: View {
    let date: ODDate
    let selected: Bool
    let isToday: Bool
    let onClick: () -> Void

    var body: some View {
        let lunar = LunarCalendar.labelFor(date)
        Button(action: onClick) {
            VStack(spacing: 0) {
                Text("\(date.day)")
                    .font(.system(size: 14, weight: selected || isToday ? .bold : .medium))
                    .foregroundStyle(selected ? OneDayColors.white
                                     : (isToday ? OneDayColors.primaryDark : OneDayColors.ink))
                    .frame(width: 30, height: 30)
                    .background(selected ? OneDayColors.primary
                                : (isToday ? OneDayColors.primaryContainer : Color.clear))
                    .clipShape(Circle())
                Spacer().frame(height: 2)
                if !lunar.text.isEmpty {
                    Text(lunar.text)
                        .font(.system(size: 9, weight: lunar.highlight ? .semibold : .regular))
                        .foregroundStyle(lunar.highlight ? OneDayColors.primary : OneDayColors.muted)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 54)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
