import Foundation
import SQLite3

// MARK: - Lightweight SQLite3 bridge (zero third-party dependencies)

private let SQLITE_TRANSIENT = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

private enum SQLiteValue {
    case int(Int64)
    case text(String)
    case null

    var intValue: Int64 {
        if case .int(let v) = self { return v }
        if case .text(let s) = self { return Int64(s) ?? 0 }
        return 0
    }
    var stringValue: String {
        switch self {
        case .int(let v): return String(v)
        case .text(let s): return s
        case .null: return ""
        }
    }
    var optionalInt: Int64? {
        if case .int(let v) = self { return v }
        if case .text(let s) = self { return Int64(s) }
        return nil
    }
    var optionalString: String? {
        if case .text(let s) = self { return s }
        if case .int(let v) = self { return String(v) }
        return nil
    }
}

private struct SQLiteRow {
    let columns: [String: SQLiteValue]
    func int(_ key: String) -> Int64 { columns[key]?.intValue ?? 0 }
    func string(_ key: String) -> String { columns[key]?.stringValue ?? "" }
    func optionalInt(_ key: String) -> Int64? { columns[key]?.optionalInt }
    func optionalString(_ key: String) -> String? { columns[key]?.optionalString }
}

private final class SQLiteDB {
    let handle: OpaquePointer
    init(path: String) throws {
        var db: OpaquePointer?
        let rc = sqlite3_open(path, &db)
        if rc != SQLITE_OK {
            let msg = db.map { String(cString: sqlite3_errmsg($0)) } ?? "unknown error"
            if let db = db { sqlite3_close(db) }
            throw NSError(domain: "OneDaySQLite", code: Int(rc), userInfo: [NSLocalizedDescriptionKey: msg])
        }
        guard let opened = db else {
            throw NSError(domain: "OneDaySQLite", code: -1, userInfo: [NSLocalizedDescriptionKey: "open failed"])
        }
        self.handle = opened
        _ = exec("PRAGMA journal_mode = WAL;")
        _ = exec("PRAGMA foreign_keys = OFF;")
    }

    deinit { sqlite3_close(handle) }

    /// Executes a SQL string that may contain multiple statements (sqlite3_prepare_v2
    /// compiles only the first statement and returns the tail pointer).
    func exec(_ sql: String, _ bindings: [SQLiteValue] = []) -> Bool {
        let utf8 = sql as NSString
        var cursor = utf8.utf8String
        var isFirstStatement = true
        while let start = cursor, start.pointee != 0 {
            var stmt: OpaquePointer?
            var tail: UnsafePointer<CChar>? = nil
            let rc = sqlite3_prepare_v2(handle, start, -1, &stmt, &tail)
            guard rc == SQLITE_OK else {
                NSLog("OneDay SQLite prepare error: %@ | %@", sql, String(cString: sqlite3_errmsg(handle)))
                return false
            }
            if let s = stmt {
                if isFirstStatement { bind(s, bindings) }
                let stepRc = sqlite3_step(s)
                sqlite3_finalize(s)
                if stepRc != SQLITE_DONE && stepRc != SQLITE_ROW {
                    NSLog("OneDay SQLite step error: %@ | %@", sql, String(cString: sqlite3_errmsg(handle)))
                    return false
                }
                isFirstStatement = false
            }
            guard let next = tail, next != start, next.pointee != 0 else { break }
            cursor = next
        }
        return true
    }

    func query(_ sql: String, _ bindings: [SQLiteValue] = []) -> [SQLiteRow] {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(handle, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else {
            NSLog("OneDay SQLite prepare error: %@ | %@", sql, String(cString: sqlite3_errmsg(handle)))
            return []
        }
        defer { sqlite3_finalize(s) }
        bind(s, bindings)
        let count = Int(sqlite3_column_count(s))
        var names: [String] = []
        for i in 0..<count { names.append(String(cString: sqlite3_column_name(s, Int32(i))!)) }
        var rows: [SQLiteRow] = []
        while sqlite3_step(s) == SQLITE_ROW {
            var cols: [String: SQLiteValue] = [:]
            for i in 0..<count {
                let type = sqlite3_column_type(s, Int32(i))
                switch type {
                case SQLITE_INTEGER:
                    cols[names[i]] = .int(sqlite3_column_int64(s, Int32(i)))
                case SQLITE_TEXT:
                    let ptr = sqlite3_column_text(s, Int32(i))
                    let len = Int(sqlite3_column_bytes(s, Int32(i)))
                    let text = ptr.map { String(decoding: UnsafeBufferPointer(start: $0, count: len), as: UTF8.self) } ?? ""
                    cols[names[i]] = .text(text)
                default:
                    cols[names[i]] = .null
                }
            }
            rows.append(SQLiteRow(columns: cols))
        }
        return rows
    }

    private func bind(_ stmt: OpaquePointer, _ values: [SQLiteValue]) {
        for (i, v) in values.enumerated() {
            let idx = Int32(i + 1)
            switch v {
            case .int(let n): sqlite3_bind_int64(stmt, idx, n)
            case .text(let s): sqlite3_bind_text(stmt, idx, (s as NSString).utf8String, -1, SQLITE_TRANSIENT)
            case .null: sqlite3_bind_null(stmt, idx)
            }
        }
    }

    /// Runs [body] in an IMMEDIATE transaction. body returns true to commit, false to roll back.
    @discardableResult
    func transaction(_ body: () -> Bool) -> Bool {
        guard exec("BEGIN IMMEDIATE;") else { return false }
        if !body() {
            _ = exec("ROLLBACK;")
            return false
        }
        if !exec("COMMIT;") {
            _ = exec("ROLLBACK;")
            return false
        }
        return true
    }
}

// MARK: - Entities

private struct SegmentEntity {
    var id: String
    var startMillis: Int64
    var endMillis: Int64?
    var eventId: String?
    var categoryName: String = ""
    var categoryColorArgb: UInt64 = 0
    var categoryIconKey: String = ""
    var note: String
    var createdAt: Int64
    var updatedAt: Int64

    init(id: String, startMillis: Int64, endMillis: Int64?, eventId: String?,
         categoryName: String = "", categoryColorArgb: UInt64 = 0,
         categoryIconKey: String = "", note: String, createdAt: Int64, updatedAt: Int64) {
        self.id = id
        self.startMillis = startMillis
        self.endMillis = endMillis
        self.eventId = eventId
        self.categoryName = categoryName
        self.categoryColorArgb = categoryColorArgb
        self.categoryIconKey = categoryIconKey
        self.note = note
        self.createdAt = createdAt
        self.updatedAt = updatedAt
    }

    init(row: SQLiteRow) {
        id = row.string("id")
        startMillis = row.int("startMillis")
        endMillis = row.optionalInt("endMillis")
        eventId = row.optionalString("eventId")
        categoryName = row.string("categoryName")
        categoryColorArgb = UInt64(bitPattern: row.int("categoryColorArgb"))
        categoryIconKey = row.string("categoryIconKey")
        note = row.string("note")
        createdAt = row.int("createdAt")
        updatedAt = row.int("updatedAt")
    }

    var bindings: [SQLiteValue] {
        [.text(id), .int(startMillis), endMillis.map { .int($0) } ?? .null,
         eventId.map { .text($0) } ?? .null, .text(categoryName),
         .int(Int64(bitPattern: categoryColorArgb)), .text(categoryIconKey),
         .text(note), .int(createdAt), .int(updatedAt)]
    }

    var domain: TimeSegment {
        TimeSegment(id: id, startMillis: startMillis, endMillis: endMillis, eventId: eventId,
                    note: note, createdAt: createdAt, updatedAt: updatedAt,
                    eventSnapshot: categoryName.isEmpty ? nil :
                        EventSnapshot(id: eventId ?? "", name: categoryName,
                                      colorArgb: categoryColorArgb, iconKey: categoryIconKey))
    }

    func endOr(_ nowMillis: Int64) -> Int64 { endMillis ?? nowMillis }
}

private struct EventTypeEntity {
    var id: String
    var name: String
    var colorArgb: UInt64
    var iconKey: String
    var sortOrder: Int
    var builtin: Bool
    var groupId: String
    var tagsCsv: String
    var hidden: Bool

    init(id: String, name: String, colorArgb: UInt64, iconKey: String,
         sortOrder: Int, builtin: Bool, groupId: String, tagsCsv: String, hidden: Bool) {
        self.id = id
        self.name = name
        self.colorArgb = colorArgb
        self.iconKey = iconKey
        self.sortOrder = sortOrder
        self.builtin = builtin
        self.groupId = groupId
        self.tagsCsv = tagsCsv
        self.hidden = hidden
    }

    init(row: SQLiteRow) {
        id = row.string("id")
        name = row.string("name")
        colorArgb = UInt64(bitPattern: row.int("colorArgb"))
        iconKey = row.string("iconKey")
        sortOrder = Int(row.int("sortOrder"))
        builtin = row.int("builtin") != 0
        groupId = row.string("groupId").isEmpty ? "other" : row.string("groupId")
        tagsCsv = row.string("tagsCsv")
        hidden = row.int("hidden") != 0
    }

    var domain: EventType {
        EventType(id: id, name: name, colorArgb: colorArgb, iconKey: iconKey,
                  sortOrder: sortOrder, builtin: builtin, groupId: groupId, hidden: hidden)
    }

    var bindings: [SQLiteValue] {
        [.text(id), .text(name), .int(Int64(bitPattern: colorArgb)), .text(iconKey),
         .int(Int64(sortOrder)), builtin ? .int(1) : .int(0), .text(groupId),
         .text(tagsCsv), hidden ? .int(1) : .int(0)]
    }
}

// MARK: - SQLiteStore (v20 schema, Android Room compatible)

@MainActor
final class SQLiteStore: TimelineStore {
    private let db: SQLiteDB
    private(set) var timeline = TimelineData()
    private var observers: [Int: (TimelineData) -> Void] = [:]
    private var nextObserverId = 0

    private let KEY_FAMILY_COLORS_V1 = "family_colors_v1"
    private let KEY_LIVE_FUTURE_FIX_V1 = "live_future_fix_v1"

    init() {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        let path = dir.appendingPathComponent("oneday.sqlite").path
        do {
            db = try SQLiteDB(path: path)
            createSchemaIfNeeded()
            reload()
        } catch {
            fatalError("OneDay SQLite initialization failed: \(error.localizedDescription)")
        }
    }

    private func createSchemaIfNeeded() {
        // Executed one statement at a time: sqlite3_prepare_v2 only compiles the first
        // statement in a batch, so multi-statement strings silently skipped event_types.
        let statements = [
            """
            CREATE TABLE IF NOT EXISTS segments (
                id TEXT PRIMARY KEY NOT NULL,
                startMillis INTEGER NOT NULL,
                endMillis INTEGER,
                eventId TEXT,
                categoryName TEXT NOT NULL DEFAULT '',
                categoryColorArgb INTEGER NOT NULL DEFAULT 0,
                categoryIconKey TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_segments_start ON segments(startMillis)",
            """
            CREATE TABLE IF NOT EXISTS event_types (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                colorArgb INTEGER NOT NULL,
                iconKey TEXT NOT NULL,
                sortOrder INTEGER NOT NULL,
                builtin INTEGER NOT NULL,
                groupId TEXT NOT NULL DEFAULT 'other',
                tagsCsv TEXT NOT NULL DEFAULT '',
                hidden INTEGER NOT NULL DEFAULT 0
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS app_settings (
                key TEXT PRIMARY KEY NOT NULL,
                value TEXT NOT NULL
            )
            """,
        ]
        for sql in statements where !db.exec(sql) {
            NSLog("OneDay SQLite schema statement failed: %@", sql)
        }
        let ver = db.query("PRAGMA user_version;").first?.int("user_version") ?? 0
        if ver < 20 { _ = db.exec("PRAGMA user_version = 20;") }
    }

    func observeTimeline(_ onChange: @escaping (TimelineData) -> Void) -> () -> Void {
        nextObserverId += 1
        let id = nextObserverId
        observers[id] = onChange
        onChange(timeline)
        return { [weak self] in self?.observers.removeValue(forKey: id) }
    }

    private func publish() {
        reload()
        for listener in observers.values { listener(timeline) }
    }

    private func reload() {
        let events = allEventTypes().map { $0.domain }
        let eventsById = Dictionary(uniqueKeysWithValues: events.map { ($0.id, $0) })
        let segments = allSegments().map { entity -> TimeSegment in
            var domain = entity.domain
            if let eid = domain.eventId, let live = eventsById[eid] {
                domain.eventSnapshot = EventSnapshot(id: live.id, name: live.name,
                                                     colorArgb: live.colorArgb, iconKey: live.iconKey)
            }
            return domain
        }
        timeline = TimelineData(segments: segments, events: events)
    }

    // MARK: Low-level queries

    private func allSegments() -> [SegmentEntity] {
        db.query("SELECT * FROM segments ORDER BY startMillis ASC").map(SegmentEntity.init(row:))
    }
    private func getSegment(_ id: String) -> SegmentEntity? {
        db.query("SELECT * FROM segments WHERE id = ? LIMIT 1", [.text(id)]).first.map(SegmentEntity.init(row:))
    }
    private func getLiveSegment() -> SegmentEntity? {
        db.query("SELECT * FROM segments WHERE endMillis IS NULL ORDER BY startMillis ASC LIMIT 1")
            .first.map(SegmentEntity.init(row:))
    }
    private func allEventTypes() -> [EventTypeEntity] {
        db.query("SELECT * FROM event_types ORDER BY sortOrder ASC, id ASC").map(EventTypeEntity.init(row:))
    }
    private func getEventType(_ id: String) -> EventTypeEntity? {
        db.query("SELECT * FROM event_types WHERE id = ? LIMIT 1", [.text(id)]).first.map(EventTypeEntity.init(row:))
    }
    private func getSetting(_ key: String) -> String? {
        db.query("SELECT value FROM app_settings WHERE key = ? LIMIT 1", [.text(key)]).first?.string("value")
    }
    private func putSetting(_ key: String, _ value: String) {
        _ = db.exec("INSERT OR REPLACE INTO app_settings (key, value) VALUES (?, ?)", [.text(key), .text(value)])
    }

    private func insertSegment(_ e: SegmentEntity) -> Bool {
        db.exec("""
        INSERT INTO segments (id, startMillis, endMillis, eventId, categoryName, categoryColorArgb, categoryIconKey, note, createdAt, updatedAt)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, e.bindings)
    }
    private func upsertSegment(_ e: SegmentEntity) -> Bool {
        db.exec("""
        INSERT OR REPLACE INTO segments (id, startMillis, endMillis, eventId, categoryName, categoryColorArgb, categoryIconKey, note, createdAt, updatedAt)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, e.bindings)
    }
    private func updateSegment(_ e: SegmentEntity) -> Bool {
        db.exec("""
        UPDATE segments SET startMillis = ?, endMillis = ?, eventId = ?, categoryName = ?,
        categoryColorArgb = ?, categoryIconKey = ?, note = ?, createdAt = ?, updatedAt = ? WHERE id = ?
        """, Array(e.bindings.dropFirst()) + [.text(e.id)])
    }
    private func deleteSegment(_ id: String) -> Bool {
        db.exec("DELETE FROM segments WHERE id = ?", [.text(id)])
    }
    private func insertEventType(_ e: EventTypeEntity) -> Bool {
        db.exec("""
        INSERT OR REPLACE INTO event_types (id, name, colorArgb, iconKey, sortOrder, builtin, groupId, tagsCsv, hidden)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, e.bindings)
    }
    private func updateEventType(_ e: EventTypeEntity) -> Bool {
        db.exec("""
        UPDATE event_types SET name = ?, colorArgb = ?, iconKey = ?, sortOrder = ?, builtin = ?,
        groupId = ?, tagsCsv = ?, hidden = ? WHERE id = ?
        """, Array(e.bindings.dropFirst()) + [.text(e.id)])
    }

    private func withCategory(_ e: SegmentEntity, eventId: String?) -> SegmentEntity {
        var out = e
        if let snap = eventId.flatMap({ getEventType($0) }) {
            out.eventId = snap.id
            out.categoryName = snap.name
            out.categoryColorArgb = snap.colorArgb
            out.categoryIconKey = snap.iconKey
        } else {
            out.eventId = nil
            out.categoryName = ""
            out.categoryColorArgb = 0
            out.categoryIconKey = ""
        }
        return out
    }

    private func makeSegment(id: String, start: Int64, end: Int64?, eventId: String?,
                             note: String, now: Int64) -> SegmentEntity {
        SegmentEntity(id: id, startMillis: start, endMillis: end, eventId: nil,
                      note: note.trimmingCharacters(in: .whitespacesAndNewlines),
                      createdAt: now, updatedAt: now)
    }

    // MARK: TimelineStore

    @discardableResult
    func ensureInitialized(nowMillis: Int64, zone: TimeZone) -> String? {
        let ok = db.transaction {
            let existingIds = Set(self.allEventTypes().map { $0.id })
            for def in DEFAULT_EVENTS where !existingIds.contains(def.id) {
                _ = self.insertEventType(EventTypeEntity(
                    id: def.id, name: def.name, colorArgb: def.colorArgb, iconKey: def.iconKey,
                    sortOrder: def.sortOrder, builtin: def.builtin, groupId: def.groupId,
                    tagsCsv: "", hidden: def.hidden))
            }
            if self.getSetting(self.KEY_FAMILY_COLORS_V1) == nil {
                let defaults = Dictionary(uniqueKeysWithValues: DEFAULT_EVENTS.map { ($0.id, $0) })
                var counters: [String: Int] = [:]
                for entity in self.allEventTypes() {
                    if entity.id == PENDING_EVENT_ID { continue }
                    let familyId = defaults[entity.id]?.groupId ?? "other"
                    let index = counters[familyId] ?? 0
                    counters[familyId] = index + 1
                    let color = familyColor(familyId, index: index)
                    if entity.groupId != familyId || entity.colorArgb != color {
                        var updated = entity
                        updated.groupId = familyId
                        updated.colorArgb = color
                        _ = self.updateEventType(updated)
                    }
                }
                self.putSetting(self.KEY_FAMILY_COLORS_V1, "1")
            }
            // Installs created before the schema fix had no event_types table, so their
            // auto-generated mock segments carry no category (their notes are non-empty,
            // so filtering on note = '' never matched and left every chip pale purple).
            // Rebuild only category-less mock rows; anything the user actually edited or
            // created stays untouched, and rebuilds never overlap kept segments.
            let brokenMock = self.db.query(
                "SELECT id FROM segments WHERE id LIKE 'mock-%' AND eventId IS NULL AND categoryName = ''"
            )
            if !brokenMock.isEmpty {
                let editedMockIds = Set(self.db.query(
                    "SELECT id FROM segments WHERE id LIKE 'mock-%' AND (eventId IS NOT NULL OR categoryName != '')"
                ).compactMap { $0.optionalString("id") })
                _ = self.db.exec("DELETE FROM segments WHERE id LIKE 'mock-%' AND eventId IS NULL AND categoryName = ''")
                let kept = self.allSegments()
                for segment in buildMockWeek(nowMillis: nowMillis, zone: zone) where !editedMockIds.contains(segment.id) {
                    let overlaps = kept.contains { other in
                        segment.startMillis < other.endOr(nowMillis) &&
                        segment.endOr(nowMillis) > other.startMillis
                    }
                    if overlaps { continue }
                    _ = self.upsertSegment(self.withCategory(
                        self.makeSegment(id: segment.id, start: segment.startMillis, end: segment.endMillis,
                                         eventId: segment.eventId, note: segment.note, now: nowMillis),
                        eventId: segment.eventId))
                }
            } else if self.allSegments().isEmpty {
                for segment in buildMockWeek(nowMillis: nowMillis, zone: zone) {
                    _ = self.insertSegment(self.withCategory(
                        self.makeSegment(id: segment.id, start: segment.startMillis, end: segment.endMillis,
                                         eventId: segment.eventId, note: segment.note, now: nowMillis),
                        eventId: segment.eventId))
                }
            }
            if self.getSetting(self.KEY_LIVE_FUTURE_FIX_V1) == nil {
                if let live = self.getLiveSegment(), live.startMillis > nowMillis {
                    var updated = live
                    updated.startMillis = nowMillis
                    updated.updatedAt = nowMillis
                    _ = self.updateSegment(updated)
                }
                self.putSetting(self.KEY_LIVE_FUTURE_FIX_V1, "1")
            }
            return true
        }
        publish()
        return ok ? nil : "初始化失败"
    }

    @discardableResult
    func confirmCut(liveId: String, newLiveId: String, cutAt: Int64,
                    eventId: String?, note: String, nowMillis: Int64) -> Bool {
        let ok = db.transaction {
            guard let live = self.getSegment(liveId), live.endMillis == nil else { return false }
            if cutAt <= live.startMillis || cutAt > nowMillis { return false }
            var closed = self.withCategory(live, eventId: eventId)
            closed.endMillis = cutAt
            closed.note = note.trimmingCharacters(in: .whitespacesAndNewlines)
            closed.updatedAt = nowMillis
            guard self.updateSegment(closed) else { return false }
            return self.insertSegment(self.makeSegment(id: newLiveId, start: cutAt, end: nil,
                                                       eventId: nil, note: "", now: nowMillis))
        }
        if ok { publish() }
        return ok
    }

    @discardableResult
    func splitSegment(segmentId: String, at: Int64, newId: String, nowMillis: Int64) -> Bool {
        let ok = db.transaction {
            guard let seg = self.getSegment(segmentId), let end = seg.endMillis else { return false }
            if at <= seg.startMillis || at >= end { return false }
            var first = seg; first.endMillis = at; first.updatedAt = nowMillis
            guard self.updateSegment(first) else { return false }
            var second = seg
            second.id = newId; second.startMillis = at
            second.createdAt = nowMillis; second.updatedAt = nowMillis
            return self.insertSegment(second)
        }
        if ok { publish() }
        return ok
    }

    func replaceSegmentsInRange(segmentId: String, newStart: Int64, newEnd: Int64,
                                entries: [ClipSaveEntry], nowMillis: Int64) -> String? {
        var error: String? = nil
        let ok = db.transaction {
            let all = self.allSegments()
            let index = all.firstIndex { $0.id == segmentId }
            let original = index.map { all[$0] }
            let liveOriginal = original?.endMillis == nil
            if entries.isEmpty || newEnd <= newStart { error = "时间段太短"; return false }
            if entries.first!.startMillis != newStart || entries.last!.endMillis != newEnd {
                error = "分段未覆盖完整区间"; return false
            }
            if liveOriginal && newEnd > nowMillis { error = "持续中的时间段不能延伸到未来"; return false }
            for (i, entry) in entries.enumerated() {
                if let err = validateRecordedContent(entry.eventId, entry.note) { error = err; return false }
                if entry.endMillis - entry.startMillis < MIN_SEGMENT_DURATION_MS { error = "每段不能为空"; return false }
                if i > 0 && entry.startMillis != entries[i - 1].endMillis { error = "分段之间有空隙"; return false }
            }
            let prev = (index != nil && index! > 0) ? all[index! - 1] : nil
            let next = index.map { $0 + 1 < all.count ? all[$0 + 1] : nil } ?? nil
            if let prev = prev, newStart - prev.startMillis < MIN_SEGMENT_DURATION_MS { error = "与上一个时间段重叠"; return false }
            if let next = next, next.endOr(nowMillis) - newEnd < MIN_SEGMENT_DURATION_MS { error = "与下一个时间段重叠"; return false }
            if original == nil && all.contains(where: { newStart < $0.endOr(nowMillis) && newEnd > $0.startMillis }) {
                error = "该时间段已有记录，请刷新后再试"; return false
            }
            if let original = original {
                if let prev = prev, prev.endOr(nowMillis) != newStart {
                    var p = prev; p.endMillis = newStart; p.updatedAt = nowMillis
                    _ = self.updateSegment(p)
                }
                if let next = next, next.startMillis != newEnd {
                    var n = next; n.startMillis = newEnd; n.updatedAt = nowMillis
                    _ = self.updateSegment(n)
                }
                let first = entries[0]
                var updated = original
                updated.startMillis = first.startMillis
                updated.endMillis = first.endMillis
                updated.note = first.note.trimmingCharacters(in: .whitespacesAndNewlines)
                updated.updatedAt = nowMillis
                _ = self.updateSegment(self.withCategory(updated, eventId: first.eventId))
                for entry in entries.dropFirst() {
                    _ = self.insertSegment(self.withCategory(
                        self.makeSegment(id: UUID().uuidString, start: entry.startMillis, end: entry.endMillis,
                                         eventId: entry.eventId, note: entry.note, now: nowMillis),
                        eventId: entry.eventId))
                }
                if liveOriginal {
                    _ = self.insertSegment(self.makeSegment(id: "live-\(UUID().uuidString)",
                                                            start: newEnd, end: nil, eventId: nil, note: "", now: nowMillis))
                }
            } else {
                for entry in entries {
                    _ = self.insertSegment(self.withCategory(
                        self.makeSegment(id: "dayfill-\(entry.startMillis)-\(entry.endMillis)",
                                         start: entry.startMillis, end: entry.endMillis,
                                         eventId: entry.eventId, note: entry.note, now: nowMillis),
                        eventId: entry.eventId))
                }
            }
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }

    func editClipRange(segmentId: String, eventId: String?, note: String,
                       newStart: Int64, newEnd: Int64?, nowMillis: Int64) -> String? {
        let cleanNote = note.trimmingCharacters(in: .whitespacesAndNewlines)
        var error: String? = nil
        let ok = db.transaction {
            if let err = validateRecordedContent(eventId, cleanNote) { error = err; return false }
            guard let original = self.getSegment(segmentId) else { error = "时间段不存在"; return false }
            let live = original.endMillis == nil
            let originalEnd = original.endOr(nowMillis)
            if newStart < original.startMillis { error = "开始时间不能早于原记录"; return false }
            if live {
                if newEnd == nil {
                    if originalEnd - newStart < MIN_SEGMENT_DURATION_MS { error = "每个时间段不能为空"; return false }
                    var updated = original
                    updated.startMillis = newStart; updated.note = cleanNote; updated.updatedAt = nowMillis
                    return self.updateSegment(self.withCategory(updated, eventId: eventId))
                }
                if newEnd! > nowMillis { error = "持续中的时间段不能延伸到未来"; return false }
                if newEnd! > originalEnd { error = "结束时间不能晚于原记录"; return false }
                if newEnd! - newStart < MIN_SEGMENT_DURATION_MS { error = "每个时间段不能为空"; return false }
                var updated = original
                updated.startMillis = newStart; updated.endMillis = newEnd
                updated.note = cleanNote; updated.updatedAt = nowMillis
                guard self.updateSegment(self.withCategory(updated, eventId: eventId)) else { error = "保存失败"; return false }
                _ = self.insertSegment(self.makeSegment(id: "live-\(UUID().uuidString)",
                                                        start: nowMillis, end: nil, eventId: nil, note: "", now: nowMillis))
                return true
            }
            guard let targetEnd = newEnd else { error = "请选择结束时间"; return false }
            if targetEnd > originalEnd { error = "结束时间不能晚于原记录"; return false }
            if targetEnd - newStart < MIN_SEGMENT_DURATION_MS { error = "每个时间段不能为空"; return false }
            var updated = original
            updated.startMillis = newStart; updated.endMillis = targetEnd
            updated.note = cleanNote; updated.updatedAt = nowMillis
            guard self.updateSegment(self.withCategory(updated, eventId: eventId)) else { error = "保存失败"; return false }
            self.insertPendingEditFringe(original.startMillis, newStart, nowMillis: nowMillis)
            self.insertPendingEditFringe(targetEnd, originalEnd, nowMillis: nowMillis)
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }

    private func insertPendingEditFringe(_ start: Int64, _ end: Int64, nowMillis: Int64) {
        if end - start < MIN_SEGMENT_DURATION_MS { return }
        if allSegments().contains(where: { start < $0.endOr(nowMillis) && end > $0.startMillis }) { return }
        _ = insertSegment(makeSegment(id: nextPendingEditId(start, end), start: start, end: end,
                                      eventId: nil, note: "", now: nowMillis))
    }

    func trimSegment(segmentId: String, newStart: Int64?, newEnd: Int64?, nowMillis: Int64) -> String? {
        var error: String? = nil
        let ok = db.transaction {
            let segments = self.allSegments()
            guard let cur = segments.first(where: { $0.id == segmentId }) else { error = "时间段不存在"; return false }
            let domain = segments.map { $0.domain }
            var updated = cur
            if let ns = newStart {
                updated.startMillis = clampBoundary(domain, segmentId: segmentId, moveStart: true,
                                                    requested: ns, nowMillis: nowMillis)
            }
            if let ne = newEnd, updated.endMillis != nil {
                updated.endMillis = clampBoundary(domain, segmentId: segmentId, moveStart: false,
                                                  requested: ne, nowMillis: nowMillis)
            }
            updated.updatedAt = nowMillis
            guard self.updateSegment(updated) else { error = "保存失败"; return false }
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }

    func editSegment(segmentId: String, eventId: String?, note: String,
                     newStart: Int64, newEnd: Int64?, nowMillis: Int64, zone: TimeZone) -> String? {
        var error: String? = nil
        let ok = db.transaction {
            if let err = validateRecordedContent(eventId, note) { error = err; return false }
            let segments = self.allSegments()
            guard let idx = segments.firstIndex(where: { $0.id == segmentId }) else { error = "时间段不存在"; return false }
            let original = segments[idx]
            let live = original.endMillis == nil
            let timeChanged = newStart != original.startMillis || (!live && newEnd != original.endMillis)
            if timeChanged {
                if let err = validateTimeEdit(segments.map { $0.domain }, segmentId: segmentId,
                                              newStart: newStart, newEnd: live ? nil : newEnd,
                                              nowMillis: nowMillis, zone: zone) {
                    error = err; return false
                }
            }
            var updated = original
            updated.updatedAt = nowMillis
            let (timePrevious, timeNext) = timeNeighbors(segments.map { $0.domain }, segmentId: segmentId)
            if newStart != original.startMillis {
                guard let prevDomain = timePrevious,
                      let prev = segments.first(where: { $0.id == prevDomain.id }) else {
                    error = "这是时间轴起点，开始时间不可修改"; return false
                }
                if prev.endMillis == original.startMillis {
                    var p = prev; p.endMillis = newStart; p.updatedAt = nowMillis
                    guard self.updateSegment(p) else { error = "保存失败"; return false }
                }
                updated.startMillis = newStart
            }
            if !live, let ne = newEnd, ne != original.endMillis {
                guard let nextDomain = timeNext,
                      let next = segments.first(where: { $0.id == nextDomain.id }) else {
                    error = "找不到后一时间段"; return false
                }
                if next.startMillis == original.endMillis {
                    var n = next; n.startMillis = ne; n.updatedAt = nowMillis
                    guard self.updateSegment(n) else { error = "保存失败"; return false }
                }
                updated.endMillis = ne
            }
            updated.note = note.trimmingCharacters(in: .whitespacesAndNewlines)
            guard self.updateSegment(self.withCategory(updated, eventId: eventId)) else { error = "保存失败"; return false }
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }

    @discardableResult
    func mergeSegments(ids: [String], sourceId: String?, nowMillis: Int64) -> Bool {
        let ok = db.transaction {
            let distinctIds = Array(Set(ids))
            if distinctIds.count < 2 { return false }
            let segments = self.allSegments().sorted { $0.startMillis < $1.startMillis }
            struct MergeItem { let id: String; let start: Int64; let end: Int64?; let stored: SegmentEntity? }
            var resolved: [MergeItem] = []
            for id in distinctIds {
                if let stored = segments.first(where: { $0.id == id }) {
                    resolved.append(MergeItem(id: id, start: stored.startMillis, end: stored.endMillis, stored: stored))
                } else if let gap = parseVirtualGap(id) {
                    resolved.append(MergeItem(id: id, start: gap.0, end: gap.1, stored: nil))
                } else { return false }
            }
            resolved.sort { $0.start < $1.start }
            if resolved.contains(where: { $0.end == nil }) { return false }
            let first = resolved[0], lastEnd = resolved[resolved.count - 1].end!
            let covered = segments.filter { $0.startMillis < lastEnd && $0.endOr(nowMillis) > first.start }
            if covered.contains(where: { $0.endMillis == nil }) { return false }

            var mergedCategory: String? = nil
            var mergedNotes: [String] = []
            if let sourceId = sourceId {
                guard let source = resolved.first(where: { $0.id == sourceId }), let stored = source.stored else { return false }
                mergedCategory = stored.eventId
                let n = stored.note.trimmingCharacters(in: .whitespacesAndNewlines)
                if !n.isEmpty { mergedNotes.append(n) }
            } else {
                for item in resolved {
                    guard let stored = item.stored else { continue }
                    if mergedCategory == nil { mergedCategory = stored.eventId }
                    let n = stored.note.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !n.isEmpty && !mergedNotes.contains(n) { mergedNotes.append(n) }
                }
            }
            let survivorId = first.id
            let survivorRow = first.stored ?? self.makeSegment(id: survivorId, start: first.start,
                                                               end: lastEnd, eventId: nil, note: "", now: nowMillis)
            if first.stored == nil { guard self.insertSegment(survivorRow) else { return false } }
            var updated = survivorRow
            updated.startMillis = first.start; updated.endMillis = lastEnd
            updated.note = mergedNotes.joined(separator: "\n"); updated.updatedAt = nowMillis
            guard self.updateSegment(self.withCategory(updated, eventId: mergedCategory)) else { return false }
            for other in covered where other.id != survivorId {
                _ = self.deleteSegment(other.id)
            }
            return true
        }
        if ok { publish() }
        return ok
    }

    private func nextPendingEditId(_ start: Int64, _ end: Int64) -> String {
        var id = pendingEditId(start, end)
        var suffix = 1
        while getSegment(id) != nil {
            id = "\(pendingEditId(start, end))-\(suffix)"
            suffix += 1
        }
        return id
    }

    @discardableResult
    func clearSegments(ids: [String], nowMillis: Int64) -> Int {
        var count = 0
        let ok = db.transaction {
            for id in Set(ids) {
                guard let seg = self.getSegment(id), let end = seg.endMillis else { continue }
                guard self.deleteSegment(id) else { return false }
                let fresh = self.makeSegment(id: self.nextPendingEditId(seg.startMillis, end),
                                             start: seg.startMillis, end: end, eventId: nil,
                                             note: "", now: nowMillis)
                guard self.insertSegment(fresh) else { return false }
                count += 1
            }
            return true
        }
        publish()
        return ok ? count : 0
    }

    @discardableResult
    func deleteSegments(ids: [String]) -> Int {
        var count = 0
        let ok = db.transaction {
            for id in Set(ids) {
                guard let seg = self.getSegment(id), seg.endMillis != nil else { continue }
                guard self.deleteSegment(id) else { return false }
                count += 1
            }
            return true
        }
        publish()
        return ok ? count : 0
    }

    func upsertEventType(event: EventType) -> String? {
        var error: String? = nil
        let ok = db.transaction {
            let name = event.name.trimmingCharacters(in: .whitespacesAndNewlines)
            if name.isEmpty { error = "名称不能为空"; return false }
            let color = event.colorArgb == 0 ? UInt64(0xFF94A3B8) : event.colorArgb
            if let existing = self.getEventType(event.id) {
                var e = existing
                e.name = name; e.colorArgb = color; e.groupId = event.groupId
                e.iconKey = event.iconKey; e.tagsCsv = ""; e.hidden = false
                guard self.updateEventType(e) else { error = "保存失败"; return false }
            } else {
                let sort = event.sortOrder >= 0 ? event.sortOrder : (self.allEventTypes().map { $0.sortOrder }.max() ?? -1) + 1
                let e = EventTypeEntity(id: event.id, name: name, colorArgb: color, iconKey: event.iconKey,
                                        sortOrder: sort, builtin: false, groupId: event.groupId,
                                        tagsCsv: "", hidden: false)
                guard self.insertEventType(e) else { error = "保存失败"; return false }
            }
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }

    func reorderEventTypes(_ orderedIds: [String]) {
        _ = db.transaction {
            for (index, id) in orderedIds.enumerated() {
                guard var e = self.getEventType(id) else { continue }
                if e.sortOrder != index {
                    e.sortOrder = index
                    _ = self.updateEventType(e)
                }
            }
            return true
        }
        publish()
    }

    @discardableResult
    func hideEventType(id: String) -> Bool {
        let ok = db.transaction {
            guard var e = self.getEventType(id) else { return false }
            e.hidden = true
            return self.updateEventType(e)
        }
        if ok { publish() }
        return ok
    }

    @discardableResult
    func resetDefaultEventColors() -> Int {
        var changed = 0
        let ok = db.transaction {
            for def in DEFAULT_EVENTS where def.id != PENDING_EVENT_ID {
                guard var e = self.getEventType(def.id) else { continue }
                if e.colorArgb != def.colorArgb {
                    e.colorArgb = def.colorArgb
                    guard self.updateEventType(e) else { return false }
                    changed += 1
                }
            }
            return true
        }
        publish()
        return ok ? changed : 0
    }

    func insertDaySegment(startMillis: Int64, endMillis: Int64, eventId: String?,
                          note: String, nowMillis: Int64) -> String? {
        var error: String? = nil
        let ok = db.transaction {
            if let err = validateRecordedContent(eventId, note) { error = err; return false }
            if endMillis - startMillis < MIN_SEGMENT_DURATION_MS { error = "时间段太短"; return false }
            if self.allSegments().contains(where: { startMillis < $0.endOr(nowMillis) && endMillis > $0.startMillis }) {
                error = "该时间段已有记录，请刷新后再试"; return false
            }
            let e = self.makeSegment(id: "dayfill-\(startMillis)-\(endMillis)", start: startMillis,
                                     end: endMillis, eventId: eventId, note: note, now: nowMillis)
            guard self.insertSegment(self.withCategory(e, eventId: eventId)) else { error = "保存失败"; return false }
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }

    func createClip(startMillis: Int64, endMillis: Int64, eventId: String?,
                    note: String, nowMillis: Int64) -> String? {
        createClips(entries: [ClipSaveEntry(startMillis: startMillis, endMillis: endMillis,
                                            eventId: eventId, note: note)], nowMillis: nowMillis)
    }

    func createClips(entries: [ClipSaveEntry], nowMillis: Int64) -> String? {
        var error: String? = nil
        let ok = db.transaction {
            if entries.isEmpty { return true }
            let ordered = entries.sorted { $0.startMillis < $1.startMillis }
            for entry in ordered {
                if let err = validateRecordedContent(entry.eventId, entry.note) { error = err; return false }
                if entry.endMillis - entry.startMillis < MIN_SEGMENT_DURATION_MS { error = "时间段不能为空"; return false }
            }
            for i in 1..<ordered.count where ordered[i].startMillis < ordered[i - 1].endMillis {
                error = "时间段之间不能重叠"; return false
            }
            var current = self.allSegments().map { $0.domain }
            for entry in ordered {
                guard let plan = planCreateClip(current, startMillis: entry.startMillis, endMillis: entry.endMillis,
                                                eventId: entry.eventId,
                                                note: entry.note.trimmingCharacters(in: .whitespacesAndNewlines),
                                                nowMillis: nowMillis, newId: "clip-\(UUID().uuidString)",
                                                newLiveId: "live-\(UUID().uuidString)") else {
                    error = "该时间段已有记录，请调整起止时间"; return false
                }
                if let del = plan.liveToDeleteId { guard self.deleteSegment(del) else { error = "保存失败"; return false } }
                if let close = plan.liveToClose, let entity = self.getSegment(close.id) {
                    var u = entity; u.endMillis = close.endMillis; u.updatedAt = nowMillis
                    guard self.updateSegment(u) else { error = "保存失败"; return false }
                }
                let created = self.makeSegment(id: plan.created.id, start: plan.created.startMillis,
                                               end: plan.created.endMillis, eventId: plan.created.eventId,
                                               note: plan.created.note, now: nowMillis)
                guard self.insertSegment(self.withCategory(created, eventId: plan.created.eventId)) else {
                    error = "保存失败"; return false
                }
                if let newLive = plan.newLive {
                    let le = self.makeSegment(id: newLive.id, start: newLive.startMillis, end: nil,
                                              eventId: nil, note: "", now: nowMillis)
                    guard self.insertSegment(le) else { error = "保存失败"; return false }
                }
                current.removeAll { s in plan.liveToDeleteId == s.id }
                if let close = plan.liveToClose, let i = current.firstIndex(where: { $0.id == close.id }) {
                    current[i] = close
                }
                current.append(plan.created)
                if let newLive = plan.newLive { current.append(newLive) }
                current.sort { $0.startMillis < $1.startMillis }
            }
            return true
        }
        if !ok { return error ?? "保存失败" }
        publish()
        return nil
    }
}

