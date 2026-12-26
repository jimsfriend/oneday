package com.oneday.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One x-axis slot on the stats chart: [startMillis, endMillis) plus its axis label and full title. */
data class StatsBucketSpan(
    val startMillis: Long,
    val endMillis: Long,
    val axisLabel: String,
    val title: String,
    val date: LocalDate,
)

/** The page currently viewed: a date range, its contiguous buckets, and elapsed day count. */
data class StatsPeriod(
    val start: LocalDate,
    val endExclusive: LocalDate,
    val buckets: List<StatsBucketSpan>,
    val title: String,
    /** How many days of this period have elapsed as of today (0 for a range entirely in the future). */
    val elapsedDays: Int,
)

/** Ranges up to this many days are drawn day by day; longer ranges are drawn month by month. */
private const val DAILY_BUCKET_MAX_DAYS = 62L

/**
 * Builds the bucket axis for the inclusive date range [startDate]..[endDate], clipped to whole
 * calendar days. Short ranges (≤ 62 days) get one bucket per day; longer ones get one bucket per
 * calendar month, with the first/last months clipped to the range edges. Elapsed days are clamped
 * at [today], so the current day/month is counted only up to today.
 */
fun statsPeriod(startDate: LocalDate, endDate: LocalDate, today: LocalDate, zone: ZoneId): StatsPeriod {
    val from = if (startDate.isAfter(endDate)) endDate else startDate
    val to = if (startDate.isAfter(endDate)) startDate else endDate
    val start = from
    val endExclusive = to.plusDays(1)
    val totalDays = ChronoUnit.DAYS.between(start, endExclusive)
    val buckets: List<StatsBucketSpan> = if (totalDays <= DAILY_BUCKET_MAX_DAYS) {
        List(totalDays.toInt()) { i ->
            val d = start.plusDays(i.toLong())
            StatsBucketSpan(
                startMillis = dayStartMillis(d, zone),
                endMillis = dayStartMillis(d.plusDays(1), zone),
                axisLabel = "${d.dayOfMonth}",
                title = "${d.monthValue}月${d.dayOfMonth}日 ${weekdayZh(d.dayOfWeek)}",
                date = d,
            )
        }
    } else {
        buildList {
            var m = YearMonth.from(start)
            val lastMonth = YearMonth.from(to)
            while (!m.isAfter(lastMonth)) {
                val monthFirst = m.atDay(1)
                val monthEnd = m.plusMonths(1).atDay(1)
                val bucketStart = if (monthFirst.isBefore(start)) start else monthFirst
                val bucketEnd = if (monthEnd.isAfter(endExclusive)) endExclusive else monthEnd
                add(
                    StatsBucketSpan(
                        startMillis = dayStartMillis(bucketStart, zone),
                        endMillis = dayStartMillis(bucketEnd, zone),
                        axisLabel = "${m.monthValue}月",
                        title = "${m.year}年${m.monthValue}月",
                        date = bucketStart,
                    )
                )
                m = m.plusMonths(1)
            }
        }
    }
    val title = when {
        start == to -> "${to.year}年${to.monthValue}月${to.dayOfMonth}日"
        start.year == to.year ->
            "${start.year}年${start.monthValue}月${start.dayOfMonth}日 – ${to.monthValue}月${to.dayOfMonth}日"
        else -> "${start.year}.${start.monthValue}.${start.dayOfMonth} – ${to.year}.${to.monthValue}.${to.dayOfMonth}"
    }
    val elapsedDays = ChronoUnit.DAYS.between(start, minOf(endExclusive, today.plusDays(1)))
        .coerceAtLeast(0L).toInt()
    return StatsPeriod(start, endExclusive, buckets, title, elapsedDays)
}

/** A category row on the stats page: always a currently visible (non-hidden) category. */
data class StatsCategory(
    val id: String,
    val name: String,
    val colorArgb: Long,
    val sortOrder: Int,
)

/** One x-axis bucket with per-category durations (already split for multi-category clips). */
data class StatsBucket(
    val span: StatsBucketSpan,
    val totals: Map<String, Long>,
    val totalMillis: Long,
)

data class StatsResult(
    val buckets: List<StatsBucket>,
    /** Currently visible (non-hidden) categories, in sortOrder. */
    val categories: List<StatsCategory>,
    val totalMillis: Long,
    val segmentCount: Int,
    /** Distinct calendar days inside the period that carry at least one counted clip. */
    val recordedDays: Int,
)

/**
 * Aggregates recorded time in [period] per x bucket and per category.
 *
 * Rules:
 *  - clips are clipped to the period and split across midnight / month boundaries;
 *  - the live tail counts up to [nowMillis];
 *  - a clip tagged with several categories splits its duration evenly between them, so the
 *    sum of all category durations never exceeds the recorded time;
 *  - clips without any category (unrecorded gaps, note-only clips) are not counted;
 *  - only categories that are currently visible are counted: clips (or per-category shares of a
 *    clip) belonging to hidden / deleted categories are dropped from every total, so totals can
 *    be smaller than the raw recorded time; names/colours always come from the live taxonomy.
 */
fun computeStats(
    segments: List<TimeSegment>,
    events: List<EventType>,
    period: StatsPeriod,
    nowMillis: Long,
    zone: ZoneId,
): StatsResult {
    val spans = period.buckets
    val liveById = events.associateBy { it.id }
    val liveVisible = events.filter { !it.hidden }.sortedBy { it.sortOrder }
    val liveVisibleIds = liveVisible.map { it.id }.toHashSet()

    val bucketTotals = Array(spans.size) { HashMap<String, Long>() }
    var segmentCount = 0

    val rangeStart = spans.firstOrNull()?.startMillis
        ?: return StatsResult(emptyList(), emptyList(), 0L, 0, 0)
    val rangeEnd = spans.lastOrNull()?.endMillis ?: rangeStart
    val recordedDayEpochs = HashSet<Long>()

    val ordered = segments.sortedBy { it.startMillis }
    for (segment in ordered) {
        val start = segment.startMillis
        val end = segment.endOr(nowMillis)
        if (end <= rangeStart || start >= rangeEnd || end <= start) continue
        val displays = segment.displayEvents(liveById).distinctBy { it.id }
        if (displays.none { it.id in liveVisibleIds }) continue
        val segStart = maxOf(start, rangeStart)
        val segEnd = minOf(end, rangeEnd)
        if (segEnd > segStart) {
            var day = Instant.ofEpochMilli(segStart).atZone(zone).toLocalDate()
            val lastDay = Instant.ofEpochMilli(segEnd - 1L).atZone(zone).toLocalDate()
            while (!day.isAfter(lastDay)) {
                recordedDayEpochs.add(day.toEpochDay())
                day = day.plusDays(1)
            }
        }
        var idx = firstBucketIndex(spans, maxOf(start, rangeStart))
        var touched = false
        while (idx < spans.size) {
            val span = spans[idx]
            if (span.startMillis >= end) break
            val from = maxOf(start, span.startMillis)
            val to = minOf(end, span.endMillis)
            val length = to - from
            if (length > 0L) {
                val share = length / displays.size
                val remainder = length - share * displays.size
                val map = bucketTotals[idx]
                var firstCounted = true
                for ((i, ev) in displays.withIndex()) {
                    if (ev.id !in liveVisibleIds) continue
                    val add = share + if (firstCounted) remainder else 0L
                    firstCounted = false
                    if (add > 0L) map[ev.id] = (map[ev.id] ?: 0L) + add
                }
                touched = true
            }
            idx++
        }
        if (touched) segmentCount++
    }

    val categories = liveVisible.map { ev ->
        StatsCategory(ev.id, ev.name, ev.colorArgb, ev.sortOrder)
    }

    val buckets = spans.mapIndexed { i, span ->
        val map = bucketTotals[i]
        StatsBucket(span, map, map.values.sum())
    }
    return StatsResult(
        buckets = buckets,
        categories = categories,
        totalMillis = buckets.sumOf { it.totalMillis },
        segmentCount = segmentCount,
        recordedDays = recordedDayEpochs.size,
    )
}

/** First bucket whose end lies after [millis]. */
private fun firstBucketIndex(spans: List<StatsBucketSpan>, millis: Long): Int {
    var lo = 0
    var hi = spans.size - 1
    var result = spans.size
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (spans[mid].endMillis > millis) {
            result = mid
            hi = mid - 1
        } else {
            lo = mid + 1
        }
    }
    return result
}
