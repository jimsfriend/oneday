import Foundation

struct ExportEntry {
    let startTime: String
    let endTime: String
    let category: EventType?
    let note: String
    let duration: String
    let undefined: Bool
}

struct ExportRow: Equatable {
    let cells: [String]
    let colorArgb: UInt64?
    let muted: Bool

    init(cells: [String], colorArgb: UInt64? = nil, muted: Bool = false) {
        self.cells = cells
        self.colorArgb = colorArgb
        self.muted = muted
    }
}

/// Android ExportOutcome: the generated file plus the exact range/rows shown on the result page.
struct ExportOutcome: Equatable {
    let url: URL
    let rangeLabel: String
    let rows: [ExportRow]
}

struct ExportReport {
    let start: ODDate
    let end: ODDate
    let entries: [ExportEntry]
    let rangeLabel: String
}

/// One stored clip = one exported row; clips crossing midnight stay whole.
func buildExportReport(_ timeline: TimelineData, start: ODDate, end: ODDate,
                       nowMillis: Int64, zone: TimeZone) -> ExportReport {
    let eventsById = Dictionary(uniqueKeysWithValues: timeline.events.map { ($0.id, $0) })
    let rangeStart = dayStartMillis(start, zone)
    let rangeEnd = dayStartMillis(end, zone) + TIMELINE_LENGTH_MS
    var entries: [ExportEntry] = []
    for segment in timeline.segments.sorted(by: { $0.startMillis < $1.startMillis }) {
        let visibleStart = segment.startMillis
        let visibleEnd = segment.endOr(nowMillis)
        if visibleEnd <= rangeStart || visibleStart >= rangeEnd || visibleEnd <= visibleStart { continue }
        let category = segment.displayEvent(eventsById)
        let note = segment.note.trimmingCharacters(in: .whitespacesAndNewlines)
        entries.append(ExportEntry(
            startTime: formatFullHm(visibleStart, zone),
            endTime: formatFullHm(visibleEnd, zone),
            category: category,
            note: note,
            duration: formatDuration(visibleEnd - visibleStart),
            undefined: category == nil && note.isEmpty))
    }
    return ExportReport(
        start: start, end: end, entries: entries,
        rangeLabel: "\(start.year)年\(start.month)月\(start.day)日 – \(end.year)年\(end.month)月\(end.day)日")
}
