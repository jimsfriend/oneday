import Foundation

// MARK: - Calendar date value (mirrors java.time.LocalDate)

struct ODDate: Equatable, Hashable, Comparable {
    let year: Int
    let month: Int
    let day: Int

    var key: Int { year * 10000 + month * 100 + day }

    static func < (lhs: ODDate, rhs: ODDate) -> Bool { lhs.key < rhs.key }

    static func today(in zone: TimeZone = .current) -> ODDate {
        ODDate(date: Date(), zone: zone)
    }

    init(date: Date, zone: TimeZone = .current) {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let c = cal.dateComponents([.year, .month, .day], from: date)
        self.year = c.year ?? 1970
        self.month = c.month ?? 1
        self.day = c.day ?? 1
    }

    init(year: Int, month: Int, day: Int) {
        self.year = year
        self.month = month
        self.day = day
    }

    /// Calendar-safe day shift (handles leap years and DST).
    func addingDays(_ n: Int) -> ODDate {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        let noon = cal.date(from: DateComponents(year: year, month: month, day: day, hour: 12)) ?? Date()
        let shifted = cal.date(byAdding: .day, value: n, to: noon) ?? noon
        return ODDate(date: shifted, zone: TimeZone(secondsFromGMT: 0) ?? .current)
    }

    /// Epoch millis of local 00:00 for this date in [zone].
    func startMillis(in zone: TimeZone) -> Int64 {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let d = cal.date(from: DateComponents(year: year, month: month, day: day, hour: 0, minute: 0, second: 0))
            ?? Date(timeIntervalSince1970: 0)
        return Int64(d.timeIntervalSince1970 * 1000)
    }

    var monthFirst: ODDate { ODDate(year: year, month: month, day: 1) }

    func addingMonths(_ n: Int) -> ODDate {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        let noon = cal.date(from: DateComponents(year: year, month: month, day: 1, hour: 12)) ?? Date()
        let shifted = cal.date(byAdding: .month, value: n, to: noon) ?? noon
        return ODDate(date: shifted, zone: TimeZone(secondsFromGMT: 0) ?? .current)
    }

    var daysInMonth: Int {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        let d = cal.date(from: DateComponents(year: year, month: month, day: 1)) ?? Date()
        return cal.range(of: .day, in: .month, for: d)?.count ?? 30
    }

    /// Monday = 1 ... Sunday = 7 (ISO 8601).
    var isoWeekday: Int {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        let d = cal.date(from: DateComponents(year: year, month: month, day: day, hour: 12)) ?? Date()
        let w = cal.component(.weekday, from: d)
        return w == 1 ? 7 : w - 1
    }
}

func daysBetween(_ from: ODDate, _ to: ODDate) -> Int {
    let utc = TimeZone(secondsFromGMT: 0)!
    return Int((to.startMillis(in: utc) - from.startMillis(in: utc)) / 86_400_000)
}

// MARK: - Domain models (aligned with Android domain/Models.kt)

struct EventType: Equatable, Identifiable {
    let id: String
    var name: String
    var colorArgb: UInt64
    var iconKey: String
    var sortOrder: Int
    var builtin: Bool
    var groupId: String = "other"
    var hidden: Bool = false
}

struct EventSnapshot: Equatable {
    let id: String
    let name: String
    let colorArgb: UInt64
    let iconKey: String

    var asEventType: EventType {
        EventType(id: id, name: name, colorArgb: colorArgb, iconKey: iconKey,
                  sortOrder: 0, builtin: false)
    }
}

struct TimeSegment: Equatable, Identifiable {
    let id: String
    var startMillis: Int64
    /// nil only for the single live tail clip.
    var endMillis: Int64?
    var eventId: String?
    var note: String
    var createdAt: Int64
    var updatedAt: Int64
    var eventSnapshot: EventSnapshot?

    var isLive: Bool { endMillis == nil }

    func endOr(_ nowMillis: Int64) -> Int64 { endMillis ?? nowMillis }

    /// Live category table first; snapshot only as fallback when the category was deleted.
    func displayEvent(_ fallback: [String: EventType]) -> EventType? {
        if let eid = eventId, let hit = fallback[eid] { return hit }
        return eventSnapshot?.asEventType
    }
}

struct DayClip: Equatable, Identifiable {
    var id: String { segment.id }
    let segment: TimeSegment
    let visibleStart: Int64
    let visibleEnd: Int64
    let isLive: Bool
    let clippedStart: Bool
    let clippedEnd: Bool
}

struct BoundaryDrag: Equatable {
    let segmentId: String
    let moveStart: Bool
    var boundaryAt: Int64
    var committed: Bool = false
}

struct TimelineData: Equatable {
    var segments: [TimeSegment] = []
    var events: [EventType] = DEFAULT_EVENTS
}

struct ClipSaveEntry: Equatable {
    var startMillis: Int64
    var endMillis: Int64
    var eventId: String?
    var note: String
}

struct ClipSaveRequest: Equatable {
    var eventId: String? = nil
    var note: String = ""
    var trimStart: Int64? = nil
    var trimEnd: Int64? = nil
    var splitAt: Int64? = nil
    var entries: [ClipSaveEntry]? = nil
}

/// Storage boundary shared by the SQLite store (iOS) and the Android Room repository.
@MainActor
protocol TimelineStore: AnyObject {
    var timeline: TimelineData { get }
    func observeTimeline(_ onChange: @escaping (TimelineData) -> Void) -> () -> Void

    @discardableResult
    func ensureInitialized(nowMillis: Int64, zone: TimeZone) -> String?

    @discardableResult
    func confirmCut(liveId: String, newLiveId: String, cutAt: Int64,
                    eventId: String?, note: String, nowMillis: Int64) -> Bool

    @discardableResult
    func splitSegment(segmentId: String, at: Int64, newId: String, nowMillis: Int64) -> Bool

    func editSegment(segmentId: String, eventId: String?, note: String,
                     newStart: Int64, newEnd: Int64?, nowMillis: Int64, zone: TimeZone) -> String?

    func editClipRange(segmentId: String, eventId: String?, note: String,
                       newStart: Int64, newEnd: Int64?, nowMillis: Int64) -> String?

    func replaceSegmentsInRange(segmentId: String, newStart: Int64, newEnd: Int64,
                                entries: [ClipSaveEntry], nowMillis: Int64) -> String?

    func trimSegment(segmentId: String, newStart: Int64?, newEnd: Int64?, nowMillis: Int64) -> String?

    @discardableResult
    func clearSegments(ids: [String], nowMillis: Int64) -> Int

    @discardableResult
    func deleteSegments(ids: [String]) -> Int

    @discardableResult
    func mergeSegments(ids: [String], sourceId: String?, nowMillis: Int64) -> Bool

    func insertDaySegment(startMillis: Int64, endMillis: Int64,
                          eventId: String?, note: String, nowMillis: Int64) -> String?

    func createClip(startMillis: Int64, endMillis: Int64,
                    eventId: String?, note: String, nowMillis: Int64) -> String?

    func createClips(entries: [ClipSaveEntry], nowMillis: Int64) -> String?

    func upsertEventType(event: EventType) -> String?

    @discardableResult
    func hideEventType(id: String) -> Bool

    @discardableResult
    func resetDefaultEventColors() -> Int
}
