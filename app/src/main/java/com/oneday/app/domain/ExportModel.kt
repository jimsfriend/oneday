package com.oneday.app.domain

import java.time.LocalDate
import java.time.ZoneId

/**
 * One printable row of an exported day. Categories keep their real colour and order so the PDF
 * can draw the same coloured marks the timeline uses.
 */
data class ExportEntry(
    val timeRange: String,
    val duration: String,
    val categories: List<EventType>,
    val note: String,
    val undefined: Boolean,
)

/** A single day of the exported report. Days with no stored clip are omitted. */
data class ExportDay(
    val date: LocalDate,
    val label: String,
    val entries: List<ExportEntry>,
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
    val days: List<ExportDay>,
    val entryCount: Int,
    val rangeLabel: String,
)

/**
 * Builds a day-by-day report for the inclusive range [start]..[end].
 *
 * Stored clips are cut to each day window, so a clip that crosses midnight appears on both days
 * with the correct local times. The live tail ends at [nowMillis] (never beyond); past days are
 * covered up to 24:00. Blank days are skipped, and a day with only "未定义" gaps is still shown
 * so the time accounting stays complete.
 */
fun buildExportReport(
    timeline: TimelineData,
    start: LocalDate,
    end: LocalDate,
    nowMillis: Long,
    zone: ZoneId,
): ExportReport {
    val eventsById = timeline.events.associateBy { it.id }
    val days = ArrayList<ExportDay>()
    var total = 0
    var cursor = start

    while (!cursor.isAfter(end)) {
        val dayStart = dayStartMillis(cursor, zone)
        val dayEnd = dayStart + TIMELINE_LENGTH_MS
        val clips = clipsForDay(timeline.segments, dayStart, dayEnd, nowMillis)

        val entries = clips.map { clip ->
            val visibleStart = clip.visibleStart
            val visibleEnd = clip.visibleEnd
            val segment = clip.segment
            val categories = segment.displayEvents(eventsById)
            val note = segment.note.trim()
            val startTime = formatHm(visibleStart, zone)
            // A clip running to the end of the day is 24:00, not 00:00 of the next day.
            val endTime = if (visibleEnd >= dayEnd) "24:00" else formatHm(visibleEnd, zone)
            ExportEntry(
                timeRange = "$startTime – $endTime",
                duration = formatDuration(visibleEnd - visibleStart),
                categories = categories,
                note = note,
                undefined = categories.isEmpty() && note.isEmpty(),
            )
        }

        if (entries.isNotEmpty()) {
            days.add(ExportDay(cursor, formatDateHeader(cursor), entries))
            total += entries.size
        }
        cursor = cursor.plusDays(1)
    }

    return ExportReport(
        start = start,
        end = end,
        days = days,
        entryCount = total,
        rangeLabel = "${start.year}年${start.monthValue}月${start.dayOfMonth}日 – " +
            "${end.year}年${end.monthValue}月${end.dayOfMonth}日",
    )
}
