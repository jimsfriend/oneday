package com.oneday.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private data class MockBlock(
    val startMinute: Int,
    val endMinute: Int,
    val eventIds: List<String>,
    val note: String,
)

/**
 * A believable day for previews and first launch. Minute offsets are relative to today's 00:00.
 * The first block starts yesterday 23:14 so the day view already demonstrates cross-midnight
 * clipping (only 00:00-07:06 shows today, still as one clip). The last included block is the live tail.
 */
private val MOCK_DAY: List<MockBlock> = listOf(
    MockBlock(-46, 426, listOf("sleep"), "睡到自然醒，补了会儿觉"),
    MockBlock(426, 466, listOf("exercise"), "晨跑 5 公里，回来拉伸"),
    MockBlock(466, 496, listOf("eat"), "燕麦拿铁、鸡蛋和香蕉"),
    MockBlock(496, 580, listOf("study"), "读《深度工作》两章，做了笔记"),
    MockBlock(580, 730, listOf("work"), "梳理 OneDay 时间轴交互稿"),
    MockBlock(730, 770, listOf("eat"), "番茄牛腩饭，加了一颗溏心蛋"),
    MockBlock(770, 810, listOf("sleep"), "午休 20 分钟"),
    MockBlock(810, 990, listOf("work"), "需求评审会，顺手改了两处流程"),
    MockBlock(990, 1020, listOf("entertainment"), "下楼买冰美式，晒了会儿太阳"),
    MockBlock(1020, 1110, listOf("work"), "专注写代码：自定义时间轴画布"),
    MockBlock(1110, 1150, listOf("exercise"), "健身房力量训练"),
    MockBlock(1150, 1185, listOf("eat"), "鸡胸肉沙拉"),
    MockBlock(1185, 1300, listOf("entertainment"), "看了一集纪录片"),
    MockBlock(1300, 1360, listOf("study"), "整理 Kotlin Compose 笔记"),
    MockBlock(1360, 1380, listOf("chores"), "泡脚、听播客"),
    MockBlock(1380, 1440, listOf("work"), "复盘今天，列明天的三件要事"),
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

    fun add(startMs: Long, endMs: Long?, eventIds: List<String>, note: String) {
        index++
        result.add(
            TimeSegment(
                id = "mock-$index",
                startMillis = startMs,
                endMillis = endMs,
                eventIds = eventIds,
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
                add(startMs, null, block.eventIds, block.note)
            }
            break
        }
        add(startMs, plannedEnd, block.eventIds, block.note)
    }

    // A block just started less than a minute ago: let the previous clip run through to now.
    val last = result.lastOrNull()
    if (last != null && last.endMillis != null) {
        result[result.lastIndex] = last.copy(endMillis = null)
    }
    if (result.isEmpty()) {
        add(minOf(dayStart, nowMillis), null, listOf("other"), "")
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
        val prefix = "mock-${date}"

        for ((blockIndex, block) in MOCK_DAY.withIndex()) {
            val startMinute = if (isToday) block.startMinute else if (blockIndex == 0) 0 else block.startMinute
            val startMs = dayStart + startMinute * MINUTE_MS
            if (isToday && startMs >= nowMillis) break

            // Past days close every clip. The day before today yields at 23:14 so today's
            // cross-midnight sleep starts exactly where that day's last clip ends.
            val plannedEndMinute = if (!isToday && blockIndex == MOCK_DAY.lastIndex) {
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
                eventIds = listOf("other"),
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
    eventIds = block.eventIds,
    note = block.note,
    createdAt = startMs,
    updatedAt = nowMillis,
)
