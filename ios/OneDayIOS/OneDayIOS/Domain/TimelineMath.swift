import Foundation

let MINUTE_MS: Int64 = 60_000
let DAY_MINUTES = 1440
let TIMELINE_LENGTH_MS: Int64 = Int64(DAY_MINUTES) * MINUTE_MS
let MIN_SEGMENT_DURATION_MS: Int64 = 1
let MIN_ADD_DURATION_MS: Int64 = 1

let VIRTUAL_GAP_PREFIX = "virtual-gap:"
let VIRTUAL_FUTURE_PREFIX = "virtual-future:"
let PENDING_EDIT_PREFIX = "pending-edit:"

func floorDiv(_ a: Int64, _ b: Int64) -> Int64 {
    let q = a / b
    let r = a % b
    return (r != 0 && (r < 0) != (b < 0)) ? q - 1 : q
}

func floorToMinute(_ epochMillis: Int64) -> Int64 {
    floorDiv(epochMillis, MINUTE_MS) * MINUTE_MS
}

func dayStartMillis(_ date: ODDate, _ zone: TimeZone) -> Int64 {
    date.startMillis(in: zone)
}

func minuteOfDay(_ millis: Int64, _ dayStart: Int64) -> Int {
    Int(floor(Double(millis - dayStart) / Double(MINUTE_MS))).clamped(0, DAY_MINUTES)
}

extension Int {
    func clamped(_ lo: Int, _ hi: Int) -> Int { Swift.min(Swift.max(self, lo), hi) }
}

extension Comparable {
    func clamped(to range: ClosedRange<Self>) -> Self {
        Swift.min(Swift.max(self, range.lowerBound), range.upperBound)
    }
}

func hmComponents(_ epochMillis: Int64, _ zone: TimeZone) -> (hour: Int, minute: Int) {
    var cal = Calendar(identifier: .gregorian)
    cal.timeZone = zone
    let d = Date(timeIntervalSince1970: Double(epochMillis) / 1000.0)
    let c = cal.dateComponents([.hour, .minute], from: d)
    return (c.hour ?? 0, c.minute ?? 0)
}

func dateComponents(_ epochMillis: Int64, _ zone: TimeZone) -> ODDate {
    ODDate(date: Date(timeIntervalSince1970: Double(epochMillis) / 1000.0), zone: zone)
}

func formatHm(_ epochMillis: Int64, _ zone: TimeZone) -> String {
    let c = hmComponents(epochMillis, zone)
    return String(format: "%02d:%02d", c.hour, c.minute)
}

func formatFullHm(_ epochMillis: Int64, _ zone: TimeZone) -> String {
    let d = dateComponents(epochMillis, zone)
    let c = hmComponents(epochMillis, zone)
    return String(format: "%04d-%02d-%02d %02d:%02d", d.year, d.month, d.day, c.hour, c.minute)
}

func weekdayZh(_ weekday: Int) -> String {
    ["", "周一", "周二", "周三", "周四", "周五", "周六", "周日"][weekday.clamped(0, 7)]
}

func weekdayZh(_ date: ODDate) -> String { weekdayZh(date.isoWeekday) }

func formatDateHeader(_ date: ODDate) -> String {
    "\(date.month)月\(date.day)日 \(weekdayZh(date))"
}

struct AxisDateLabel {
    let text: String
    let isYearBoundary: Bool
}

func axisDateLabel(_ date: ODDate, today: ODDate) -> AxisDateLabel {
    if date == today { return AxisDateLabel(text: "今天", isYearBoundary: false) }
    if date.month == 1 && date.day == 1 {
        return AxisDateLabel(text: "\(date.year)年", isYearBoundary: true)
    }
    return AxisDateLabel(text: "\(date.month)月\(date.day)日", isYearBoundary: false)
}

func formatRange(_ startMillis: Int64, _ endMillis: Int64, _ zone: TimeZone) -> String {
    let s = dateComponents(startMillis, zone)
    let e = dateComponents(endMillis, zone)
    if s == e { return "\(formatHm(startMillis, zone)) – \(formatHm(endMillis, zone))" }
    return "\(s.month)月\(s.day)日 \(formatHm(startMillis, zone)) – \(e.month)月\(e.day)日 \(formatHm(endMillis, zone))"
}

func formatDuration(_ durationMillis: Int64) -> String {
    if durationMillis <= 0 { return "0分钟" }
    let totalMinutes = durationMillis / MINUTE_MS
    if totalMinutes <= 0 { return "不足1分钟" }
    let hours = totalMinutes / 60
    let minutes = totalMinutes % 60
    if hours > 0 && minutes > 0 { return "\(hours)小时\(minutes)分" }
    if hours > 0 { return "\(hours)小时" }
    return "\(minutes)分钟"
}

func formatCompactDuration(_ durationMillis: Int64) -> String {
    let totalMinutes = durationMillis / MINUTE_MS
    if totalMinutes <= 0 { return "<1m" }
    let hours = totalMinutes / 60
    let minutes = totalMinutes % 60
    if hours > 0 && minutes > 0 { return "\(hours)h\(minutes)m" }
    if hours > 0 { return "\(hours)h" }
    return "\(minutes)m"
}

func formatElapsed(_ ms: Int64) -> String {
    let total = max(0, ms / 1000)
    let h = total / 3600
    let m = (total % 3600) / 60
    let s = total % 60
    return h > 0
        ? String(format: "%02d:%02d:%02d", h, m, s)
        : String(format: "%02d:%02d", m, s)
}

// MARK: - Segment classification

extension TimeSegment {
    var isUndefined: Bool { endMillis != nil && eventId == nil && note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    var isPendingEdit: Bool { (id.hasPrefix(PENDING_EDIT_PREFIX) || isVirtualGap(id)) && isUndefined }
    var isUnrecorded: Bool { eventId == nil && note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    var isPendingPlaceholder: Bool { eventId == PENDING_EVENT_ID && note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    var isBlankSlot: Bool { isUndefined || isPendingPlaceholder || isPendingEdit }
}

func validateRecordedContent(_ eventId: String?, _ note: String) -> String? {
    if eventId == nil && note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
        return "请至少选择分类或填写备注"
    }
    return nil
}

func virtualGapId(_ start: Int64, _ end: Int64) -> String { "\(VIRTUAL_GAP_PREFIX)\(start):\(end)" }
func virtualFutureId(_ start: Int64, _ end: Int64) -> String { "\(VIRTUAL_FUTURE_PREFIX)\(start):\(end)" }
func pendingEditId(_ start: Int64, _ end: Int64) -> String { "\(PENDING_EDIT_PREFIX)\(start):\(end)" }
func isVirtualFuture(_ id: String) -> Bool { id.hasPrefix(VIRTUAL_FUTURE_PREFIX) }
func isVirtualGap(_ id: String) -> Bool { id.hasPrefix(VIRTUAL_GAP_PREFIX) || id.hasPrefix(VIRTUAL_FUTURE_PREFIX) }

func parseVirtualGap(_ id: String) -> (Int64, Int64)? {
    let prefix: String
    if id.hasPrefix(VIRTUAL_GAP_PREFIX) { prefix = VIRTUAL_GAP_PREFIX }
    else if id.hasPrefix(VIRTUAL_FUTURE_PREFIX) { prefix = VIRTUAL_FUTURE_PREFIX }
    else { return nil }
    let parts = id.dropFirst(prefix.count).split(separator: ":")
    guard parts.count == 2, let s = Int64(parts[0]), let e = Int64(parts[1]) else { return nil }
    return (s, e)
}

func clipsForDay(_ segments: [TimeSegment], dayStart: Int64, dayEnd: Int64, nowMillis: Int64) -> [DayClip] {
    var result: [DayClip] = []
    for segment in segments {
        let rawEnd = segment.endOr(nowMillis)
        if rawEnd <= dayStart || segment.startMillis >= dayEnd { continue }
        let visibleStart = max(segment.startMillis, dayStart)
        let visibleEnd = min(rawEnd, dayEnd)
        if visibleEnd <= visibleStart { continue }
        result.append(DayClip(segment: segment, visibleStart: visibleStart, visibleEnd: visibleEnd,
                              isLive: segment.endMillis == nil,
                              clippedStart: segment.startMillis < dayStart,
                              clippedEnd: rawEnd > dayEnd))
    }
    result.sort { a, b in
        if a.visibleStart != b.visibleStart { return a.visibleStart < b.visibleStart }
        return a.segment.id < b.segment.id
    }
    return result
}

private func addVirtualSlot(_ out: inout [DayClip], id: String, start: Int64, end: Int64,
                            from: Int64, to: Int64) {
    let visibleStart = max(start, from)
    let visibleEnd = min(end, to)
    if visibleEnd <= visibleStart { return }
    out.append(DayClip(
        segment: TimeSegment(id: id, startMillis: start, endMillis: end, eventId: nil, note: "",
                             createdAt: start, updatedAt: start),
        visibleStart: visibleStart, visibleEnd: visibleEnd, isLive: false,
        clippedStart: start < from, clippedEnd: end > to))
}

/// Real clips in [from, to) plus canonical day/now/hour-aligned virtual slots for uncovered time.
func clipsForRangeWithGaps(_ segments: [TimeSegment], from: Int64, to: Int64,
                           nowMillis: Int64, anchorMillis: Int64) -> [DayClip] {
    if to <= from { return [] }
    let dayMs = TIMELINE_LENGTH_MS
    let hourMs: Int64 = 3_600_000
    let nowMinute = floorToMinute(nowMillis)

    let sorted = clipsForDay(segments, dayStart: from, dayEnd: to, nowMillis: nowMillis)
        .sorted { a, b in
            if a.visibleStart != b.visibleStart { return a.visibleStart < b.visibleStart }
            if a.visibleEnd != b.visibleEnd { return a.visibleEnd < b.visibleEnd }
            return a.segment.id < b.segment.id
        }
    var real: [DayClip] = []
    for i in sorted.indices {
        let clip = sorted[i]
        let nextStart = i + 1 < sorted.count ? sorted[i + 1].visibleStart : nil
        let visibleEnd = (nextStart != nil && nextStart! < clip.visibleEnd) ? nextStart! : clip.visibleEnd
        if visibleEnd == clip.visibleEnd {
            real.append(clip)
        } else {
            real.append(DayClip(segment: clip.segment, visibleStart: clip.visibleStart,
                                visibleEnd: visibleEnd, isLive: clip.isLive,
                                clippedStart: clip.clippedStart, clippedEnd: true))
        }
    }

    let windowStart = anchorMillis + floorDiv(from - anchorMillis, dayMs) * dayMs
    let windowEnd = anchorMillis + (floorDiv(to - 1 - anchorMillis, dayMs) + 1) * dayMs

    var occupied: [(Int64, Int64)] = []
    for segment in segments {
        let start = segment.startMillis
        let end = segment.endOr(nowMillis)
        if end <= start || end <= windowStart || start >= windowEnd { continue }
        occupied.append((start, end))
    }
    occupied.sort { $0.0 < $1.0 }
    var merged: [(Int64, Int64)] = []
    for (start, end) in occupied {
        if let last = merged.last, start <= last.1 {
            merged[merged.count - 1] = (last.0, max(last.1, end))
        } else {
            merged.append((start, end))
        }
    }

    var gaps: [(Int64, Int64)] = []
    var cursor = windowStart
    for (start, end) in merged {
        let boundedStart = max(start, windowStart)
        let boundedEnd = min(end, windowEnd)
        if boundedEnd <= boundedStart { continue }
        if boundedStart > cursor { gaps.append((cursor, boundedStart)) }
        cursor = max(cursor, boundedEnd)
        if cursor >= windowEnd { break }
    }
    if cursor < windowEnd { gaps.append((cursor, windowEnd)) }

    var result = real
    for (gapStart, gapEnd) in gaps {
        var cuts: [Int64] = [gapStart]
        var day = windowStart + (floorDiv(gapStart - windowStart, dayMs) + 1) * dayMs
        while day < gapEnd {
            cuts.append(day)
            day += dayMs
        }
        if nowMinute > gapStart && nowMinute < gapEnd { cuts.append(nowMinute) }
        cuts.append(gapEnd)
        cuts.sort()

        for i in 0..<(cuts.count - 1) {
            let hs = cuts[i], he = cuts[i + 1]
            if he - hs < MIN_SEGMENT_DURATION_MS { continue }
            if he <= nowMinute {
                addVirtualSlot(&result, id: virtualGapId(hs, he), start: hs, end: he, from: from, to: to)
            } else {
                var hourStart = anchorMillis + floorDiv(hs - anchorMillis, hourMs) * hourMs
                while hourStart < he {
                    let fs = max(hourStart, hs)
                    let fe = min(hourStart + hourMs, he)
                    if fe - fs >= MIN_SEGMENT_DURATION_MS {
                        addVirtualSlot(&result, id: virtualFutureId(fs, fe), start: fs, end: fe, from: from, to: to)
                    }
                    hourStart += hourMs
                }
            }
        }
    }
    result.sort { a, b in
        if a.visibleStart != b.visibleStart { return a.visibleStart < b.visibleStart }
        if a.visibleEnd != b.visibleEnd { return a.visibleEnd < b.visibleEnd }
        return a.segment.id < b.segment.id
    }
    return result
}

private let MAX_FREE_DRAG_MS: Int64 = 100 * 365 * 24 * 60 * 60_000

func clampBoundary(_ segments: [TimeSegment], segmentId: String, moveStart: Bool,
                   requested: Int64, nowMillis: Int64) -> Int64 {
    let sorted = segments.sorted { $0.startMillis < $1.startMillis }
    guard let index = sorted.firstIndex(where: { $0.id == segmentId }) else { return requested }
    let cur = sorted[index]
    if moveStart {
        let prevEnd = index > 0 ? sorted[index - 1].endOr(nowMillis) : cur.startMillis - MAX_FREE_DRAG_MS
        let upper = cur.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
        return requested.clamped(to: min(prevEnd, upper)...upper)
    }
    guard let ownEnd = cur.endMillis else { return requested }
    let nextStart = index + 1 < sorted.count ? sorted[index + 1].startMillis : ownEnd + MAX_FREE_DRAG_MS
    let lower = cur.startMillis + MIN_SEGMENT_DURATION_MS
    return requested.clamped(to: lower...max(nextStart, lower))
}

func applyBoundaryDrag(_ segments: [TimeSegment], drag: BoundaryDrag?, nowMillis: Int64) -> [TimeSegment] {
    guard let drag = drag, let index = segments.firstIndex(where: { $0.id == drag.segmentId }) else { return segments }
    let target = clampBoundary(segments, segmentId: drag.segmentId, moveStart: drag.moveStart,
                               requested: drag.boundaryAt, nowMillis: nowMillis)
    var out = segments
    if drag.moveStart { out[index].startMillis = target }
    else { out[index].endMillis = target }
    return out
}

func timeNeighbors(_ segments: [TimeSegment], segmentId: String) -> (TimeSegment?, TimeSegment?) {
    let sorted = segments.sorted { $0.startMillis < $1.startMillis }
    guard let index = sorted.firstIndex(where: { $0.id == segmentId }) else { return (nil, nil) }
    let prev = index > 0 ? sorted[index - 1] : nil
    let next = index + 1 < sorted.count ? sorted[index + 1] : nil
    return (prev, next)
}

func validateTimeEdit(_ segments: [TimeSegment], segmentId: String, newStart: Int64,
                      newEnd: Int64?, nowMillis: Int64, zone: TimeZone) -> String? {
    guard let segment = segments.first(where: { $0.id == segmentId }) else { return "时间段不存在" }
    let live = segment.endMillis == nil
    let (previous, next) = timeNeighbors(segments, segmentId: segmentId)
    guard let end = live ? nowMillis : newEnd else { return "请选择结束时间" }
    if newStart >= end { return "开始时间必须早于结束时间" }
    if end - newStart < MIN_SEGMENT_DURATION_MS { return "每个时间段不能为空" }
    if previous == nil {
        if newStart != segment.startMillis { return "这是时间轴起点，开始时间不可修改" }
    } else {
        let earliest = previous!.startMillis + MIN_SEGMENT_DURATION_MS
        if newStart < earliest { return "开始时间太早：前一段不能为空（最早 \(formatHm(earliest, zone))）" }
    }
    if !live {
        guard next != nil else { return "找不到后一时间段" }
        let latest = next!.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
        if end > latest { return "结束时间太晚：后一段不能为空（最晚 \(formatHm(latest, zone))）" }
    }
    return nil
}

struct CreateClipPlan {
    var liveToDeleteId: String? = nil
    var liveToClose: TimeSegment? = nil
    let created: TimeSegment
    var newLive: TimeSegment? = nil
}

func planCreateClip(_ segments: [TimeSegment], startMillis: Int64, endMillis: Int64,
                    eventId: String?, note: String, nowMillis: Int64,
                    newId: String, newLiveId: String) -> CreateClipPlan? {
    let closed = segments.filter { $0.endMillis != nil }
    if closed.contains(where: { startMillis < $0.endMillis! && endMillis > $0.startMillis }) { return nil }
    let created = TimeSegment(id: newId, startMillis: startMillis, endMillis: endMillis,
                              eventId: eventId, note: note, createdAt: nowMillis, updatedAt: nowMillis)
    func freshLive(_ start: Int64) -> TimeSegment {
        TimeSegment(id: newLiveId, startMillis: start, endMillis: nil, eventId: nil, note: "",
                    createdAt: nowMillis, updatedAt: nowMillis)
    }
    guard let live = segments.first(where: { $0.endMillis == nil }) else {
        return CreateClipPlan(created: created, newLive: freshLive(max(nowMillis, endMillis)))
    }
    if endMillis <= live.startMillis {
        if live.startMillis > nowMillis {
            return CreateClipPlan(liveToDeleteId: live.id, created: created, newLive: freshLive(nowMillis))
        }
        return CreateClipPlan(created: created)
    }
    let leftEnd = min(startMillis, nowMillis)
    let closeLive: TimeSegment? = (leftEnd - live.startMillis >= MIN_SEGMENT_DURATION_MS)
        ? live.with(endMillis: leftEnd, updatedAt: nowMillis) : nil
    return CreateClipPlan(
        liveToDeleteId: closeLive == nil ? live.id : nil,
        liveToClose: closeLive,
        created: created,
        newLive: freshLive(max(nowMillis, endMillis)))
}

extension TimeSegment {
    func with(id: String? = nil, startMillis: Int64? = nil, endMillis: Int64?? = nil,
              eventId: String?? = nil, note: String? = nil, createdAt: Int64? = nil,
              updatedAt: Int64? = nil, eventSnapshot: EventSnapshot?? = nil) -> TimeSegment {
        TimeSegment(
            id: id ?? self.id,
            startMillis: startMillis ?? self.startMillis,
            endMillis: endMillis ?? self.endMillis,
            eventId: eventId ?? self.eventId,
            note: note ?? self.note,
            createdAt: createdAt ?? self.createdAt,
            updatedAt: updatedAt ?? self.updatedAt,
            eventSnapshot: eventSnapshot ?? self.eventSnapshot)
    }
}
