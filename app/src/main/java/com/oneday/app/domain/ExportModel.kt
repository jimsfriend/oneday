package com.oneday.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One stored clip = one exported row. Categories keep their frozen colour and order. */
data class ExportEntry(
    val startTime: String,
    val endTime: String,
    val categories: List<EventType>,
    val note: String,
    val duration: String,
    val undefined: Boolean,
)

/** One flattened spreadsheet row plus the optional category colour used to tint it. */
data class ExportRow(
    val cells: List<String>,
    val colorArgb: Int? = null,
    val muted: Boolean = false,
)

/** Immutable snapshot used by both the on-screen preview and the spreadsheet writer. */
data class ExportReport(
    val start: LocalDate,
    val end: LocalDate,
    val entries: List<ExportEntry>,
    val rangeLabel: String,
)

private val FULL_HM_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)

/**
 * Builds a report for the inclusive range [start]..[end] with **one row per stored clip** —
 * a clip that crosses midnight is kept whole, never split by day. A clip is included whenever it
 * overlaps the selected day windows (its original start/end are always exported intact); the live
 * tail ends at [nowMillis] (never beyond). Blank days are naturally omitted.
 */
fun buildExportReport(
    timeline: TimelineData,
    start: LocalDate,
    end: LocalDate,
    nowMillis: Long,
    zone: ZoneId,
): ExportReport {
    val eventsById = timeline.events.associateBy { it.id }
    val rangeStart = dayStartMillis(start, zone)
    val rangeEnd = dayStartMillis(end, zone) + TIMELINE_LENGTH_MS
    val entries = ArrayList<ExportEntry>()

    for (segment in timeline.segments.sortedBy { it.startMillis }) {
        val visibleStart = segment.startMillis
        val visibleEnd = segment.endOr(nowMillis)
        if (visibleEnd <= rangeStart || visibleStart >= rangeEnd || visibleEnd <= visibleStart) continue

        val categories = segment.displayEvents(eventsById)
        val note = segment.note.trim()
        entries.add(
            ExportEntry(
                startTime = visibleStart.formatFullHm(zone),
                endTime = visibleEnd.formatFullHm(zone),
                categories = categories,
                note = note,
                duration = formatDuration(visibleEnd - visibleStart),
                undefined = categories.isEmpty() && note.isEmpty(),
            ),
        )
    }

    return ExportReport(
        start = start,
        end = end,
        entries = entries,
        rangeLabel = "${start.year}年${start.monthValue}月${start.dayOfMonth}日 – " +
            "${end.year}年${end.monthValue}月${end.dayOfMonth}日",
    )
}

private fun Long.formatFullHm(zone: ZoneId): String =
    Instant.ofEpochMilli(this).atZone(zone).format(FULL_HM_FORMATTER)
