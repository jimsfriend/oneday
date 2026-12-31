import SwiftUI

/// Reusable date-range picker (Android CalendarPickerSheet.kt).
struct CalendarPickerSheet: View {
    let title: String
    @Binding var start: ODDate
    @Binding var end: ODDate
    let onApply: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var month: ODDate
    @State private var selectingStart = true
    @State private var draftStart: ODDate
    @State private var draftEnd: ODDate

    init(title: String, start: Binding<ODDate>, end: Binding<ODDate>, onApply: @escaping () -> Void) {
        self.title = title
        self._start = start
        self._end = end
        self.onApply = onApply
        let s = start.wrappedValue
        _month = State(initialValue: s.monthFirst)
        _draftStart = State(initialValue: s)
        _draftEnd = State(initialValue: end.wrappedValue)
    }

    private let weekdays = ["一", "二", "三", "四", "五", "六", "日"]

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                HStack {
                    Button { month = month.addingMonths(-1) } label: {
                        Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                            .foregroundStyle(OneDayColors.ink).frame(width: 40, height: 40)
                    }
                    Spacer()
                    Text("\(month.year)年\(month.month)月")
                        .font(.system(size: 16, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                    Spacer()
                    Button { month = month.addingMonths(1) } label: {
                        Image(systemName: "chevron.right").font(.system(size: 18, weight: .bold))
                            .foregroundStyle(OneDayColors.ink).frame(width: 40, height: 40)
                    }
                }
                HStack {
                    DateChip(label: "开始", date: draftStart, active: selectingStart) { selectingStart = true }
                    DateChip(label: "结束", date: draftEnd, active: !selectingStart) { selectingStart = false }
                }
                HStack(spacing: 0) {
                    ForEach(weekdays, id: \.self) { w in
                        Text(w).font(.system(size: 12, weight: .bold))
                            .foregroundStyle(OneDayColors.muted)
                            .frame(maxWidth: .infinity)
                    }
                }
                let firstColumn = month.monthFirst.isoWeekday - 1
                let days = month.daysInMonth
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 7), spacing: 4) {
                    ForEach(0..<firstColumn, id: \.self) { _ in Color.clear.frame(height: 48) }
                    ForEach(1...days, id: \.self) { d in
                        let date = ODDate(year: month.year, month: month.month, day: d)
                        let inRange = date >= draftStart && date <= draftEnd
                        let lunar = LunarCalendar.labelFor(date)
                        Button {
                            if selectingStart {
                                draftStart = min(date, draftEnd)
                            } else {
                                draftEnd = max(date, draftStart)
                            }
                        } label: {
                            VStack(spacing: 2) {
                                Text("\(d)").font(.system(size: 14, weight: .bold))
                                Text(lunar.text).font(.system(size: 9))
                                    .lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .foregroundStyle(inRange ? .white : (lunar.highlight ? OneDayColors.primary : OneDayColors.ink))
                            .background(inRange ? OneDayColors.primary : OneDayColors.field)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                        }
                    }
                }
                Spacer()
                AuxButton(title: "确定", tone: .primary, action: {
                    start = draftStart
                    end = draftEnd
                    onApply()
                    dismiss()
                })
            }
            .padding(16)
            .background(OneDayColors.background)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }.foregroundStyle(OneDayColors.muted)
                }
            }
        }
        .presentationDetents([.large])
    }
}

private struct DateChip: View {
    let label: String
    let date: ODDate
    let active: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Text(label).font(.system(size: 10, weight: .medium)).foregroundStyle(OneDayColors.muted)
                Text("\(date.year)-\(date.month)-\(date.day)")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(active ? OneDayColors.primary : OneDayColors.ink)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
            .background(active ? OneDayColors.primaryContainer : OneDayColors.field)
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
    }
}
