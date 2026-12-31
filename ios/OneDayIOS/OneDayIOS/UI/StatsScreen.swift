import SwiftUI

struct StatsScreen: View {
    @ObservedObject var state: AppState
    @State private var startDate: ODDate
    @State private var endDate: ODDate
    @State private var showPicker = false

    init(state: AppState) {
        self.state = state
        let today = ODDate.today(in: state.zone)
        _startDate = State(initialValue: today.addingDays(-6))
        _endDate = State(initialValue: today)
    }

    private var period: StatsPeriod {
        statsPeriod(startDate: startDate, endDate: endDate,
                    today: ODDate.today(in: state.zone), zone: state.zone)
    }
    private var result: StatsResult {
        computeStats(state.timeline.segments, state.timeline.events,
                     period, nowMillis: state.nowMillis, zone: state.zone)
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                Text("统计").font(.system(size: 19, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    // Date range row
                    HStack(spacing: 8) {
                        DateField(text: "\(startDate.month)月\(startDate.day)日") { showPicker = true }
                        Text("–").foregroundStyle(OneDayColors.muted)
                        DateField(text: "\(endDate.month)月\(endDate.day)日") { showPicker = true }
                        Spacer()
                        Menu {
                            Button("近 7 天") { let t = ODDate.today(in: state.zone); startDate = t.addingDays(-6); endDate = t }
                            Button("本月") { let t = ODDate.today(in: state.zone); startDate = t.monthFirst; endDate = t }
                            Button("近 30 天") { let t = ODDate.today(in: state.zone); startDate = t.addingDays(-29); endDate = t }
                        } label: {
                            Image(systemName: "calendar").font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(OneDayColors.primary)
                                .frame(width: 36, height: 36)
                                .background(OneDayColors.field).clipShape(Circle())
                        }
                    }
                    Text(period.title)
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(OneDayColors.muted)

                    // Summary
                    HStack(spacing: 10) {
                        SummaryCard(title: "总记录", value: formatDuration(result.totalMillis))
                        SummaryCard(title: "记录天数", value: "\(result.recordedDays) 天")
                        SummaryCard(title: "日均", value: result.recordedDays > 0
                                    ? formatDuration(result.totalMillis / Int64(result.recordedDays)) : "0分钟")
                    }

                    // Stacked bar chart
                    StatsChart(result: result)

                    // Ranking
                    VStack(alignment: .leading, spacing: 10) {
                        Text("分类排行")
                            .font(.system(size: 15, weight: .heavy))
                            .foregroundStyle(OneDayColors.ink)
                        let totals = result.categories.map { cat in
                            (cat, result.buckets.reduce(Int64(0)) { $0 + ($1.totals[cat.id] ?? 0) })
                        }.sorted { $0.1 > $1.1 }
                        ForEach(totals, id: \.0.id) { cat, total in
                            if total > 0 {
                                RankingRow(name: cat.name, color: Color(argb: cat.colorArgb),
                                           duration: formatDuration(total),
                                           ratio: result.totalMillis > 0 ? Double(total) / Double(result.totalMillis) : 0)
                            }
                        }
                    }
                    .padding(14)
                    .background(OneDayColors.sheet)
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                }
                .padding(16)
            }
            .background(OneDayColors.background)
        }
        .sheet(isPresented: $showPicker) {
            CalendarPickerSheet(title: "统计区间", start: $startDate, end: $endDate) {}
        }
    }
}

private struct DateField: View {
    let text: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(text)
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(OneDayColors.ink)
                .padding(.horizontal, 12).padding(.vertical, 9)
                .background(OneDayColors.field)
                .clipShape(RoundedRectangle(cornerRadius: 10))
        }
    }
}

private struct SummaryCard: View {
    let title: String
    let value: String
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.system(size: 11, weight: .medium)).foregroundStyle(OneDayColors.muted)
            Text(value).font(.system(size: 15, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                .lineLimit(1).minimumScaleFactor(0.75)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }
}

private struct StatsChart: View {
    let result: StatsResult

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("每日分布")
                .font(.system(size: 15, weight: .heavy))
                .foregroundStyle(OneDayColors.ink)
            let maxMs = result.buckets.map { $0.totalMillis }.max() ?? 0
            let niceMax = niceStep(maxMs)
            GeometryReader { geo in
                let h = geo.size.height
                let plotH = h - 26
                let count = max(1, result.buckets.count)
                let slot = (geo.size.width - 30) / CGFloat(count)
                let barW = min(28, max(2, slot - 3))
                ZStack(alignment: .leading) {
                    ForEach([0.25, 0.5, 0.75, 1.0], id: \.self) { frac in
                        let y = plotH * (1 - CGFloat(frac))
                        Path { p in
                            p.move(to: CGPoint(x: 30, y: y))
                            p.addLine(to: CGPoint(x: geo.size.width, y: y))
                        }
                        .stroke(OneDayColors.hairline, lineWidth: 0.8)
                        Text(formatTick(Int64(Double(niceMax) * frac)))
                            .font(.system(size: 9, weight: .medium))
                            .foregroundStyle(OneDayColors.muted)
                            .position(x: 15, y: y - 6)
                    }
                    ForEach(Array(result.buckets.enumerated()), id: \.element.span.startMillis) { i, bucket in
                        let x = 30 + CGFloat(i) * slot + (slot - barW) / 2
                        ForEach(stacked(bucket, maxMs: niceMax, plotH: plotH), id: \.categoryId) { seg in
                            Rectangle()
                                .fill(Color(argb: seg.colorArgb))
                                .frame(width: barW, height: max(1, seg.height))
                                .position(x: x + barW / 2, y: seg.centerY)
                        }
                        if count <= 14 || i % max(1, count / 10) == 0 {
                            Text(bucket.span.axisLabel)
                                .font(.system(size: 9, weight: .medium))
                                .foregroundStyle(OneDayColors.muted)
                                .position(x: x + barW / 2, y: plotH + 12)
                        }
                    }
                }
            }
            .frame(height: 180)
        }
        .padding(14)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }


    private struct StackSegment {
        let categoryId: String
        let colorArgb: UInt64
        let height: CGFloat
        let centerY: CGFloat
    }

    private func stacked(_ bucket: StatsBucket, maxMs: Int64, plotH: CGFloat) -> [StackSegment] {
        var y = plotH
        var out: [StackSegment] = []
        for cat in result.categories {
            let ms = bucket.totals[cat.id] ?? 0
            if ms <= 0 { continue }
            let bh = CGFloat(Double(ms) / Double(max(1, maxMs))) * plotH
            out.append(StackSegment(categoryId: cat.id, colorArgb: cat.colorArgb,
                                    height: max(1, bh), centerY: y - bh / 2))
            y -= bh
        }
        return out
    }

    private func niceStep(_ maxMs: Int64) -> Int64 {
        if maxMs <= 0 { return MINUTE_MS * 60 }
        let raw = Double(maxMs) / 3.0
        let exp = pow(10.0, floor(log10(raw)))
        let norm = raw / exp
        let nice = norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 5 ? 5 : 10
        return max(MINUTE_MS, Int64(Double(nice) * exp))
    }

    private func formatTick(_ ms: Int64) -> String {
        let h = ms / (MINUTE_MS * 60)
        let m = (ms / MINUTE_MS) % 60
        return h > 0 ? "\(h)h" : "\(m)m"
    }
}

private struct RankingRow: View {
    let name: String
    let color: Color
    let duration: String
    let ratio: Double
    var body: some View {
        VStack(spacing: 5) {
            HStack {
                Circle().fill(color).frame(width: 9, height: 9)
                Text(name).font(.system(size: 13.5, weight: .semibold)).foregroundStyle(OneDayColors.ink)
                Spacer()
                Text(duration).font(.system(size: 13, weight: .bold)).foregroundStyle(OneDayColors.ink)
                Text(String(format: "%.0f%%", ratio * 100))
                    .font(.system(size: 11.5, weight: .medium)).foregroundStyle(OneDayColors.muted)
                    .frame(width: 38, alignment: .trailing)
            }
            GeometryReader { geo in
                RoundedRectangle(cornerRadius: 3)
                    .fill(color)
                    .frame(width: max(2, geo.size.width * CGFloat(min(1, ratio))), height: 6)
            }
            .frame(height: 6)
        }
    }
}
