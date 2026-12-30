import Foundation

struct StatsBucketSpan {
    let startMillis: Int64
    let endMillis: Int64
    let axisLabel: String
    let title: String
    let date: ODDate
}

struct StatsPeriod {
    let start: ODDate
    let endExclusive: ODDate
    let buckets: [StatsBucketSpan]
    let title: String
    let elapsedDays: Int
}

private let DAILY_BUCKET_MAX_DAYS = 62

func statsPeriod(startDate: ODDate, endDate: ODDate, today: ODDate, zone: TimeZone) -> StatsPeriod {
    let from = startDate <= endDate ? startDate : endDate
    let to = startDate <= endDate ? endDate : startDate
    let endExclusive = to.addingDays(1)
    let totalDays = daysBetween(from, endExclusive)
    var buckets: [StatsBucketSpan] = []
    if totalDays <= DAILY_BUCKET_MAX_DAYS {
        for i in 0..<totalDays {
            let d = from.addingDays(i)
            buckets.append(StatsBucketSpan(
                startMillis: dayStartMillis(d, zone),
                endMillis: dayStartMillis(d.addingDays(1), zone),
                axisLabel: "\(d.day)",
                title: "\(d.month)月\(d.day)日 \(weekdayZh(d))",
                date: d))
        }
    } else {
        var m = from.monthFirst
        let lastMonth = to.monthFirst
        while m <= lastMonth {
            let monthFirst = ODDate(year: m.year, month: m.month, day: 1)
            let monthEnd = m.addingMonths(1)
            let bucketStart = monthFirst < from ? from : monthFirst
            let bucketEnd = monthEnd > endExclusive ? endExclusive : monthEnd
            buckets.append(StatsBucketSpan(
                startMillis: dayStartMillis(bucketStart, zone),
                endMillis: dayStartMillis(bucketEnd, zone),
                axisLabel: "\(m.month)月",
                title: "\(m.year)年\(m.month)月",
                date: bucketStart))
            m = m.addingMonths(1)
        }
    }
    let title: String
    if from == to {
        title = "\(to.year)年\(to.month)月\(to.day)日"
    } else if from.year == to.year {
        title = "\(from.year)年\(from.month)月\(from.day)日 – \(to.month)月\(to.day)日"
    } else {
        title = "\(from.year).\(from.month).\(from.day) – \(to.year).\(to.month).\(to.day)"
    }
    let elapsed = max(0, daysBetween(from, min(endExclusive, today.addingDays(1))))
    return StatsPeriod(start: from, endExclusive: endExclusive, buckets: buckets,
                       title: title, elapsedDays: elapsed)
}

struct StatsCategory {
    let id: String
    let name: String
    let colorArgb: UInt64
    let sortOrder: Int
}

struct StatsBucket {
    let span: StatsBucketSpan
    let totals: [String: Int64]
    let totalMillis: Int64
}

struct StatsResult {
    let buckets: [StatsBucket]
    let categories: [StatsCategory]
    let totalMillis: Int64
    let segmentCount: Int
    let recordedDays: Int
}

func computeStats(_ segments: [TimeSegment], _ events: [EventType],
                  _ period: StatsPeriod, nowMillis: Int64, zone: TimeZone) -> StatsResult {
    let spans = period.buckets
    let liveById = Dictionary(uniqueKeysWithValues: events.map { ($0.id, $0) })
    let liveVisible = events.visibleEvents
    let liveVisibleIds = Set(liveVisible.map { $0.id })
    guard let rangeStart = spans.first?.startMillis, let rangeEnd = spans.last?.endMillis else {
        return StatsResult(buckets: [], categories: [], totalMillis: 0, segmentCount: 0, recordedDays: 0)
    }
    var bucketTotals = Array(repeating: [String: Int64](), count: spans.count)
    var segmentCount = 0
    var recordedDayEpochs = Set<Int>()

    for segment in segments.sorted(by: { $0.startMillis < $1.startMillis }) {
        let start = segment.startMillis
        let end = segment.endOr(nowMillis)
        if end <= rangeStart || start >= rangeEnd || end <= start { continue }
        guard let category = segment.displayEvent(liveById), liveVisibleIds.contains(category.id) else { continue }
        let segStart = max(start, rangeStart)
        let segEnd = min(end, rangeEnd)
        if segEnd > segStart {
            var day = dateComponents(segStart, zone)
            let lastDay = dateComponents(segEnd - 1, zone)
            var guardCount = 0
            while day <= lastDay && guardCount < 4000 {
                recordedDayEpochs.insert(daysBetween(ODDate(year: 1970, month: 1, day: 1), day))
                day = day.addingDays(1)
                guardCount += 1
            }
        }
        var idx = firstBucketIndex(spans, max(start, rangeStart))
        var touched = false
        while idx < spans.count {
            let span = spans[idx]
            if span.startMillis >= end { break }
            let from = max(start, span.startMillis)
            let to = min(end, span.endMillis)
            let length = to - from
            if length > 0 {
                bucketTotals[idx][category.id, default: 0] += length
                touched = true
            }
            idx += 1
        }
        if touched { segmentCount += 1 }
    }

    let categories = liveVisible.map { StatsCategory(id: $0.id, name: $0.name, colorArgb: $0.colorArgb, sortOrder: $0.sortOrder) }
    let buckets = spans.enumerated().map { i, span in
        StatsBucket(span: span, totals: bucketTotals[i], totalMillis: bucketTotals[i].values.reduce(0, +))
    }
    return StatsResult(buckets: buckets, categories: categories,
                       totalMillis: buckets.reduce(0) { $0 + $1.totalMillis },
                       segmentCount: segmentCount, recordedDays: recordedDayEpochs.count)
}

private func firstBucketIndex(_ spans: [StatsBucketSpan], _ millis: Int64) -> Int {
    var lo = 0, hi = spans.count - 1, result = spans.count
    while lo <= hi {
        let mid = (lo + hi) / 2
        if spans[mid].endMillis > millis {
            result = mid
            hi = mid - 1
        } else {
            lo = mid + 1
        }
    }
    return result
}
