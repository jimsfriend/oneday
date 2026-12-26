package com.oneday.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor

const val MINUTE_MS = 60_000L
const val DAY_MINUTES = 1440
const val TIMELINE_LENGTH_MS = DAY_MINUTES * MINUTE_MS
/** No minimum clip length: only require a positive span. */
const val MIN_SEGMENT_DURATION_MS = 1L
/** Minimum duration accepted when creating a recorded clip from the add sheet. */
const val MIN_ADD_DURATION_MS = 1L

private val HM_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

fun formatHm(epochMillis: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(epochMillis).atZone(zone).format(HM_FORMATTER)

fun formatDateHeader(date: LocalDate): String =
    "${date.monthValue}月${date.dayOfMonth}日 ${weekdayZh(date.dayOfWeek)}"

/** 00:00 axis label: "今天", "xxxx年" on New Year's midnight, otherwise "x月x日". */
data class AxisDateLabel(val text: String, val isYearBoundary: Boolean)

fun axisDateLabel(date: LocalDate, today: LocalDate): AxisDateLabel = when {
    date == today -> AxisDateLabel("今天", false)
    date.monthValue == 1 && date.dayOfMonth == 1 -> AxisDateLabel("${date.year}年", true)
    else -> AxisDateLabel("${date.monthValue}月${date.dayOfMonth}日", false)
}

fun weekdayZh(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

fun formatMonthDayTime(epochMillis: Long, zone: ZoneId): String {
    val t = Instant.ofEpochMilli(epochMillis).atZone(zone)
    return "${t.monthValue}月${t.dayOfMonth}日 ${t.format(HM_FORMATTER)}"
}

/** "08:00 – 10:27" on the same day, otherwise includes both dates. */
fun formatRange(startMillis: Long, endMillis: Long, zone: ZoneId): String {
    val s = Instant.ofEpochMilli(startMillis).atZone(zone)
    val e = Instant.ofEpochMilli(endMillis).atZone(zone)
    return if (s.toLocalDate() == e.toLocalDate()) {
        "${s.format(HM_FORMATTER)} – ${e.format(HM_FORMATTER)}"
    } else {
        "${s.monthValue}月${s.dayOfMonth}日 ${s.format(HM_FORMATTER)} – " +
            "${e.monthValue}月${e.dayOfMonth}日 ${e.format(HM_FORMATTER)}"
    }
}

fun formatStartForEdit(startMillis: Long, referenceDate: LocalDate, zone: ZoneId): String {
    val s = Instant.ofEpochMilli(startMillis).atZone(zone)
    return if (s.toLocalDate() == referenceDate) s.format(HM_FORMATTER)
    else "${s.monthValue}月${s.dayOfMonth}日 ${s.format(HM_FORMATTER)}"
}

fun formatEndForEdit(startMillis: Long, endMillis: Long, zone: ZoneId): String {
    val s = Instant.ofEpochMilli(startMillis).atZone(zone)
    val e = Instant.ofEpochMilli(endMillis).atZone(zone)
    val days = ChronoUnit.DAYS.between(s.toLocalDate(), e.toLocalDate())
    return when {
        days == 0L -> e.format(HM_FORMATTER)
        days == 1L -> "次日 ${e.format(HM_FORMATTER)}"
        else -> "${e.monthValue}月${e.dayOfMonth}日 ${e.format(HM_FORMATTER)}"
    }
}

fun formatDuration(durationMillis: Long): String {
    if (durationMillis <= 0L) return "0分钟"
    val totalMinutes = durationMillis / MINUTE_MS
    if (totalMinutes <= 0L) return "不足1分钟"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}小时${minutes}分"
        hours > 0 -> "${hours}小时"
        else -> "${minutes}分钟"
    }
}

/** Compact chip duration: "2h20m", "2h", "45m", "<1m". */
fun formatCompactDuration(durationMillis: Long): String {
    val totalMinutes = durationMillis / MINUTE_MS
    if (totalMinutes <= 0L) return "<1m"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h${minutes}m"
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}

fun floorToMinute(epochMillis: Long): Long = Math.floorDiv(epochMillis, MINUTE_MS) * MINUTE_MS

fun roundToMinute(epochMillis: Long): Long = Math.floorDiv(epochMillis + MINUTE_MS / 2, MINUTE_MS) * MINUTE_MS

fun dayStartMillis(date: LocalDate, zone: ZoneId): Long =
    date.atStartOfDay(zone).toInstant().toEpochMilli()

/** Day view always covers a fixed 00:00-24:00 axis. */
fun dayEndMillis(dayStartMillis: Long): Long = dayStartMillis + TIMELINE_LENGTH_MS

fun minuteOfDay(millis: Long, dayStartMillis: Long): Int =
    floor((millis - dayStartMillis).toDouble() / MINUTE_MS).toInt().coerceIn(0, DAY_MINUTES)

/** A closed clip with no category and no note: the grey "未定义" gap on the timeline. */
fun TimeSegment.isUndefined(): Boolean =
    endMillis != null && eventIds.isEmpty() && note.isBlank()

/**
 * A clip kept as a stand-in for "待编辑" time: its content was cleared or dragged away in the
 * edit sheet, and it is waiting to be refilled or removed. It is distinct from a virtual
 * "（空）" gap (uncovered time that is still waiting to be recorded) and has its own purple
 * dashed look on the timeline.
 */
/**
 * A clip kept as a stand-in for "待编辑" time: its content was cleared or dragged away in the
 * edit sheet, or it is virtual uncovered time. Both are unified as the same "待编辑" state:
 * purple dashed chip, selectable in multi-select, editable in the edit sheet, and cleared back
 * to virtual uncovered time.
 */
fun TimeSegment.isPendingEdit(): Boolean =
    (id.startsWith(PENDING_EDIT_PREFIX) || isVirtualGap(id)) && isUndefined()

/** A stored clip with no category and no note. Covered by a merge; distinct from a virtual gap. */
fun TimeSegment.isUnrecorded(): Boolean =
    eventIds.isEmpty() && note.isBlank()

/** True for a clip whose only category is the system "待补充" placeholder (not filled in yet). */
fun TimeSegment.isPendingPlaceholder(): Boolean =
    eventIds == listOf(PENDING_EVENT_ID) && note.isBlank()

/** True for any stored or virtual background slot that is waiting to be filled in. */
fun TimeSegment.isBlankSlot(): Boolean =
    isUndefined() || isPendingPlaceholder() || isPendingEdit()

/**
 * A stored clip must carry at least one category or a non-blank note; truly uncovered time is
 * represented by virtual "（空）" slots and never written to the database.
 */
fun validateRecordedContent(eventIds: List<String>, note: String): String? =
    if (eventIds.isEmpty() && note.isBlank()) "请至少选择分类或填写备注" else null

/** Clips all segments (including the live tail, whose end is [nowMillis]) to any time window. */
fun clipsForDay(
    segments: List<TimeSegment>,
    dayStart: Long,
    dayEnd: Long,
    nowMillis: Long,
): List<DayClip> {
    val result = ArrayList<DayClip>(segments.size)
    for (segment in segments) {
        val rawEnd = segment.endOr(nowMillis)
        if (rawEnd <= dayStart || segment.startMillis >= dayEnd) continue
        val visibleStart = maxOf(segment.startMillis, dayStart)
        val visibleEnd = minOf(rawEnd, dayEnd)
        if (visibleEnd <= visibleStart) continue
        result.add(
            DayClip(
                segment = segment,
                visibleStart = visibleStart,
                visibleEnd = visibleEnd,
                isLive = segment.endMillis == null,
                clippedStart = segment.startMillis < dayStart,
                clippedEnd = rawEnd > dayEnd,
            )
        )
    }
    result.sortWith(compareBy<DayClip> { it.visibleStart }.thenBy { it.segment.id })
    return result
}

// ---------------------------------------------------------------------------
// Virtual gaps for the unbounded timeline
// ---------------------------------------------------------------------------

/** Uncovered interval before "now": visually blank (no clip), tappable for backfilling. */
const val VIRTUAL_GAP_PREFIX = "virtual-gap:"
/** Uncovered interval strictly after "now": visually blank (no clip), tappable for pre-recording. */
const val VIRTUAL_FUTURE_PREFIX = "virtual-future:"
/**
 * Stored clip holding "待编辑" time: a clip that was cleared or whose content was dragged away
 * in the edit sheet. Rendered as a purple dashed "待编辑" chip (distinct from the grey
 * "（空）" ghost of really unrecorded time), tapped to refill or removed in multi-select.
 */
const val PENDING_EDIT_PREFIX = "pending-edit:"

/** Stable synthetic id for an unrecorded past/present interval; start/end are millis since epoch. */
fun virtualGapId(start: Long, end: Long): String = "$VIRTUAL_GAP_PREFIX$start:$end"

/** Stable synthetic id for an unrecorded future interval (blank until pre-recorded). */
fun virtualFutureId(start: Long, end: Long): String = "$VIRTUAL_FUTURE_PREFIX$start:$end"

fun isVirtualFuture(id: String): Boolean = id.startsWith(VIRTUAL_FUTURE_PREFIX)

/** True for either kind of synthetic, clickable interval. */
fun isVirtualGap(id: String): Boolean =
    id.startsWith(VIRTUAL_GAP_PREFIX) || id.startsWith(VIRTUAL_FUTURE_PREFIX)

/** Stable id for a stored "待编辑" clip covering [start, end). */
fun pendingEditId(start: Long, end: Long): String = "$PENDING_EDIT_PREFIX$start:$end"

/** Decodes a synthetic id back into its [start, end) range. */
fun parseVirtualGap(id: String): Pair<Long, Long>? {
    val prefix = when {
        id.startsWith(VIRTUAL_GAP_PREFIX) -> VIRTUAL_GAP_PREFIX
        id.startsWith(VIRTUAL_FUTURE_PREFIX) -> VIRTUAL_FUTURE_PREFIX
        else -> return null
    }
    val parts = id.removePrefix(prefix).split(":")
    if (parts.size != 2) return null
    val start = parts[0].toLongOrNull() ?: return null
    val end = parts[1].toLongOrNull() ?: return null
    return start to end
}

/**
 * Real clips for an arbitrary [from, to) window plus synthetic slots covering every uncovered
 * interval. Virtual slot boundaries are computed in a canonical, viewport-independent frame:
 * only natural midnights (anchor + k*day), real clip edges and the current minute may bound a
 * slot, and [from, to) is used solely to clip [DayClip.visibleStart, visibleEnd]. Consequently
 * panning never changes a ghost's id, time range, duration, centred text or handle geometry.
 *
 * Past/present gaps are day-aligned dashed "（空）" ghost chips (not stored in the database):
 * a tap backfills, a long press materializes one into a real clip. Future gaps have no visible
 * chip — only invisible hour-aligned tap targets for pre-recording. Overlapping real clips
 * (e.g. a live tail that has grown into a pre-recorded future segment) are resolved by trimming
 * the earlier one at the later one's start.
 */
fun clipsForRangeWithGaps(
    segments: List<TimeSegment>,
    from: Long,
    to: Long,
    nowMillis: Long,
    anchorMillis: Long,
): List<DayClip> {
    if (to <= from) return emptyList()
    val dayMs = TIMELINE_LENGTH_MS
    val hourMs = 60 * 60_000L
    val nowMinute = floorToMinute(nowMillis)

    val sorted = clipsForDay(segments, from, to, nowMillis)
        .sortedWith(compareBy<DayClip> { it.visibleStart }.thenBy { it.visibleEnd }.thenBy { it.segment.id })
    val real = ArrayList<DayClip>(sorted.size)
    for (i in sorted.indices) {
        val clip = sorted[i]
        val nextStart = sorted.getOrNull(i + 1)?.visibleStart
        val visibleEnd = if (nextStart != null && nextStart < clip.visibleEnd) nextStart else clip.visibleEnd
        real.add(
            if (visibleEnd == clip.visibleEnd) clip
            else clip.copy(visibleEnd = visibleEnd, clippedEnd = true)
        )
    }

    // Expand the gap calculation to whole natural days covering the viewport. Using [from, to)
    // directly would make every edge ghost start/end at the scrolling viewport edge.
    val windowStart = anchorMillis + Math.floorDiv(from - anchorMillis, dayMs) * dayMs
    val windowEnd = anchorMillis + (Math.floorDiv(to - 1L - anchorMillis, dayMs) + 1) * dayMs

    // Merge true (unclipped) occupied intervals so gap edges are anchored to real clips.
    val occupied = ArrayList<Pair<Long, Long>>(segments.size)
    for (segment in segments) {
        val start = segment.startMillis
        val end = segment.endOr(nowMillis)
        if (end <= start || end <= windowStart || start >= windowEnd) continue
        occupied.add(start to end)
    }
    occupied.sortBy { it.first }
    val merged = ArrayList<Pair<Long, Long>>()
    for ((start, end) in occupied) {
        val last = merged.lastOrNull()
        if (last != null && start <= last.second) {
            merged[merged.lastIndex] = last.first to maxOf(last.second, end)
        } else {
            merged.add(start to end)
        }
    }

    val gaps = ArrayList<Pair<Long, Long>>()
    var cursor = windowStart
    for ((start, end) in merged) {
        val boundedStart = maxOf(start, windowStart)
        val boundedEnd = minOf(end, windowEnd)
        if (boundedEnd <= boundedStart) continue
        if (boundedStart > cursor) gaps.add(cursor to boundedStart)
        cursor = maxOf(cursor, boundedEnd)
        if (cursor >= windowEnd) break
    }
    if (cursor < windowEnd) gaps.add(cursor to windowEnd)

    val result = ArrayList(real)
    for ((gapStart, gapEnd) in gaps) {
        // Cut only at natural 00:00 / 24:00 and at "now" (minute-aligned), so each ghost is
        // as long as possible (up to one full day) and its bounds never follow the viewport.
        val cuts = ArrayList<Long>(4)
        cuts.add(gapStart)
        var day = windowStart + (Math.floorDiv(gapStart - windowStart, dayMs) + 1) * dayMs
        while (day < gapEnd) {
            cuts.add(day)
            day += dayMs
        }
        if (nowMinute in (gapStart + 1) until gapEnd) cuts.add(nowMinute)
        cuts.add(gapEnd)
        cuts.sort()

        for (i in 0 until cuts.size - 1) {
            val hs = cuts[i]
            val he = cuts[i + 1]
            if (he - hs < MIN_SEGMENT_DURATION_MS) continue
            if (he <= nowMinute) {
                addVirtualSlot(result, virtualGapId(hs, he), hs, he, from, to)
            } else {
                // Future: no visible virtual chip; keep invisible hour-aligned tap targets only.
                var hourStart = anchorMillis + Math.floorDiv(hs - anchorMillis, hourMs) * hourMs
                while (hourStart < he) {
                    val fs = maxOf(hourStart, hs)
                    val fe = minOf(hourStart + hourMs, he)
                    if (fe - fs >= MIN_SEGMENT_DURATION_MS) {
                        addVirtualSlot(result, virtualFutureId(fs, fe), fs, fe, from, to)
                    }
                    hourStart += hourMs
                }
            }
        }
    }
    result.sortWith(compareBy<DayClip> { it.visibleStart }.thenBy { it.visibleEnd }.thenBy { it.segment.id })
    return result
}

private fun addVirtualSlot(
    out: MutableList<DayClip>,
    id: String,
    start: Long,
    end: Long,
    from: Long,
    to: Long,
) {
    val visibleStart = maxOf(start, from)
    val visibleEnd = minOf(end, to)
    if (visibleEnd <= visibleStart) return
    out.add(
        DayClip(
            segment = TimeSegment(
                id = id,
                startMillis = start,
                endMillis = end,
                eventIds = emptyList(),
                note = "",
                createdAt = start,
                updatedAt = start,
            ),
            visibleStart = visibleStart,
            visibleEnd = visibleEnd,
            isLive = false,
            clippedStart = start < from,
            clippedEnd = end > to,
        )
    )
}

/** Safety ceiling for a boundary with no real neighbour on that side (~100 years). */
private const val MAX_FREE_DRAG_MS = 100L * 365 * 24 * 60 * 60_000L

/**
 * Clamps a dragged boundary of [segmentId] so real neighbours never move and never overlap.
 *
 * The boundary may only travel between the adjacent real clip's edge and this clip's own far
 * edge (kept at least [MIN_SEGMENT_DURATION_MS] long):
 *  - start handle: [previous.end, self.end - 1min] — when the previous clip touches us this
 *    collapses to "shrink only"; if there is a blank gap it can be eaten up to prev.end.
 *  - end handle: [self.start + 1min, next.start] — same rule on the other side.
 *
 * Shrinking leaves the freed interval uncovered, which [clipsForRangeWithGaps] renders as blank.
 */
fun clampBoundary(
    segments: List<TimeSegment>,
    segmentId: String,
    moveStart: Boolean,
    requested: Long,
    nowMillis: Long,
): Long {
    val sorted = segments.sortedBy { it.startMillis }
    val index = sorted.indexOfFirst { it.id == segmentId }
    if (index < 0) return requested
    val cur = sorted[index]
    val minDur = MIN_SEGMENT_DURATION_MS
    if (moveStart) {
        val prevEnd = sorted.getOrNull(index - 1)?.endOr(nowMillis)
            ?: (cur.startMillis - MAX_FREE_DRAG_MS)
        val upper = cur.endOr(nowMillis) - minDur
        return requested.coerceIn(minOf(prevEnd, upper), upper)
    }
    val ownEnd = cur.endMillis ?: return requested
    val nextStart = sorted.getOrNull(index + 1)?.startMillis
        ?: (ownEnd + MAX_FREE_DRAG_MS)
    val lower = cur.startMillis + minDur
    return requested.coerceIn(lower, maxOf(nextStart, lower))
}

/** Applies the in-memory boundary drag preview: only the dragged clip changes; neighbours stay put. */
fun applyBoundaryDrag(segments: List<TimeSegment>, drag: BoundaryDrag?, nowMillis: Long): List<TimeSegment> {
    if (drag == null) return segments
    val index = segments.indexOfFirst { it.id == drag.segmentId }
    if (index < 0) return segments
    val target = clampBoundary(segments, drag.segmentId, drag.moveStart, drag.boundaryAt, nowMillis)
    val out = segments.toMutableList()
    val current = out[index]
    out[index] = if (drag.moveStart) {
        current.copy(startMillis = target)
    } else {
        current.copy(endMillis = target)
    }
    return out
}

/**
 * True neighbours in time: prev ends exactly where this clip starts, next starts exactly where
 * this clip ends. Unlike index±1 this never links two clips separated by a blank-day gap.
 */
fun timeAdjacentNeighbors(segments: List<TimeSegment>, segmentId: String): Pair<TimeSegment?, TimeSegment?> {
    val current = segments.firstOrNull { it.id == segmentId } ?: return null to null
    val previous = segments.firstOrNull { it.endMillis == current.startMillis }
    val next = current.endMillis?.let { end -> segments.firstOrNull { it.startMillis == end } }
    return previous to next
}

/** Nearest real segments on either side in sorted order, even when blank gaps exist between them. */
fun timeNeighbors(segments: List<TimeSegment>, segmentId: String): Pair<TimeSegment?, TimeSegment?> {
    val sorted = segments.sortedBy { it.startMillis }
    val index = sorted.indexOfFirst { it.id == segmentId }
    if (index < 0) return null to null
    return sorted.getOrNull(index - 1) to sorted.getOrNull(index + 1)
}

/**
 * Validates a manual start/end edit. Returns a human-readable error or null when valid.
 * [newEnd] is ignored for the live tail clip, whose end always stays at "now" (frozen in edit mode).
 */
fun validateTimeEdit(
    segments: List<TimeSegment>,
    segmentId: String,
    newStart: Long,
    newEnd: Long?,
    nowMillis: Long,
    zone: ZoneId,
): String? {
    val segment = segments.firstOrNull { it.id == segmentId } ?: return "时间段不存在"
    val live = segment.endMillis == null
    val (previous, next) = timeNeighbors(segments, segmentId)
    val end = if (live) nowMillis else (newEnd ?: return "请选择结束时间")

    if (newStart >= end) return "开始时间必须早于结束时间"
    if (end - newStart < MIN_SEGMENT_DURATION_MS) return "每个时间段不能为空"

    if (previous == null) {
        if (newStart != segment.startMillis) return "这是时间轴起点，开始时间不可修改"
    } else {
        val earliest = previous.startMillis + MIN_SEGMENT_DURATION_MS
        if (newStart < earliest) {
            return "开始时间太早：前一段不能为空（最早 ${formatHm(earliest, zone)}）"
        }
    }

    if (!live) {
        if (next == null) return "找不到后一时间段"
        val latest = next.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
        if (end > latest) {
            return "结束时间太晚：后一段不能为空（最晚 ${formatHm(latest, zone)}）"
        }
    }
    return null
}

/**
 * Atomic plan for the single unified "add clip" operation. The user picks any [start, end)
 * interval; the live tail is closed around it and a fresh live tail starts at max(now, end),
 * so stored segments never overlap and "记录中" never runs backwards.
 */
data class CreateClipPlan(
    val liveToDeleteId: String? = null,
    val liveToClose: TimeSegment? = null,
    val created: TimeSegment,
    val newLive: TimeSegment? = null,
)

/** Returns null when [startMillis, endMillis) overlaps an existing closed clip. */
fun planCreateClip(
    segments: List<TimeSegment>,
    startMillis: Long,
    endMillis: Long,
    eventIds: List<String>,
    note: String,
    nowMillis: Long,
    newId: String,
    newLiveId: String,
): CreateClipPlan? {
    val closed = segments.filter { it.endMillis != null }
    if (closed.any { startMillis < it.endMillis!! && endMillis > it.startMillis }) return null
    val created = TimeSegment(
        id = newId,
        startMillis = startMillis,
        endMillis = endMillis,
        eventIds = eventIds,
        note = note,
        createdAt = nowMillis,
        updatedAt = nowMillis,
    )
    val live = segments.firstOrNull { it.endMillis == null }
        ?: return CreateClipPlan(
            created = created,
            newLive = TimeSegment(
                id = newLiveId,
                startMillis = maxOf(nowMillis, endMillis),
                endMillis = null,
                eventIds = emptyList(),
                note = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            ),
        )
    // The chosen interval sits entirely before the live tail. If the live tail started in the
    // future (e.g. after a pre-recorded future clip), a new live tail must still exist anchored
    // at "now" so the stopwatch and the timeline keep counting.
    if (endMillis <= live.startMillis) {
        return if (live.startMillis > nowMillis) {
            CreateClipPlan(
                liveToDeleteId = live.id,
                created = created,
                newLive = TimeSegment(
                    id = newLiveId,
                    startMillis = nowMillis,
                    endMillis = null,
                    eventIds = emptyList(),
                    note = "",
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                ),
            )
        } else CreateClipPlan(created = created)
    }
    val leftEnd = minOf(startMillis, nowMillis)
    val closeLive = if (leftEnd - live.startMillis >= MIN_SEGMENT_DURATION_MS) {
        live.copy(endMillis = leftEnd, updatedAt = nowMillis)
    } else null
    return CreateClipPlan(
        liveToDeleteId = if (closeLive == null) live.id else null,
        liveToClose = closeLive,
        created = created,
        newLive = TimeSegment(
            id = newLiveId,
            startMillis = maxOf(nowMillis, endMillis),
            endMillis = null,
            eventIds = emptyList(),
            note = "",
            createdAt = nowMillis,
            updatedAt = nowMillis,
        ),
    )
}

