import Foundation

let PENDING_EVENT_ID = "pending"

let PENDING_EVENT = EventType(
    id: PENDING_EVENT_ID, name: "待补充", colorArgb: 0xFFCBD5E1,
    iconKey: "assignment", sortOrder: 9, builtin: true, groupId: "other"
)

/// 9 flat peer-level categories (3x3 grid), plus the system-only "待补充" placeholder.
let DEFAULT_EVENTS: [EventType] = [
    EventType(id: "work", name: "工作", colorArgb: 0xFF3B82F6, iconKey: "work", sortOrder: 0, builtin: true, groupId: "work"),
    EventType(id: "study", name: "学习", colorArgb: 0xFF3B82F6, iconKey: "school", sortOrder: 1, builtin: true, groupId: "study"),
    EventType(id: "eat", name: "吃饭", colorArgb: 0xFFF4511E, iconKey: "restaurant", sortOrder: 2, builtin: true, groupId: "meal"),
    EventType(id: "sleep", name: "睡眠", colorArgb: 0xFF4F46E5, iconKey: "bedtime", sortOrder: 3, builtin: true, groupId: "sleep"),
    EventType(id: "commute", name: "通勤", colorArgb: 0xFFA66BFF, iconKey: "bus", sortOrder: 4, builtin: true, groupId: "life"),
    EventType(id: "chores", name: "家务", colorArgb: 0xFFA66BFF, iconKey: "home", sortOrder: 5, builtin: true, groupId: "life"),
    EventType(id: "exercise", name: "运动健康", colorArgb: 0xFF34D399, iconKey: "fitness", sortOrder: 6, builtin: true, groupId: "health"),
    EventType(id: "entertainment", name: "娱乐放松", colorArgb: 0xFFFACC15, iconKey: "movie", sortOrder: 7, builtin: true, groupId: "entertainment"),
    EventType(id: "other", name: "其他", colorArgb: 0xFF94A3B8, iconKey: "label", sortOrder: 8, builtin: true, groupId: "other"),
    PENDING_EVENT,
]

let FAMILY_DEFAULT_COLORS: [String: UInt64] = [
    "work": 0xFF3B82F6, "study": 0xFF3B82F6, "meal": 0xFFF4511E,
    "sleep": 0xFF4F46E5, "life": 0xFFA66BFF, "health": 0xFF34D399,
    "entertainment": 0xFFFACC15, "other": 0xFF94A3B8,
]

func familyColor(_ groupId: String, index: Int) -> UInt64 {
    FAMILY_DEFAULT_COLORS[groupId] ?? FAMILY_DEFAULT_COLORS["other"]!
}

extension Array where Element == EventType {
    var selectableEvents: [EventType] {
        filter { !$0.hidden && $0.id != PENDING_EVENT_ID }.sorted { $0.sortOrder < $1.sortOrder }
    }
    var visibleEvents: [EventType] {
        filter { !$0.hidden }.sorted { $0.sortOrder < $1.sortOrder }
    }
}
