import SwiftUI

/// 1:1 port of Android ui/export/ExportScreen.kt: standalone spreadsheet export page opened
/// from the home "更多" menu. Owns its date range (default: last month .. today), uses the
/// single-date CalendarPickerSheet for each bound and generates on tap.
struct ExportScreen: View {
    @ObservedObject var state: AppState
    @State private var startDate: ODDate
    @State private var endDate: ODDate
    @State private var pickingDate: Bool? = nil

    init(state: AppState) {
        self.state = state
        let today = ODDate.today(in: state.zone)
        _startDate = State(initialValue: monthsBefore(today, 1))
        _endDate = State(initialValue: today)
    }

    private var invalid: Bool { startDate > endDate }
    private var blocked: Bool { invalid || state.exporting }
    private var totalDays: Int { invalid ? 0 : daysBetween(startDate, endDate) + 1 }

    var body: some View {
        let today = ODDate.today(in: state.zone)
        VStack(spacing: 0) {
            // Header: 52pt, 44pt back + 8pt gap + 17pt ExtraBold title.
            HStack(spacing: 8) {
                AuxIconButton(icon: "arrow.left", action: { state.pop() })
                Text("导出日志")
                    .font(.system(size: 17, weight: .heavy))
                    .foregroundStyle(OneDayColors.ink)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.leading, 16)
            .padding(.trailing, 12)
            .frame(height: 52)

            VStack(alignment: .leading, spacing: 0) {
                Text("选择起止日期生成 Excel 表格，跨天记录保持单行不拆分")
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(OneDayColors.muted)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer().frame(height: 18)

                VStack(spacing: 0) {
                    ExportRangeLine(label: "开始时间", value: fmtExportDate(startDate)) {
                        pickingDate = true
                    }
                    Spacer().frame(height: 9)
                    ExportRangeLine(label: "结束时间", value: fmtExportDate(endDate)) {
                        pickingDate = false
                    }
                    Spacer().frame(height: 10)
                    Rectangle().fill(OneDayColors.border).frame(height: 1)
                    Spacer().frame(height: 10)
                    ExportRangeLine(label: "总天数", value: invalid ? "—" : "\(totalDays) 天")
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(OneDayColors.field)
                .clipShape(RoundedRectangle(cornerRadius: 14))

                if invalid {
                    Text("开始日期不能晚于结束日期")
                        .font(.system(size: 12))
                        .foregroundStyle(OneDayColors.danger)
                        .padding(.top, 8)
                        .padding(.leading, 2)
                }

                Spacer().frame(height: 24)

                if state.exporting {
                    HStack(spacing: 10) {
                        ProgressView()
                            .progressViewStyle(CircularProgressViewStyle(tint: OneDayColors.primary))
                            .frame(width: 20, height: 20)
                        Text("正在生成表格…")
                            .font(.system(size: 14.5, weight: .bold))
                            .foregroundStyle(OneDayColors.inkSoft)
                    }
                    .frame(maxWidth: .infinity, minHeight: 48)
                } else {
                    AuxButton(title: "导出表格", icon: "tablecells", tone: .primary,
                              disabled: blocked) {
                        generate()
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 10)

            Spacer()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(OneDayColors.background.ignoresSafeArea())
        .sheet(item: Binding(
            get: { pickingDate.map { ExportPickingSide(isStart: $0) } },
            set: { if $0 == nil { pickingDate = nil } }
        )) { side in
            CalendarPickerSheet(
                title: side.isStart ? "选择开始日期" : "选择结束日期",
                initial: side.isStart ? startDate : endDate,
                today: today,
                onDismiss: { pickingDate = nil },
                onPick: { date in
                    if side.isStart { startDate = date } else { endDate = date }
                    pickingDate = nil
                }
            )
        }
    }

    private func generate() {
        if blocked { return }
        state.exporting = true
        let start = startDate, end = endDate
        let report = buildExportReport(state.timeline, start: start, end: end,
                                       nowMillis: state.nowMillis, zone: state.zone)
        let rows = XlsxExporter.rows(report)
        let temp = XlsxExporter.write(report)
        let stamp = exportStamp()
        let name = "OneDay-日志-\(stamp).xlsx"
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        let dest = docs.appendingPathComponent(name)
        try? FileManager.default.removeItem(at: dest)
        var savedURL: URL? = nil
        if (try? FileManager.default.copyItem(at: temp, to: dest)) != nil {
            savedURL = dest
        } else {
            savedURL = temp
        }
        state.exporting = false
        if let url = savedURL {
            state.emit("已保存到「文件」：\(name)")
            state.push(.exportResult(ExportOutcome(url: url, rangeLabel: report.rangeLabel, rows: rows)))
        } else {
            state.emit("表格导出失败：无法写入文件")
        }
    }
}

private struct ExportPickingSide: Identifiable {
    let isStart: Bool
    var id: Bool { isStart }
}

private struct ExportRangeLine: View {
    let label: String
    let value: String
    var action: (() -> Void)? = nil

    var body: some View {
        if let action = action {
            Button(action: action) {
                row
            }
            .buttonStyle(.plain)
        } else {
            row
        }
    }

    private var row: some View {
        HStack(spacing: 0) {
            Text(label)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(OneDayColors.muted)
            Spacer(minLength: 8)
            Text(value)
                .font(.system(size: 14, weight: .bold))
                .monospacedDigit()
                .foregroundStyle(OneDayColors.ink)
            if action != nil {
                Spacer().frame(width: 7)
                Image(systemName: "calendar")
                    .font(.system(size: 14))
                    .foregroundStyle(OneDayColors.muted)
                    .frame(width: 16, height: 16)
            }
        }
        .contentShape(Rectangle())
    }
}

private func fmtExportDate(_ date: ODDate) -> String {
    String(format: "%d.%02d.%02d", date.year, date.month, date.day)
}

/// Calendar-safe "N months earlier" keeping the day clamped to the target month length
/// (Java LocalDate.minusMonths semantics; ODDate.addingMonths always resets to day 1).
private func monthsBefore(_ date: ODDate, _ n: Int) -> ODDate {
    let target = date.monthFirst.addingMonths(-n)
    let day = min(date.day, target.daysInMonth)
    return ODDate(year: target.year, month: target.month, day: day)
}

private func exportStamp() -> String {
    let fmt = DateFormatter()
    fmt.locale = Locale(identifier: "en_US_POSIX")
    fmt.dateFormat = "yyyyMMdd-HHmmss"
    return fmt.string(from: Date())
}
