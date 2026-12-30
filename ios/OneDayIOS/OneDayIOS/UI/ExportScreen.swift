import SwiftUI

struct ExportScreen: View {
    @ObservedObject var state: AppState
    @State private var start: ODDate
    @State private var end: ODDate
    @State private var showPicker = false

    init(state: AppState) {
        self.state = state
        let today = ODDate.today(in: state.zone)
        _start = State(initialValue: ODDate(year: today.year, month: today.month, day: 1).addingMonths(-1))
        _end = State(initialValue: today)
    }

    private var report: ExportReport {
        buildExportReport(state.timeline, start: start, end: end,
                          nowMillis: state.nowMillis, zone: state.zone)
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                Text("导出表格").font(.system(size: 19, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("选择时间范围").font(.system(size: 14, weight: .bold)).foregroundStyle(OneDayColors.muted)
                        RangeLine(label: "开始日期", value: "\(start.year)-\(start.month)-\(start.day)") { showPicker = true }
                        RangeLine(label: "结束日期", value: "\(end.year)-\(end.month)-\(end.day)") { showPicker = true }
                    }
                    .padding(14)
                    .background(OneDayColors.sheet)
                    .clipShape(RoundedRectangle(cornerRadius: 16))

                    HStack {
                        Text("共 \(report.entries.count) 条记录")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(OneDayColors.muted)
                        Spacer()
                        Text(report.rangeLabel)
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(OneDayColors.muted)
                    }
                    .padding(.horizontal, 4)

                    // Preview of the first few rows
                    VStack(alignment: .leading, spacing: 0) {
                        Text("预览").font(.system(size: 13, weight: .bold)).foregroundStyle(OneDayColors.muted)
                            .padding(.bottom, 8)
                        ForEach(report.entries.prefix(6), id: \.startTime) { entry in
                            HStack {
                                Text(entry.startTime).font(.system(size: 11, design: .monospaced))
                                Spacer()
                                Text(entry.category?.name ?? "未记录")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(entry.category.map { Color(argb: $0.colorArgb) } ?? OneDayColors.muted)
                                Text(entry.duration).font(.system(size: 11)).foregroundStyle(OneDayColors.muted)
                            }
                            .padding(.vertical, 7)
                            .overlay(Rectangle().fill(OneDayColors.hairline).frame(height: 0.6), alignment: .bottom)
                        }
                    }
                    .padding(14)
                    .background(OneDayColors.sheet)
                }
                .padding(16)
            }

            AuxButton(title: state.exporting ? "正在生成…" : "导出表格",
                      icon: "square.and.arrow.down",
                      disabled: state.exporting) {
                state.exporting = true
                let url = XlsxExporter.write(report)
                // Save a copy into the app's Documents folder for Files access.
                let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
                let dest = docs.appendingPathComponent(url.lastPathComponent)
                try? FileManager.default.copyItem(at: url, to: dest)
                state.exporting = false
                state.emit("表格已导出")
                state.push(.exportResult(dest))
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
            .background(OneDayColors.background)
        }
        .sheet(isPresented: $showPicker) {
            CalendarPickerSheet(title: "导出区间", start: $start, end: $end) {}
        }
    }
}

private struct RangeLine: View {
    let label: String
    let value: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack {
                Text(label).font(.system(size: 13.5, weight: .medium)).foregroundStyle(OneDayColors.muted)
                Spacer()
                Text(value).font(.system(size: 14, weight: .bold)).foregroundStyle(OneDayColors.ink)
                Image(systemName: "chevron.right").font(.system(size: 12)).foregroundStyle(OneDayColors.muted)
            }
            .padding(.vertical, 10)
            .overlay(Rectangle().fill(OneDayColors.hairline).frame(height: 0.6), alignment: .bottom)
        }
    }
}
