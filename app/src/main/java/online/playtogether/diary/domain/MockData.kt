package online.playtogether.diary.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One mock block: [startMinute]/[endMinute] are relative to the day's 00:00, one category each. */
private data class MockBlock(
    val startMinute: Int,
    val endMinute: Int,
    val eventId: String,
    val note: String,
)

/**
 * A believable day for previews and first launch. Minute offsets are relative to the day's 00:00.
 * The first block starts at -46 (yesterday 23:14) so the day view already demonstrates
 * cross-midnight clipping (only 00:00-07:06 shows today, still as one clip). The last block
 * is the live tail.
 */
private val MOCK_DAY: List<MockBlock> = listOf(
    MockBlock(-46, 426, "sleep", "睡到自然醒，补了会儿觉"),
    MockBlock(426, 466, "exercise", "晨跑 5 公里，回来拉伸"),
    MockBlock(466, 496, "eat", "燕麦拿铁、鸡蛋和香蕉"),
    MockBlock(496, 580, "study", "读《深度工作》两章，做了笔记"),
    MockBlock(580, 730, "work", "梳理 OneDay 时间轴交互稿"),
    MockBlock(730, 770, "eat", "番茄牛腩饭，加了一颗溏心蛋"),
    MockBlock(770, 810, "sleep", "午休 20 分钟"),
    MockBlock(810, 990, "work", "需求评审会，顺手改了两处流程"),
    MockBlock(990, 1020, "entertainment", "下楼买冰美式，晒了会儿太阳"),
    MockBlock(1020, 1110, "work", "专注写代码：自定义时间轴画布"),
    MockBlock(1110, 1150, "exercise", "健身房力量训练"),
    MockBlock(1150, 1185, "eat", "鸡胸肉沙拉"),
    MockBlock(1185, 1300, "entertainment", "看了一集纪录片"),
    MockBlock(1300, 1360, "study", "整理 Kotlin Compose 笔记"),
    MockBlock(1360, 1380, "chores", "泡脚、听播客"),
    MockBlock(1380, 1440, "work", "复盘今天，列明天的三件要事"),
)

/** Extra weekend blocks so recent days are not all identical copies of [MOCK_DAY]. */
private val MOCK_SATURDAY: List<MockBlock> = listOf(
    MockBlock(0, 480, "sleep", "周末补觉"),
    MockBlock(480, 510, "eat", "豆浆油条"),
    MockBlock(510, 560, "chores", "大扫除、洗床单"),
    MockBlock(560, 610, "commute", "坐地铁去图书馆"),
    MockBlock(610, 720, "study", "读完一本短篇集"),
    MockBlock(720, 760, "eat", "牛肉面"),
    MockBlock(760, 900, "entertainment", "看了一场电影"),
    MockBlock(900, 960, "exercise", "游泳 1 公里"),
    MockBlock(960, 1010, "commute", "骑车回家"),
    MockBlock(1010, 1050, "eat", "清炒时蔬配米饭"),
    MockBlock(1050, 1140, "entertainment", "和室友打了两局桌游"),
    MockBlock(1140, 1200, "work", "整理下周待办"),
    MockBlock(1200, 1260, "study", "背 50 个单词"),
    MockBlock(1260, 1320, "entertainment", "刷了会儿纪录片"),
    MockBlock(1320, 1440, "sleep", "关灯睡觉"),
)

private val MOCK_SUNDAY: List<MockBlock> = listOf(
    MockBlock(0, 430, "sleep", "睡到九点"),
    MockBlock(430, 470, "chores", "洗衣服、晒被子"),
    MockBlock(470, 520, "eat", "周末早午餐"),
    MockBlock(520, 600, "commute", "逛菜市场"),
    MockBlock(600, 660, "chores", "准备一周的备菜"),
    MockBlock(660, 720, "eat", "家里做的番茄炒蛋"),
    MockBlock(720, 840, "entertainment", "追了两集剧"),
    MockBlock(840, 900, "exercise", "公园慢跑"),
    MockBlock(900, 960, "study", "规划下个学期"),
    MockBlock(960, 1010, "eat", "沙拉和杂粮饭"),
    MockBlock(1010, 1120, "work", "提前处理一下周报"),
    MockBlock(1120, 1180, "chores", "收拾桌面"),
    MockBlock(1180, 1260, "entertainment", "听播客、泡脚"),
    MockBlock(1260, 1440, "sleep", "早早休息"),
)

/**
 * Builds a gap-free mock partition from yesterday 23:14 up to [nowMillis].
 * Whatever block is in progress at [nowMillis] becomes the single live clip (end == null).
 * Works at any time of day: blocks in the future are omitted and a too-short tail is absorbed.
 */
fun buildMockSegments(nowMillis: Long, zone: ZoneId): List<TimeSegment> {
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val dayStart = dayStartMillis(today, zone)
    val result = ArrayList<TimeSegment>(MOCK_DAY.size)
    var index = 0

    fun add(startMs: Long, endMs: Long?, eventId: String, note: String) {
        index++
        result.add(
            TimeSegment(
                id = "mock-$index",
                startMillis = startMs,
                endMillis = endMs,
                eventId = eventId,
                note = note,
                createdAt = startMs,
                updatedAt = nowMillis,
            )
        )
    }

    for (block in MOCK_DAY) {
        val startMs = dayStart + block.startMinute * MINUTE_MS
        if (startMs >= nowMillis) break
        val plannedEnd = dayStart + block.endMinute * MINUTE_MS
        if (plannedEnd >= nowMillis) {
            // This block reaches "now": it is the live tail if it has at least one minute of content.
            if (nowMillis - startMs >= MIN_SEGMENT_DURATION_MS) {
                add(startMs, null, block.eventId, block.note)
            }
            break
        }
        add(startMs, plannedEnd, block.eventId, block.note)
    }

    // A block just started less than a minute ago: let the previous clip run through to now.
    val last = result.lastOrNull()
    if (last != null && last.endMillis != null) {
        result[result.lastIndex] = last.copy(endMillis = null)
    }
    if (result.isEmpty()) {
        add(minOf(dayStart, nowMillis), null, "other", "")
    }
    return result
}

/**
 * Seeds several weeks of believable history so the seven-lane week view has content the first
 * time it opens. Days are generated oldest-first as one global, gap-free partition:
 *  - every past day starts its sleep clip at 00:00 and ends its last clip at 24:00;
 *  - the day immediately before today ends at 23:14, so today's cross-midnight sleep can begin
 *    there (the same demo as [buildMockSegments]);
 *  - today follows [MOCK_DAY] and keeps exactly one live tail at [nowMillis].
 *
 * [weeks] includes the current week plus that many earlier weeks. Future days stay empty.
 * Days that are not today or yesterday use the weekend schedules on Sat/Sun so the timeline
 * doesn't look cloned, and every clip carries exactly one category ([MockBlock.eventId]).
 */
fun buildMockWeek(
    nowMillis: Long,
    zone: ZoneId,
    weeks: Int = 2,
): List<TimeSegment> {
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val thisMonday = today.with(DayOfWeek.MONDAY)
    val firstDate = thisMonday.minusDays(((weeks - 1).coerceAtLeast(0) * 7).toLong())
    val yesterday = today.minusDays(1)

    val result = ArrayList<TimeSegment>(MOCK_DAY.size * 10)
    var date = firstDate
    while (!date.isAfter(today)) {
        val dayStart = dayStartMillis(date, zone)
        val isToday = date == today
        val isYesterday = date == yesterday
        val prefix = "mock-$date"
        // Past weekends use their own lighter schedule so recent days don't look cloned.
        val blocks = when (date.dayOfWeek) {
            DayOfWeek.SATURDAY -> if (isToday) MOCK_DAY else MOCK_SATURDAY
            DayOfWeek.SUNDAY -> if (isToday) MOCK_DAY else MOCK_SUNDAY
            else -> MOCK_DAY
        }

        for ((blockIndex, block) in blocks.withIndex()) {
            val startMinute = if (isToday) block.startMinute else if (blockIndex == 0) 0 else block.startMinute
            val startMs = dayStart + startMinute * MINUTE_MS
            if (isToday && startMs >= nowMillis) break

            // Past days close every clip. The day before today yields at 23:14 so today's
            // cross-midnight sleep starts exactly where that day's last clip ends.
            val plannedEndMinute = if (!isToday && blockIndex == blocks.lastIndex) {
                if (isYesterday) 23 * 60 + 14 else DAY_MINUTES
            } else {
                block.endMinute
            }
            val plannedEnd = dayStart + plannedEndMinute * MINUTE_MS

            val endMillis: Long? = when {
                isToday && plannedEnd >= nowMillis -> {
                    if (nowMillis - startMs < MIN_SEGMENT_DURATION_MS) null else {
                        result.add(mockSegment(prefix, blockIndex + 1, startMs, null, block, nowMillis))
                        break
                    }
                }
                else -> plannedEnd
            }
            result.add(mockSegment(prefix, blockIndex + 1, startMs, endMillis, block, nowMillis))
        }

        // A block that just started less than a minute ago: let the previous clip run to now.
        if (isToday) {
            val lastIndex = result.lastIndex
            if (lastIndex >= 0) {
                val last = result[lastIndex]
                if (last.endMillis != null && last.id.startsWith(prefix)) {
                    result[lastIndex] = last.copy(endMillis = null)
                }
            }
        }
        date = date.plusDays(1)
    }

    if (result.isEmpty()) {
        result.add(
            TimeSegment(
                id = "mock-empty",
                startMillis = minOf(dayStartMillis(today, zone), nowMillis),
                endMillis = null,
                eventId = "other",
                note = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        )
    }
    return result
}

private fun mockSegment(
    prefix: String,
    index: Int,
    startMs: Long,
    endMs: Long?,
    block: MockBlock,
    nowMillis: Long,
): TimeSegment = TimeSegment(
    id = "$prefix-$index",
    startMillis = startMs,
    endMillis = endMs,
    eventId = block.eventId,
    note = block.note,
    createdAt = startMs,
    updatedAt = nowMillis,
)
