package online.playtogether.diary.desktop

import online.playtogether.diary.domain.DEFAULT_EVENTS
import online.playtogether.diary.domain.ClipSaveEntry
import online.playtogether.diary.domain.EventSnapshot
import online.playtogether.diary.domain.TimelineData
import online.playtogether.diary.domain.TimelineStore
import online.playtogether.diary.domain.buildMockWeek
import online.playtogether.diary.domain.planCreateClip
import online.playtogether.diary.domain.validateRecordedContent
import online.playtogether.diary.domain.validateTimeEdit
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Desktop implementation of [TimelineStore]: same gap-free partition invariants as the
 * Room-backed store, kept in memory so the preview starts instantly with mock data.
 */
class InMemoryTimelineStore(
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : TimelineStore {

    private val mutex = Mutex()
    private val state = MutableStateFlow(
        TimelineData(
            segments = buildMockWeek(clock(), zone),
            events = DEFAULT_EVENTS,
        )
    )

    override val timeline: Flow<TimelineData> =
        state.map { data ->
            val byId = data.events.associateBy { it.id }
            val segments = data.segments.map { seg ->
                if (seg.eventSnapshot == null && seg.eventId != null) {
                    seg.copy(
                        eventSnapshot = byId[seg.eventId]?.let {
                            EventSnapshot(it.id, it.name, it.colorArgb, it.iconKey)
                        }
                    )
                } else seg
            }
            data.copy(segments = segments, events = data.events.filterNot { it.hidden })
        }

    override suspend fun ensureInitialized(nowMillis: Long, zone: ZoneId) {
        mutex.withLock {
            if (state.value.segments.isEmpty()) {
                state.value = TimelineData(
                    segments = buildMockWeek(nowMillis, zone),
                    events = DEFAULT_EVENTS,
                )
            }
        }
    }

    private fun cleanEventIds(eventId: String?): String? {
        val valid = state.value.events.map { it.id }.toSet()
        return eventId?.takeIf { it in valid }
    }

    private fun nextPendingEditId(start: Long, end: Long): String {
        var id = online.playtogether.diary.domain.pendingEditId(start, end)
        val existing = state.value.segments.map { it.id }.toSet()
        while (id in existing) id = online.playtogether.diary.domain.pendingEditId(start, end) + "-" + UUID.randomUUID()
        return id
    }

    override suspend fun confirmCut(
        liveId: String,
        newLiveId: String,
        cutAt: Long,
        eventId: String?,
        note: String,
        nowMillis: Long,
    ): Boolean = mutex.withLock {
        val segments = state.value.segments
        val liveIndex = segments.indexOfFirst { it.id == liveId }
        if (liveIndex < 0 || liveIndex != segments.lastIndex) return@withLock false
        val live = segments[liveIndex]
        if (live.endMillis != null || cutAt <= live.startMillis) return@withLock false

        val closed = live.copy(
            endMillis = cutAt,
            eventId = cleanEventIds(eventId),
            note = note,
            updatedAt = nowMillis,
        )
        val nextLive = online.playtogether.diary.domain.TimeSegment(
            id = newLiveId,
            startMillis = cutAt,
            endMillis = null,
            eventId = null,
            note = "",
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
        state.value = state.value.copy(segments = segments.dropLast(1) + closed + nextLive)
        true
    }

    override suspend fun editSegment(
        segmentId: String,
        eventId: String?,
        note: String,
        newStart: Long,
        newEnd: Long?,
        nowMillis: Long,
        zone: ZoneId,
    ): String? = mutex.withLock {
        val contentError = validateRecordedContent(eventId, note)
        if (contentError != null) return@withLock contentError
        val segments = state.value.segments
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withLock "时间段不存在"
        val original = segments[index]
        val live = original.endMillis == null

        val error = validateTimeEdit(
            segments = segments,
            segmentId = segmentId,
            newStart = newStart,
            newEnd = if (live) null else newEnd,
            nowMillis = nowMillis,
            zone = zone,
        )
        if (error != null) return@withLock error

        val updated = segments.toMutableList()
        val (timePrevious, timeNext) = online.playtogether.diary.domain.timeNeighbors(segments, segmentId)
        if (newStart != original.startMillis) {
            if (timePrevious == null) return@withLock "这是时间轴起点，开始时间不可修改"
            if (timePrevious.endMillis == original.startMillis) {
                val prevIndex = updated.indexOfFirst { it.id == timePrevious.id }
                if (prevIndex >= 0) updated[prevIndex] = updated[prevIndex].copy(endMillis = newStart, updatedAt = nowMillis)
            }
        }
        if (!live && newEnd != null && newEnd != original.endMillis) {
            if (timeNext == null) return@withLock "找不到后一时间段"
            if (timeNext.startMillis == original.endMillis) {
                val nextIndex = updated.indexOfFirst { it.id == timeNext.id }
                if (nextIndex >= 0) updated[nextIndex] = updated[nextIndex].copy(startMillis = newEnd, updatedAt = nowMillis)
            }
        }
        updated[index] = original.copy(
            startMillis = newStart,
            endMillis = if (live) null else (newEnd ?: original.endMillis),
            eventId = cleanEventIds(eventId),
            note = note,
            updatedAt = nowMillis,
        )
        state.value = state.value.copy(segments = updated)
        null
    }

    override suspend fun editClipRange(
        segmentId: String,
        eventId: String?,
        note: String,
        newStart: Long,
        newEnd: Long?,
        nowMillis: Long,
    ): String? = mutex.withLock {
        val cleanNote = note.trim()
        val contentError = validateRecordedContent(eventId, cleanNote)
        if (contentError != null) return@withLock contentError
        val segments = state.value.segments.sortedBy { it.startMillis }
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withLock "时间段不存在"
        val original = segments[index]
        val live = original.endMillis == null
        val originalEnd = original.endMillis ?: nowMillis
        if (newStart < original.startMillis) return@withLock "开始时间不能早于原记录"
        val updated = segments.toMutableList()
        if (live) {
            if (newEnd == null) {
                if (originalEnd - newStart < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
                    return@withLock "每个时间段不能为空"
                }
                updated[index] = original.copy(
                    startMillis = newStart,
                    eventId = cleanEventIds(eventId),
                    note = cleanNote,
                    updatedAt = nowMillis,
                )
                state.value = state.value.copy(segments = updated)
                return@withLock null
            }
            if (newEnd > nowMillis) return@withLock "持续中的时间段不能延伸到未来"
            if (newEnd - newStart < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
                return@withLock "每个时间段不能为空"
            }
            updated[index] = original.copy(
                startMillis = newStart,
                endMillis = newEnd,
                eventId = cleanEventIds(eventId),
                note = cleanNote,
                updatedAt = nowMillis,
            )
            updated.add(
                online.playtogether.diary.domain.TimeSegment(
                    id = "live-${UUID.randomUUID()}",
                    startMillis = nowMillis,
                    endMillis = null,
                    eventId = null,
                    note = "",
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                )
            )
            state.value = state.value.copy(segments = updated.sortedBy { it.startMillis })
            return@withLock null
        }
        val targetEnd = newEnd ?: return@withLock "请选择结束时间"
        if (targetEnd > originalEnd) return@withLock "结束时间不能晚于原记录"
        if (targetEnd - newStart < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
            return@withLock "每个时间段不能为空"
        }
        updated[index] = original.copy(
            startMillis = newStart,
            endMillis = targetEnd,
            eventId = cleanEventIds(eventId),
            note = cleanNote,
            updatedAt = nowMillis,
        )
        // Freed fringes become stored "待编辑" clips (purple dashed).
        val fringe = buildList {
            if (newStart - original.startMillis >= online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
                add(online.playtogether.diary.domain.TimeSegment(
                    id = nextPendingEditId(original.startMillis, newStart),
                    startMillis = original.startMillis,
                    endMillis = newStart,
                    eventId = null,
                    note = "",
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                ))
            }
            if (originalEnd - targetEnd >= online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
                add(online.playtogether.diary.domain.TimeSegment(
                    id = nextPendingEditId(targetEnd, originalEnd),
                    startMillis = targetEnd,
                    endMillis = originalEnd,
                    eventId = null,
                    note = "",
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                ))
            }
        }
        updated.addAll(fringe)
        state.value = state.value.copy(segments = updated.sortedBy { it.startMillis })
        null
    }

    override suspend fun splitSegment(
        segmentId: String,
        at: Long,
        newId: String,
        nowMillis: Long,
    ): Boolean = mutex.withLock {
        val segments = state.value.segments
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withLock false
        val segment = segments[index]
        val end = segment.endMillis ?: nowMillis
        if (at <= segment.startMillis || at >= end) return@withLock false

        val left = segment.copy(endMillis = at, updatedAt = nowMillis)
        val right = online.playtogether.diary.domain.TimeSegment(
            id = newId,
            startMillis = at,
            endMillis = segment.endMillis,
            eventId = segment.eventId,
            note = segment.note,
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
        val updated = segments.toMutableList().apply {
            set(index, left)
            add(index + 1, right)
        }
        state.value = state.value.copy(segments = updated)
        true
    }

    override suspend fun trimSegment(
        segmentId: String,
        newStart: Long?,
        newEnd: Long?,
        nowMillis: Long,
    ): String? = mutex.withLock {
        val segments = state.value.segments.sortedBy { it.startMillis }
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withLock "时间段不存在"
        var cur = segments[index]
        // Neighbours are never moved: the boundary is clamped to their edges.
        if (newStart != null) {
            val target = online.playtogether.diary.domain.clampBoundary(segments, segmentId, true, newStart, nowMillis)
            cur = cur.copy(startMillis = target)
        }
        if (newEnd != null && cur.endMillis != null) {
            val target = online.playtogether.diary.domain.clampBoundary(segments, segmentId, false, newEnd, nowMillis)
            cur = cur.copy(endMillis = target)
        }
        val working = segments.toMutableList()
        working[index] = cur.copy(updatedAt = nowMillis)
        state.value = state.value.copy(segments = working)
        null
    }

    override suspend fun mergeSegments(
        ids: List<String>,
        sourceId: String?,
        nowMillis: Long,
    ): Boolean = mutex.withLock {
        val distinctIds = ids.distinct()
        if (distinctIds.size < 2) return@withLock false
        val segments = state.value.segments.sortedBy { it.startMillis }
        data class Item(val id: String, val start: Long, val end: Long?, val stored: online.playtogether.diary.domain.TimeSegment?)
        val resolved = distinctIds.map { id ->
            segments.firstOrNull { it.id == id }?.let { Item(it.id, it.startMillis, it.endMillis, it) }
                ?: online.playtogether.diary.domain.parseVirtualGap(id)?.let { Item(id, it.first, it.second, null) }
                ?: return@withLock false
        }.sortedBy { it.start }
        if (resolved.any { it.end == null }) return@withLock false
        val first = resolved.first()
        val lastEnd = resolved.maxOf { it.end!! }
        val covered = segments.filter { it.startMillis < lastEnd && it.endOr(nowMillis) > first.start }
        if (covered.any { it.endMillis == null }) return@withLock false

        var mergedEventId: String? = null
        val mergedNotes = ArrayList<String>()
        if (sourceId != null) {
            val source = resolved.firstOrNull { it.id == sourceId }?.stored ?: return@withLock false
            mergedEventId = source.eventId
            source.note.trim().takeIf { it.isNotEmpty() }?.let { mergedNotes.add(it) }
        } else {
            // All-blank ("待编辑") selections merge into one blank "待编辑" clip.
            for (item in resolved) {
                val stored = item.stored ?: continue
                if (mergedEventId == null) mergedEventId = stored.eventId
                val trimmed = stored.note.trim()
                if (trimmed.isNotEmpty() && trimmed !in mergedNotes) mergedNotes.add(trimmed)
            }
        }

        val survivorId = first.id
        val survivor = first.stored?.copy(
            startMillis = first.start,
            endMillis = lastEnd,
            eventId = mergedEventId,
            note = mergedNotes.joinToString("\n"),
            updatedAt = nowMillis,
        ) ?: online.playtogether.diary.domain.TimeSegment(
            id = survivorId,
            startMillis = first.start,
            endMillis = lastEnd,
            eventId = mergedEventId,
            note = mergedNotes.joinToString("\n"),
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
        val removeIds = covered.map { it.id }.toSet() - survivorId
        val updated = buildList {
            var inserted = false
            for (segment in segments) {
                if (segment.id == survivorId) add(survivor)
                else if (segment.id !in removeIds) {
                    add(segment)
                }
            }
            if (segments.none { it.id == survivorId }) add(survivor)
        }
        state.value = state.value.copy(segments = updated.sortedBy { it.startMillis })
        true
    }

    override suspend fun replaceSegmentsInRange(
        segmentId: String,
        newStart: Long,
        newEnd: Long,
        entries: List<ClipSaveEntry>,
        nowMillis: Long,
    ): String? = mutex.withLock {
        val segments = state.value.segments.sortedBy { it.startMillis }
        val index = segments.indexOfFirst { it.id == segmentId }
        val original = if (index >= 0) segments[index] else null
        val liveOriginal = original?.endMillis == null
        if (entries.isEmpty() || newEnd <= newStart) return@withLock "时间段太短"
        if (entries.first().startMillis != newStart || entries.last().endMillis != newEnd) {
            return@withLock "分段未覆盖完整区间"
        }
        if (liveOriginal && newEnd > nowMillis) return@withLock "持续中的时间段不能延伸到未来"
        for (i in entries.indices) {
            val e = entries[i]
            val contentError = validateRecordedContent(e.eventId, e.note)
            if (contentError != null) return@withLock contentError
            if (e.endMillis - e.startMillis < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
                return@withLock "每段至少保留 1 分钟"
            }
            if (i > 0 && e.startMillis != entries[i - 1].endMillis) return@withLock "分段之间有空隙"
        }
        val prev = if (index > 0) segments[index - 1] else null
        val next = if (index >= 0) segments.getOrNull(index + 1) else segments.getOrNull(index)
        if (prev != null && newStart - prev.startMillis < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
            return@withLock "与上一个时间段重叠"
        }
        if (next != null && (next.endMillis ?: nowMillis) - newEnd < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
            return@withLock "与下一个时间段重叠"
        }
        if (original == null && segments.any { s -> newStart < (s.endMillis ?: nowMillis) && newEnd > s.startMillis }) {
            return@withLock "该时间段已有记录，请刷新后再试"
        }

        val replacement = entries.mapIndexed { i, entry ->
            online.playtogether.diary.domain.TimeSegment(
                id = if (i == 0 && original != null) original.id else "dayfill-${entry.startMillis}-${entry.endMillis}",
                startMillis = entry.startMillis,
                endMillis = entry.endMillis,
                eventId = cleanEventIds(entry.eventId),
                note = entry.note.trim(),
                createdAt = if (i == 0 && original != null) original.createdAt else nowMillis,
                updatedAt = nowMillis,
            )
        } + if (liveOriginal) listOf(
            online.playtogether.diary.domain.TimeSegment(
                id = "live-${UUID.randomUUID()}",
                startMillis = newEnd,
                endMillis = null,
                eventId = null,
                note = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        ) else emptyList()
        val updated = buildList {
            for (segment in segments) {
                if (segment.id == segmentId) {
                    addAll(replacement)
                } else if (segment.id == prev?.id) {
                    add(segment.copy(endMillis = newStart, updatedAt = nowMillis))
                } else if (segment.id == next?.id) {
                    add(segment.copy(startMillis = newEnd, updatedAt = nowMillis))
                } else {
                    add(segment)
                }
            }
        }
        state.value = state.value.copy(segments = updated.sortedBy { it.startMillis })
        null
    }

    override suspend fun insertDaySegment(
        startMillis: Long,
        endMillis: Long,
        eventId: String?,
        note: String,
        nowMillis: Long,
    ): String? = mutex.withLock {
        val contentError = validateRecordedContent(eventId, note)
        if (contentError != null) return@withLock contentError
        if (endMillis - startMillis < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
            return@withLock "时间段太短"
        }
        val segments = state.value.segments
        val overlaps = segments.any { existing ->
            val end = existing.endMillis ?: nowMillis
            startMillis < end && endMillis > existing.startMillis
        }
        if (overlaps) return@withLock "该时间段已有记录，请刷新后再试"
        val newSegment = online.playtogether.diary.domain.TimeSegment(
            id = "dayfill-${startMillis}-${endMillis}",
            startMillis = startMillis,
            endMillis = endMillis,
            eventId = cleanEventIds(eventId),
            note = note.trim(),
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
        val updated = (segments + newSegment).sortedBy { it.startMillis }
        state.value = state.value.copy(segments = updated)
        null
    }

    override suspend fun createClip(
        startMillis: Long,
        endMillis: Long,
        eventId: String?,
        note: String,
        nowMillis: Long,
    ): String? = createClips(
        listOf(ClipSaveEntry(startMillis, endMillis, eventId, note.trim())),
        nowMillis,
    )

    override suspend fun createClips(
        entries: List<ClipSaveEntry>,
        nowMillis: Long,
    ): String? = mutex.withLock {
        if (entries.isEmpty()) return@withLock null
        val ordered = entries.sortedBy { it.startMillis }
        for (entry in ordered) {
            val contentError = validateRecordedContent(entry.eventId, entry.note)
            if (contentError != null) return@withLock contentError
            if (entry.endMillis - entry.startMillis < online.playtogether.diary.domain.MIN_SEGMENT_DURATION_MS) {
                return@withLock "时间段至少 1 分钟"
            }
        }
        for (i in 1 until ordered.size) {
            if (ordered[i].startMillis < ordered[i - 1].endMillis) {
                return@withLock "时间段之间不能重叠"
            }
        }
        var current = state.value.segments
        for (entry in ordered) {
            val plan = planCreateClip(
                segments = current,
                startMillis = entry.startMillis,
                endMillis = entry.endMillis,
                eventId = cleanEventIds(entry.eventId),
                note = entry.note.trim(),
                nowMillis = nowMillis,
                newId = "clip-${java.util.UUID.randomUUID()}",
                newLiveId = "live-${java.util.UUID.randomUUID()}",
            ) ?: return@withLock "该时间段已有记录，请调整起止时间"
            current = current.toMutableList().apply {
                plan.liveToDeleteId?.let { id -> removeAll { it.id == id } }
                plan.liveToClose?.let { live ->
                    val i = indexOfFirst { it.id == live.id }
                    if (i >= 0) set(i, live)
                }
                add(plan.created)
                plan.newLive?.let { add(it) }
            }.sortedBy { it.startMillis }
        }
        state.value = state.value.copy(segments = current)
        null
    }

    override suspend fun upsertEventType(event: online.playtogether.diary.domain.EventType): String? = mutex.withLock {
        val name = event.name.trim()
        if (name.isEmpty()) return@withLock "名称不能为空"
        val color = if (event.colorArgb != 0L) event.colorArgb else 0xFF94A3B8L
        val events = state.value.events.toMutableList()
        val index = events.indexOfFirst { it.id == event.id }
        if (index >= 0) {
            events[index] = events[index].copy(
                name = name,
                colorArgb = color,
                groupId = event.groupId,
                iconKey = event.iconKey,
                hidden = false,
            )
        } else {
            val sort = if (event.sortOrder >= 0) event.sortOrder else events.size
            events.add(event.copy(name = name, colorArgb = color, hidden = false, sortOrder = sort))
        }
        state.value = state.value.copy(events = events.sortedBy { it.sortOrder })
        null
    }

    override suspend fun hideEventType(id: String): Boolean = mutex.withLock {
        val events = state.value.events.toMutableList()
        val index = events.indexOfFirst { it.id == id }
        if (index < 0) return@withLock false
        // Soft-delete only: historical clips keep their id and frozen snapshot.
        events[index] = events[index].copy(hidden = true)
        state.value = state.value.copy(events = events)
        true
    }

    override suspend fun clearSegments(ids: List<String>, nowMillis: Long): Int = mutex.withLock {
        val targets = ids.toSet()
        var count = 0
        val updated = state.value.segments.map { segment ->
            val existingId = segment.id
            if (existingId !in targets || segment.endMillis == null) {
                segment
            } else {
                count++
                segment.copy(
                    id = nextPendingEditId(segment.startMillis, segment.endMillis),
                    eventId = null,
                    eventSnapshot = null,
                    note = "",
                    updatedAt = nowMillis,
                )
            }
        }
        if (count > 0) state.value = state.value.copy(segments = updated)
        count
    }

    override suspend fun deleteSegments(ids: List<String>): Int = mutex.withLock {
        val targets = ids.toSet()
        val removable = state.value.segments
            .filter { it.id in targets && it.endMillis != null }
            .map { it.id }
            .toSet()
        if (removable.isEmpty()) return@withLock 0
        state.value = state.value.copy(
            segments = state.value.segments.filterNot { it.id in removable },
        )
        removable.size
    }
}
