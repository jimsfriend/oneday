import SwiftUI

/// 1:1 port of Android ui/stats/StatsScreen.kt: default range is the last year, both dates
/// are daily averages, the chart is a smooth stacked gradient area chart (not a bar chart),
/// and the ranking uses the same daily-average values.
struct StatsScreen: View {
    @ObservedObject var state: AppState
    @State private var startDate: ODDate
    @State private var endDate: ODDate
    @State private var pickingDate: Bool? = nil

    init(state: AppState) {
        self.state = state
        let today = ODDate.today(in: state.zone)
        let prevYear = ODDate(year: today.year - 1, month: today.month, day: 1)
        let day = min(today.day, prevYear.daysInMonth)
        _startDate = State(initialValue: ODDate(year: prevYear.year, month: prevYear.month, day: day))
        _endDate = State(initialValue: today)
    }

    private var today: ODDate { ODDate.today(in: state.zone) }
    private var period: StatsPeriod {
        statsPeriod(startDate: startDate, endDate: endDate, today: today, zone: state.zone)
    }
    private var result: StatsResult {
        computeStats(state.timeline.segments, state.timeline.events,
                     period, nowMillis: state.nowMillis, zone: state.zone)
    }

    var body: some View {
        let stats = result
        let totalsByCat = totalsByCategory(stats)
        let layers = sortedLayers(stats, totalsByCat)
        let bucketDays = computeBucketDays(stats, today: today, zone: state.zone)
        let bucketAverages = computeBucketAverages(stats, bucketDays: bucketDays)
        let elapsedDays = max(1, period.elapsedDays)
        let avgByCat = totalsByCat.mapValues { $0 / Int64(elapsedDays) }

        VStack(spacing: 0) {
            // Header: 52pt, 44pt back + 8pt gap + 17pt ExtraBold title.
            HStack(spacing: 8) {
                BackIconButton { state.pop() }
                Text("统计")
                    .font(.system(size: 17, weight: .heavy))
                    .foregroundStyle(OneDayColors.ink)
                    .lineLimit(1)
                Spacer()
            }
            .padding(.horizontal, 12)
            .frame(height: 52)

            // Inline date range row: two equal-width fields, tap either for a single-date picker.
            HStack(spacing: 8) {
                DateField(label: "开始", date: startDate) { pickingDate = true }
                DateField(label: "结束", date: endDate) { pickingDate = false }
            }
            .padding(.horizontal, 20)
            .padding(.top, 2)

            if stats.totalMillis <= 0 {
                VStack(spacing: 4) {
                    Text("这段时间还没有记录")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(OneDayColors.muted)
                    Text("在首页时间轴记录后，这里会出现时长统计")
                        .font(.system(size: 12))
                        .foregroundStyle(OneDayColors.muted)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("共 \(stats.recordedDays) 天")
                            .font(.system(size: 12))
                            .foregroundStyle(OneDayColors.muted)
                            .padding(.horizontal, 20)
                            .padding(.top, 6)

                        StatsAreaChart(
                            stats: stats, layers: layers,
                            bucketAverages: bucketAverages, bucketDays: bucketDays
                        )
                        .padding(.top, 6)
                        .frame(height: 240)

                        RankingList(ranks: layers, avgByCat: avgByCat)
                            .padding(.horizontal, 20)

                        Spacer().frame(height: 24)
                    }
                }
            }
        }
        .background(OneDayColors.background)
        .sheet(item: Binding(
            get: { pickingDate.map { PickingSide(isStart: $0) } },
            set: { if $0 == nil { pickingDate = nil } }
        )) { side in
            StatsDatePickerSheet(
                title: side.isStart ? "选择开始日期" : "选择结束日期",
                initial: side.isStart ? startDate : endDate,
                today: today,
                onDismiss: { pickingDate = nil },
                onPick: { picked in
                    if side.isStart { startDate = picked } else { endDate = picked }
                    pickingDate = nil
                }
            )
        }
    }
}

private struct PickingSide: Identifiable {
    let isStart: Bool
    var id: Bool { isStart }
}

// MARK: - Pure stats helpers (mirror StatsScreen.kt)

private func totalsByCategory(_ stats: StatsResult) -> [String: Int64] {
    var out: [String: Int64] = [:]
    for bucket in stats.buckets {
        for (id, ms) in bucket.totals { out[id, default: 0] += ms }
    }
    return out
}

private func sortedLayers(_ stats: StatsResult, _ totals: [String: Int64]) -> [StatsCategory] {
    stats.categories
        .filter { (totals[$0.id] ?? 0) > 0 }
        .sorted { a, b in
            let ta = totals[a.id] ?? 0, tb = totals[b.id] ?? 0
            if ta != tb { return ta > tb }
            if a.sortOrder != b.sortOrder { return a.sortOrder < b.sortOrder }
            return a.name < b.name
        }
}

private func computeBucketDays(_ stats: StatsResult, today: ODDate, zone: TimeZone) -> [Int] {
    stats.buckets.map { bucket in
        let span = bucket.span
        let endDay = dateComponents(span.endMillis, zone)
        let cap = today.addingDays(1)
        let last = endDay < cap ? endDay : cap
        return max(0, daysBetween(span.date, last))
    }
}

private func computeBucketAverages(_ stats: StatsResult, bucketDays: [Int]) -> [Int64] {
    stats.buckets.enumerated().map { i, bucket in
        let days = bucketDays[i]
        return days > 0 ? bucket.totalMillis / Int64(days) : 0
    }
}

private func formatStatDuration(_ ms: Int64) -> String {
    ms <= 0 ? "0m" : formatCompactDuration(ms)
}

private func formatTick(_ ms: Int64) -> String {
    if ms <= 0 { return "0" }
    let totalMinutes = ms / MINUTE_MS
    let hours = totalMinutes / 60
    let minutes = totalMinutes % 60
    if hours > 0 && minutes == 0 { return "\(hours)h" }
    if hours > 0 { return "\(hours)h\(minutes)m" }
    return "\(minutes)m"
}

private func niceStepMs(_ maxMs: Int64) -> Int64 {
    if maxMs <= 0 { return 30 * MINUTE_MS }
    let minutes: [Int64] = [
        5, 10, 15, 30,
        60, 120, 180, 240, 360, 480, 720, 960, 1440,
        2880, 4320, 7200, 14400, 28800, 43200, 86400,
    ]
    for m in minutes {
        let s = m * MINUTE_MS
        if maxMs <= s * 4 { return s }
    }
    let day = 1440 * MINUTE_MS
    return max(1, (maxMs + 4 * day - 1) / (4 * day)) * day
}

private func percentLabel(_ value: Int64, _ total: Int64) -> String {
    if total <= 0 || value <= 0 { return "0%" }
    let pct = Double(value) * 100.0 / Double(total)
    return pct < 1.0 ? "<1%" : "\(Int(pct.rounded()))%"
}

private func percentFraction(_ value: Int64, _ total: Int64) -> CGFloat {
    if total <= 0 || value <= 0 { return 0 }
    return min(1, max(0.02, CGFloat(value) / CGFloat(total)))
}

private func lerpArgb(_ a: UInt64, _ b: UInt64, _ t: Double) -> UInt64 {
    func byte(_ x: Double) -> UInt64 { UInt64(min(255, max(0, x.rounded()))) }
    let ar = Double((a >> 16) & 0xFF), ag = Double((a >> 8) & 0xFF), ab = Double(a & 0xFF)
    let br = Double((b >> 16) & 0xFF), bg = Double((b >> 8) & 0xFF), bb = Double(b & 0xFF)
    return (0xFF << 24)
        | (byte(ar + (br - ar) * t) << 16)
        | (byte(ag + (bg - ag) * t) << 8)
        | byte(ab + (bb - ab) * t)
}

private func shownLabelIndices(_ n: Int) -> Set<Int> {
    if n <= 12 { return Set(0..<max(0, n)) }
    let step = (n + 11) / 12
    var set = Set(stride(from: 0, to: n, by: step))
    if let last = set.max(), last != n - 1 {
        if n - 1 - last >= step { set.insert(n - 1) }
        else { set.remove(last); set.insert(n - 1) }
    }
    return set
}

/// Fritsch-Carlson harmonic means: C1-smooth cubic through every point, no overshoot.
private func hermiteSlopes(_ ys: [CGFloat], dx: CGFloat) -> [CGFloat] {
    let n = ys.count
    if n < 2 { return Array(repeating: 0, count: n) }
    var s = [CGFloat](repeating: 0, count: n - 1)
    for i in 0..<(n - 1) { s[i] = (ys[i + 1] - ys[i]) / dx }
    var m = [CGFloat](repeating: 0, count: n)
    m[0] = s[0]
    m[n - 1] = s[n - 2]
    if n > 2 {
        for i in 1..<(n - 1) {
            m[i] = s[i - 1] * s[i] <= 0 ? 0 : 2 * s[i - 1] * s[i] / (s[i - 1] + s[i])
        }
    }
    return m
}

private func buildBandPath(_ xs: [CGFloat], _ topYs: [CGFloat], _ botYs: [CGFloat], dx: CGFloat) -> Path {
    let n = xs.count
    var path = Path()
    guard n >= 2 else { return path }
    let mt = hermiteSlopes(topYs, dx: dx)
    let mb = hermiteSlopes(botYs, dx: dx)
    path.move(to: CGPoint(x: xs[0], y: topYs[0]))
    for i in 0..<(n - 1) {
        path.addCurve(to: CGPoint(x: xs[i + 1], y: topYs[i + 1]),
                      control1: CGPoint(x: xs[i] + dx / 3, y: topYs[i] + mt[i] * dx / 3),
                      control2: CGPoint(x: xs[i + 1] - dx / 3, y: topYs[i + 1] - mt[i + 1] * dx / 3))
    }
    path.addLine(to: CGPoint(x: xs[n - 1], y: botYs[n - 1]))
    for i in stride(from: n - 2, through: 0, by: -1) {
        path.addCurve(to: CGPoint(x: xs[i], y: botYs[i]),
                      control1: CGPoint(x: xs[i + 1] - dx / 3, y: botYs[i + 1] - mb[i + 1] * dx / 3),
                      control2: CGPoint(x: xs[i] + dx / 3, y: botYs[i] + mb[i] * dx / 3))
    }
    path.closeSubpath()
    return path
}

private func buildLinePath(_ xs: [CGFloat], _ ys: [CGFloat], dx: CGFloat) -> Path {
    let n = xs.count
    var path = Path()
    guard n >= 2 else { return path }
    let m = hermiteSlopes(ys, dx: dx)
    path.move(to: CGPoint(x: xs[0], y: ys[0]))
    for i in 0..<(n - 1) {
        path.addCurve(to: CGPoint(x: xs[i + 1], y: ys[i + 1]),
                      control1: CGPoint(x: xs[i] + dx / 3, y: ys[i] + m[i] * dx / 3),
                      control2: CGPoint(x: xs[i + 1] - dx / 3, y: ys[i + 1] - m[i + 1] * dx / 3))
    }
    return path
}

// MARK: - Date field

private struct DateField: View {
    let label: String
    let date: ODDate
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Text(label)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(OneDayColors.muted)
                Text(String(format: "%d.%02d.%02d", date.year, date.month, date.day))
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(OneDayColors.ink)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "calendar")
                    .font(.system(size: 16))
                    .foregroundStyle(OneDayColors.muted)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(OneDayColors.field)
            .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Stacked gradient area chart

private struct StatsAreaChart: View {
    let stats: StatsResult
    let layers: [StatsCategory]
    let bucketAverages: [Int64]
    let bucketDays: [Int]

    var body: some View {
        let n = stats.buckets.count
        if layers.isEmpty || bucketAverages.allSatisfy({ $0 <= 0 }) || n <= 0 { return AnyView(EmptyView()) }
        return AnyView(ChartCanvas(
            stats: stats, layers: layers,
            bucketAverages: bucketAverages, bucketDays: bucketDays
        ))
    }
}

private struct ChartCanvas: View {
    let stats: StatsResult
    let layers: [StatsCategory]
    let bucketAverages: [Int64]
    let bucketDays: [Int]

    var body: some View {
        let n = stats.buckets.count
        let labels = shownLabelIndices(n)
        Canvas { context, size in
            let railW: CGFloat = 38
            let rightPad: CGFloat = 10
            let topPad: CGFloat = 12
            let bottomPad: CGFloat = 22
            let plotLeft = railW
            let plotRight = size.width - rightPad
            let plotTop = topPad
            let plotBottom = size.height - bottomPad
            let plotW = plotRight - plotLeft
            let plotH = plotBottom - plotTop
            guard plotW > 0, plotH > 0 else { return }

            // Points sit on the plot edges so the band fills the full width.
            let dx = n > 1 ? plotW / CGFloat(n - 1) : plotW
            let xs: [CGFloat] = n > 1
                ? (0..<n).map { plotLeft + CGFloat($0) * dx }
                : [plotLeft + plotW / 2]

            let maxMs = bucketAverages.max() ?? 0
            let step = niceStepMs(maxMs)
            let tickCount = max(1, Int((maxMs + step - 1) / step))
            let yMaxMs = max(1, step * Int64(tickCount))
            func yOfMillis(_ v: Int64) -> CGFloat {
                plotBottom - plotH * CGFloat(v) / CGFloat(yMaxMs)
            }

            // Horizontal grid + y labels (left rail).
            for k in 1...tickCount {
                let gy = yOfMillis(step * Int64(k))
                if gy >= plotTop - 0.5 {
                    var line = Path()
                    line.move(to: CGPoint(x: plotLeft, y: gy))
                    line.addLine(to: CGPoint(x: plotRight, y: gy))
                    context.stroke(line, with: .color(OneDayColors.axisLine.opacity(0.55)), lineWidth: 0.8)
                }
            }
            for k in 0...tickCount {
                let text = formatTick(step * Int64(k))
                if let resolved = context.resolveText(at: CGPoint(x: plotLeft - 6, y: yOfMillis(step * Int64(k))),
                                                      text: text, font: .system(size: 10, weight: .medium),
                                                      color: OneDayColors.muted, anchor: .trailing) {
                    context.draw(resolved, at: CGPoint(x: plotLeft - 6, y: yOfMillis(step * Int64(k))),
                                 anchor: .trailing)
                }
            }
            var base = Path()
            base.move(to: CGPoint(x: plotLeft, y: plotBottom))
            base.addLine(to: CGPoint(x: plotRight, y: plotBottom))
            context.stroke(base, with: .color(OneDayColors.axisLine), lineWidth: 1.1)

            // X labels (all buckets when few, evenly thinned when many).
            for i in 0..<n where labels.contains(i) {
                let label = stats.buckets[i].span.axisLabel
                let x = min(max(xs[i], 0), size.width)
                if let resolved = context.resolveText(at: CGPoint(x: x, y: plotBottom + 6),
                                                      text: label, font: .system(size: 10, weight: .semibold),
                                                      color: OneDayColors.muted, anchor: .top) {
                    context.draw(resolved, at: CGPoint(x: x, y: plotBottom + 6), anchor: .top)
                }
            }

            // Cumulative stack boundaries, in daily-average millis per bucket.
            var boundsVal = Array(repeating: [CGFloat](repeating: 0, count: n), count: layers.count + 1)
            for c in layers.indices {
                let id = layers[c].id
                for i in 0..<n {
                    let v = bucketDays[i] > 0
                        ? CGFloat((stats.buckets[i].totals[id] ?? 0) / Int64(bucketDays[i]))
                        : 0
                    boundsVal[c + 1][i] = boundsVal[c][i] + v
                }
            }
            let boundsY = boundsVal.map { vals in
                vals.map { plotBottom - plotH * ($0 / CGFloat(yMaxMs)) }
            }

            // Bands, bottom layer first: each fades from its pure colour toward the paper colour.
            for c in layers.indices {
                let topYs = boundsY[c + 1]
                let botYs = boundsY[c]
                let color = Color(hex: layers[c].colorArgb)
                let fade = Color(hex: lerpArgb(layers[c].colorArgb, 0xFFFFFCF5, 0.46))
                let path = buildBandPath(xs, topYs, botYs, dx: dx)
                let gTop = topYs.min() ?? 0
                let gBottom = max(botYs.max() ?? 0, gTop + 1)
                context.fill(path, with: .linearGradient(
                    Gradient(colors: [color, fade]),
                    startPoint: CGPoint(x: 0, y: gTop),
                    endPoint: CGPoint(x: 0, y: gBottom)
                ))
            }
            // Thin paper-coloured gaps between layers, then a defined silhouette on the top edge.
            if layers.count > 1 {
                for c in 1..<layers.count {
                    context.stroke(buildLinePath(xs, boundsY[c], dx: dx),
                                   with: .color(OneDayColors.background.opacity(0.9)), lineWidth: 1.1)
                }
            }
            context.stroke(buildLinePath(xs, boundsY[layers.count], dx: dx),
                           with: .color(OneDayColors.ink.opacity(0.55)), lineWidth: 1.5)
        }
    }
}

// MARK: - Ranking list

private struct RankingList: View {
    let ranks: [StatsCategory]
    let avgByCat: [String: Int64]
    private var total: Int64 { avgByCat.values.reduce(0, +) }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("分类日均")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(OneDayColors.muted)
                .padding(.top, 10)
                .padding(.bottom, 2)
            ForEach(ranks, id: \.id) { cat in
                let v = avgByCat[cat.id] ?? 0
                let color = Color(hex: cat.colorArgb)
                VStack(spacing: 5) {
                    HStack(spacing: 9) {
                        Circle().fill(color).frame(width: 9, height: 9)
                        Text(cat.name)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(OneDayColors.ink)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                        Text(formatStatDuration(v))
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundStyle(OneDayColors.ink)
                        Spacer().frame(width: 1)
                        Text(percentLabel(v, total))
                            .font(.system(size: 12))
                            .foregroundStyle(OneDayColors.muted)
                            .frame(width: 40, alignment: .trailing)
                    }
                    GeometryReader { geo in
                        ZStack(alignment: .leading) {
                            RoundedRectangle(cornerRadius: 2).fill(OneDayColors.field)
                            RoundedRectangle(cornerRadius: 2).fill(color)
                                .frame(width: max(2, geo.size.width * percentFraction(v, total)))
                        }
                    }
                    .frame(height: 4)
                }
                .padding(.vertical, 7)
            }
        }
    }
}

// MARK: - Single-date picker (Android CalendarPickerSheet.kt)

private struct StatsDatePickerSheet: View {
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
        _month = State(initialValue: ODDate(year: initial.year, month: initial.month, day: 1))
    }

    private let weekdays = ["一", "二", "三", "四", "五", "六", "日"]

    var body: some View {
        OneDaySheet(onDismiss: onDismiss, fixedHeightFraction: nil, maxHeightFraction: 0.92) {
            VStack(spacing: 0) {
                Spacer().frame(height: 16)
                Text(title)
                    .font(.system(size: 20, weight: .heavy))
                    .foregroundStyle(OneDayColors.ink)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Spacer().frame(height: 10)
                HStack {
                    AuxIconButton(icon: "chevron.left", action: { month = month.addingMonths(-1) })
                    Text("\(month.year)年\(month.month)月")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                        .frame(maxWidth: .infinity)
                    AuxIconButton(icon: "chevron.right", action: { month = month.addingMonths(1) })
                }
                Spacer().frame(height: 6)
                HStack {
                    ForEach(weekdays, id: \.self) { w in
                        Text(w)
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(OneDayColors.axisText)
                            .frame(maxWidth: .infinity)
                    }
                }
                .padding(.vertical, 6)
                let leading = month.isoWeekday - 1
                let days = month.daysInMonth
                ForEach(0..<6, id: \.self) { row in
                    HStack(spacing: 0) {
                        ForEach(0..<7, id: \.self) { col in
                            let offset = row * 7 + col - leading
                            let dayNum = offset + 1
                            if offset >= 0 && dayNum <= days {
                                let date = ODDate(year: month.year, month: month.month, day: dayNum)
                                PickerDayCell(date: date, selected: date == initial,
                                              isToday: date == today, action: { onPick(date) })
                            } else {
                                Spacer().frame(maxWidth: .infinity, minHeight: 54)
                            }
                        }
                    }
                }
                Spacer().frame(height: 14)
            }
            .padding(.horizontal, 16)
        }
    }
}

private struct PickerDayCell: View {
    let date: ODDate
    let selected: Bool
    let isToday: Bool
    let action: () -> Void

    var body: some View {
        let lunar = LunarCalendar.labelFor(date)
        Button(action: action) {
            VStack(spacing: 2) {
                Text("\(date.day)")
                    .font(.system(size: 14, weight: selected || isToday ? .bold : .medium))
                    .foregroundStyle(selected ? .white : (isToday ? OneDayColors.primaryDark : OneDayColors.ink))
                    .frame(width: 30, height: 30)
                    .background(selected ? OneDayColors.primary : (isToday ? OneDayColors.primaryContainer : .clear))
                    .clipShape(Circle())
                if !lunar.text.isEmpty {
                    Text(lunar.text)
                        .font(.system(size: 9, weight: lunar.highlight ? .semibold : .regular))
                        .foregroundStyle(lunar.highlight ? OneDayColors.primary : OneDayColors.muted)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 54)
            .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
    }
}
