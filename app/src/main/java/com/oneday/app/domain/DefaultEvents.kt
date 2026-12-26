package com.oneday.app.domain

/**
 * Semantic colour families. Each family owns one hue band; every colour in the band is the
 * same shade so tags in the same family share a colour by default, while each tag remains
 * independently editable by the user.
 */
data class EventFamily(
    val id: String,
    val name: String,
    val colors: List<Long>,
)

val EVENT_FAMILIES: List<EventFamily> = listOf(
    EventFamily("entertainment", "娱乐", listOf(0xFFFACC15L, 0xFFFACC15L, 0xFFFACC15L, 0xFFFACC15L, 0xFFFACC15L)),
    EventFamily("romance", "情感", listOf(0xFFFB7185L, 0xFFFB7185L, 0xFFFB7185L, 0xFFFB7185L, 0xFFFB7185L)),
    EventFamily("work", "工作和学习", listOf(0xFF3B82F6L, 0xFF3B82F6L, 0xFF3B82F6L, 0xFF3B82F6L, 0xFF3B82F6L)),
    EventFamily("health", "健康", listOf(0xFF34D399L, 0xFF34D399L, 0xFF34D399L, 0xFF34D399L, 0xFF34D399L)),
    EventFamily("meal", "吃饭", listOf(0xFFF4511EL, 0xFFF4511EL, 0xFFF4511EL, 0xFFF4511EL, 0xFFF4511EL)),
    EventFamily("sleep", "睡眠", listOf(0xFF4F46E5L, 0xFF4F46E5L, 0xFF4F46E5L, 0xFF4F46E5L, 0xFF4F46E5L)),
    EventFamily("life", "生活", listOf(0xFFA66BFFL, 0xFFA66BFFL, 0xFFA66BFFL, 0xFFA66BFFL, 0xFFA66BFFL)),
    EventFamily("study", "学习", listOf(0xFF3B82F6L, 0xFF3B82F6L, 0xFF3B82F6L, 0xFF3B82F6L, 0xFF3B82F6L)),
    EventFamily("other", "其他", listOf(0xFF94A3B8L, 0xFF94A3B8L, 0xFF94A3B8L, 0xFF94A3B8L, 0xFF94A3B8L)),
)

fun familyById(id: String): EventFamily =
    EVENT_FAMILIES.firstOrNull { it.id == id } ?: EVENT_FAMILIES.last()

/** Default colour for [groupId]'s tag at [index] (same hue, same shade inside a family). */
fun familyColor(groupId: String, index: Int): Long {
    val colors = familyById(groupId).colors
    return colors[index.coerceAtLeast(0) % colors.size]
}

/** System-only placeholder: the notification assigns it when restarting the timer. */
const val PENDING_EVENT_ID = "pending"

val PENDING_EVENT = EventType(
    id = PENDING_EVENT_ID,
    name = "待补充",
    colorArgb = 0xFFCBD5E1L,
    iconKey = "assignment",
    sortOrder = 9,
    builtin = true,
    groupId = "other",
)

/**
 * Flat, peer-level default categories (9 items, 3×3 on the picker grid), grouped only by colour —
 * no user-facing group hierarchy. Categories of the same kind share one default colour,
 * and every category's colour is independently editable.
 */
val DEFAULT_EVENTS: List<EventType> = listOf(
    // 蓝色 · 工作
    EventType(
        "work", "工作", 0xFF3B82F6, "work", 0, true, "work",
    ),
    EventType(
        "study", "学习", 0xFF3B82F6, "school", 1, true, "study",
    ),

    // 橙红 · 吃饭
    EventType(
        "eat", "吃饭", 0xFFF4511E, "restaurant", 2, true, "meal",
    ),
    // 暮色靛蓝 · 睡眠（独立色系，与工作/学习区分开）
    EventType(
        "sleep", "睡眠", 0xFF4F46E5, "bedtime", 3, true, "sleep",
    ),
    EventType(
        "commute", "通勤", 0xFFA66BFF, "bus", 4, true, "life",
    ),
    EventType(
        "chores", "家务", 0xFFA66BFF, "home", 5, true, "life",
    ),

    // 绿色 · 运动健康
    EventType(
        "exercise", "运动健康", 0xFF34D399, "fitness", 6, true, "health",
    ),

    // 黄色 · 娱乐放松
    EventType(
        "entertainment", "娱乐放松", 0xFFFACC15, "movie", 7, true, "entertainment",
    ),

    // 灰色 · 兜底
    EventType(
        "other", "其他", 0xFF94A3B8, "label", 8, true, "other",
    ),

    // 系统占位 · 通知栏点击重开计时后自动挂载，不出现在分类管理页或手动选择列表
    PENDING_EVENT,
)

/** Categories offered to the user for selection (excludes hidden and the system placeholder). */
fun List<EventType>.selectableEvents(): List<EventType> =
    filter { !it.hidden && it.id != PENDING_EVENT_ID }

/** Colours used by the default tags, in tag order. */
val DEFAULT_TAG_COLORS: List<Long> = DEFAULT_EVENTS.map { it.colorArgb }

/**
 * v6 → v7: every retired default tag (including aliases hidden in earlier migrations) is
 * redirected to one of the survey-based categories so historical records stay resolvable.
 */
val LEGACY_TO_SURVEY_IDS: List<Pair<String, String>> = listOf(
    "life" to "other",
    "food" to "eat", "getup" to "wash", "wash" to "wash", "cook" to "chores",
    "chores" to "chores", "rest" to "entertainment",
    "study" to "study", "words" to "study", "reading" to "study", "quiz" to "study",
    "work" to "work", "meeting" to "work", "coding" to "work", "overtime" to "work",
    "exercise" to "exercise", "sleep" to "sleep", "medicine" to "medical",
    "entertainment" to "entertainment", "other" to "other",
    // Aliases hidden by earlier migrations — redirect in case any record still points at them.
    "course" to "study", "notes" to "study", "english" to "study", "doc" to "study",
    "proposal" to "work", "email" to "work", "review" to "work", "requirement" to "work",
    "gym" to "exercise", "run" to "exercise", "ball" to "exercise", "walk" to "exercise",
    "yoga" to "exercise", "nap" to "sleep", "bath" to "wash", "tidy" to "chores",
    "travel" to "commute", "commute" to "commute", "chat" to "social", "social" to "social",
    "shopping" to "shopping", "game" to "entertainment", "music" to "entertainment",
    "movie" to "entertainment",
)
