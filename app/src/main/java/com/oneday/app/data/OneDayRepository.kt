package com.oneday.app.data

import androidx.room.withTransaction
import com.oneday.app.domain.DEFAULT_EVENTS
import com.oneday.app.domain.PENDING_EVENT
import com.oneday.app.domain.PENDING_EVENT_ID
import com.oneday.app.domain.familyColor
import com.oneday.app.domain.EventSnapshot
import com.oneday.app.domain.EventType
import com.oneday.app.domain.MIN_SEGMENT_DURATION_MS
import com.oneday.app.domain.TimelineData
import com.oneday.app.domain.TimelineStore
import com.oneday.app.domain.TimeSegment
import com.oneday.app.domain.ClipSaveEntry
import com.oneday.app.domain.buildMockWeek
import com.oneday.app.domain.clampBoundary
import com.oneday.app.domain.dayStartMillis
import com.oneday.app.domain.parseVirtualGap
import com.oneday.app.domain.pendingEditId
import com.oneday.app.domain.planCreateClip
import com.oneday.app.domain.timeAdjacentNeighbors
import com.oneday.app.domain.timeNeighbors
import com.oneday.app.domain.validateRecordedContent
import com.oneday.app.domain.validateTimeEdit
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Single source of truth for the continuous timeline.
 *
 * Invariants maintained by every mutation:
 *  - segments sorted by start form a strict partition ending in exactly one live clip (end == null);
 *  - clip N's end equals clip N+1's start, with no gaps or overlaps;
 *  - boundaries edited by the user keep at least one minute for each affected clip.
 */
class OneDayRepository(private val db: OneDayDatabase) : TimelineStore {
    private val dao = db.dao()

    override val timeline: Flow<TimelineData> = combine(
        dao.observeSegments(),
        dao.observeSegmentEvents(),
        dao.observeEventTypes(),
    ) { segmentEntities, refs, eventEntities ->
        val refsBySegment = refs.groupBy { it.segmentId }
        val eventsById = eventEntities.associate { it.id to it.toDomain() }
        TimelineData(
            segments = segmentEntities.map { entity ->
                val segmentRefs = refsBySegment[entity.id].orEmpty()
                TimeSegment(
                    id = entity.id,
                    startMillis = entity.startMillis,
                    endMillis = entity.endMillis,
                    eventIds = segmentRefs.map { it.eventId },
                    note = entity.note,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    eventSnapshots = segmentRefs.map { ref -> ref.toSnapshot(eventsById[ref.eventId]) },
                )
            },
            events = eventEntities.map { it.toDomain() },
        )
    }

    override suspend fun ensureInitialized(nowMillis: Long, zone: ZoneId) {
        db.withTransaction {
            // Seed built-ins only when missing (including soft-deleted ids). Never REPLACE:
            // that would wipe a user's renamed sub-items on every launch.
            val existingIds = dao.getAllEventTypeIds().toSet()
            val missing = DEFAULT_EVENTS.filter { it.id !in existingIds }
            if (missing.isNotEmpty()) dao.insertEventTypes(missing.map { it.toEntity() })
            // One-time migration into semantic colour families, preserving user renames.
            if (dao.getSetting(KEY_FAMILY_COLORS_V1) == null) {
                val defaults = DEFAULT_EVENTS.associateBy { it.id }
                val counters = HashMap<String, Int>()
                dao.getAllEventTypes().forEach { entity ->
                    if (entity.id == PENDING_EVENT_ID) return@forEach
                    val familyId = defaults[entity.id]?.groupId ?: "other"
                    val index = counters[familyId] ?: 0
                    counters[familyId] = index + 1
                    val color = familyColor(familyId, index)
                    if (entity.groupId != familyId || entity.colorArgb != color) {
                        dao.updateEventType(entity.copy(groupId = familyId, colorArgb = color))
                    }
                }
                dao.putSetting(AppSettingEntity(KEY_FAMILY_COLORS_V1, "1"))
            }
            if (dao.countSegments() == 0) {
                // First launch: a full mock day (including a cross-midnight sleep clip) so the
                // screen has real content immediately. The last included block is the live tail.
                for (segment in buildMockWeek(nowMillis, zone)) {
                    dao.insertSegment(
                        SegmentEntity(
                            id = segment.id,
                            startMillis = segment.startMillis,
                            endMillis = segment.endMillis,
                            note = segment.note,
                            createdAt = segment.createdAt,
                            updatedAt = segment.updatedAt,
                        )
                    )
                    if (segment.eventIds.isNotEmpty()) {
                        val snapshots = snapshotMap()
                        dao.insertSegmentEvents(
                            segment.eventIds.mapIndexed { position, eventId ->
                                val snap = snapshots[eventId]
                                SegmentEventEntity(
                                    segmentId = segment.id,
                                    eventId = eventId,
                                    position = position,
                                    name = snap?.name.orEmpty(),
                                    colorArgb = snap?.colorArgb ?: 0L,
                                    iconKey = snap?.iconKey.orEmpty(),
                                )
                            }
                        )
                    }
                }
            }
            // One-time repair: a pre-recorded future clip could leave the only live tail
            // starting in the future, freezing the bottom stopwatch at 00:00. Re-anchor it now.
            if (dao.getSetting(KEY_LIVE_FUTURE_FIX_V1) == null) {
                val live = dao.getLiveSegment()
                if (live != null && live.startMillis > nowMillis) {
                    dao.updateSegment(live.copy(startMillis = nowMillis, updatedAt = nowMillis))
                }
                dao.putSetting(AppSettingEntity(KEY_LIVE_FUTURE_FIX_V1, "1"))
            }
        }
    }

    /**
     * Atomically performs the pending scissor cut:
     * closes the live clip at [cutAt] with the chosen events/note and starts a new live clip at [cutAt].
     */
    override suspend fun confirmCut(
        liveId: String,
        newLiveId: String,
        cutAt: Long,
        eventIds: List<String>,
        note: String,
        nowMillis: Long,
    ): Boolean = db.withTransaction {
        val live = dao.getSegment(liveId) ?: return@withTransaction false
        if (live.endMillis != null || cutAt <= live.startMillis) return@withTransaction false
        if (dao.getLiveSegment()?.id != liveId) return@withTransaction false

        dao.updateSegment(
            live.copy(
                endMillis = cutAt,
                note = note,
                updatedAt = nowMillis,
            )
        )
        dao.insertSegment(
            SegmentEntity(
                id = newLiveId,
                startMillis = cutAt,
                endMillis = null,
                note = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        )
        replaceEvents(liveId, eventIds)
        true
    }

    /**
     * Notification tap: seals the live clip at [nowMillis] and starts a fresh live clip tagged
     * with the system-only "待补充" placeholder so the user can fill in the category later.
     * One transaction keeps the timeline gap-free even if the process dies mid-tap.
     */
    suspend fun restartTimer(nowMillis: Long): Boolean = db.withTransaction {
        val live = dao.getLiveSegment() ?: return@withTransaction false
        if (nowMillis - live.startMillis < 1_000L) return@withTransaction false
        if (dao.getEventTypeById(PENDING_EVENT_ID) == null) {
            dao.insertEventTypes(listOf(PENDING_EVENT.toEntity()))
        }
        // The sealed clip is the time the user just recorded: if it had no category yet, tag
        // it with the system "待补充" placeholder so the timeline shows it as 待编辑.
        val liveRefs = dao.getSegmentRefs(live.id)
        if (liveRefs.isEmpty() && live.note.isBlank()) {
            val pendSnap = snapshotMap()[PENDING_EVENT_ID]
                ?: EventSnapshot(PENDING_EVENT_ID, PENDING_EVENT.name, PENDING_EVENT.colorArgb, PENDING_EVENT.iconKey)
            dao.insertSegmentEvents(
                listOf(
                    SegmentEventEntity(
                        segmentId = live.id,
                        eventId = PENDING_EVENT_ID,
                        position = 0,
                        name = pendSnap.name,
                        colorArgb = pendSnap.colorArgb,
                        iconKey = pendSnap.iconKey,
                    )
                )
            )
        }
        dao.updateSegment(live.copy(endMillis = nowMillis, updatedAt = nowMillis))
        val newId = "live-${UUID.randomUUID()}"
        dao.insertSegment(
            SegmentEntity(
                id = newId,
                startMillis = nowMillis,
                endMillis = null,
                note = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        )
        val snap = snapshotMap()[PENDING_EVENT_ID]
            ?: EventSnapshot(PENDING_EVENT_ID, PENDING_EVENT.name, PENDING_EVENT.colorArgb, PENDING_EVENT.iconKey)
        dao.insertSegmentEvents(
            listOf(
                SegmentEventEntity(
                    segmentId = newId,
                    eventId = PENDING_EVENT_ID,
                    position = 0,
                    name = snap.name,
                    colorArgb = snap.colorArgb,
                    iconKey = snap.iconKey,
                )
            )
        )
        true
    }

    /**
     * Splits [segmentId] at [at]. Left keeps the original id, right gets [newId].
     * Both inherit the full event list and note. If the clip is live, the right half stays live.
     */
    override suspend fun splitSegment(segmentId: String, at: Long, newId: String, nowMillis: Long): Boolean =
        db.withTransaction {
            val segment = dao.getSegment(segmentId) ?: return@withTransaction false
            val end = segment.endOr(nowMillis)
            if (at <= segment.startMillis || at >= end) return@withTransaction false

            val refs = dao.getSegmentRefs(segmentId)
            dao.updateSegment(segment.copy(endMillis = at, updatedAt = nowMillis))
            dao.insertSegment(
                SegmentEntity(
                    id = newId,
                    startMillis = at,
                    endMillis = segment.endMillis,
                    note = segment.note,
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                )
            )
            if (refs.isNotEmpty()) {
                dao.insertSegmentEvents(
                    refs.mapIndexed { index, ref ->
                        ref.copy(segmentId = newId, position = index)
                    }
                )
            }
            true
        }

    override suspend fun replaceSegmentsInRange(
        segmentId: String,
        newStart: Long,
        newEnd: Long,
        entries: List<ClipSaveEntry>,
        nowMillis: Long,
    ): String? = db.withTransaction {
        val all = dao.getSegments().sortedBy { it.startMillis }
        val index = all.indexOfFirst { it.id == segmentId }
        val original = if (index >= 0) all[index] else null
        val liveOriginal = original?.endMillis == null
        if (entries.isEmpty() || newEnd <= newStart) return@withTransaction "时间段太短"
        if (entries.first().startMillis != newStart || entries.last().endMillis != newEnd) {
            return@withTransaction "分段未覆盖完整区间"
        }
        if (liveOriginal && newEnd > nowMillis) {
            return@withTransaction "持续中的时间段不能延伸到未来"
        }
        for (i in entries.indices) {
            val entry = entries[i]
            val contentError = validateRecordedContent(entry.eventIds, entry.note)
            if (contentError != null) return@withTransaction contentError
            if (entry.endMillis - entry.startMillis < MIN_SEGMENT_DURATION_MS) {
                return@withTransaction "每段不能为空"
            }
            if (i > 0 && entry.startMillis != entries[i - 1].endMillis) {
                return@withTransaction "分段之间有空隙"
            }
        }
        val prev = if (index > 0) all[index - 1] else null
        val next = if (index >= 0) all.getOrNull(index + 1) else all.getOrNull(index)
        if (prev != null && newStart - prev.startMillis < MIN_SEGMENT_DURATION_MS) {
            return@withTransaction "与上一个时间段重叠"
        }
        if (next != null && next.endOr(nowMillis) - newEnd < MIN_SEGMENT_DURATION_MS) {
            return@withTransaction "与下一个时间段重叠"
        }
        if (original == null && all.any { s -> newStart < s.endOr(nowMillis) && newEnd > s.startMillis }) {
            return@withTransaction "该时间段已有记录，请刷新后再试"
        }

        // Keep the global partition gap-free by moving the neighbours' shared edges.
        if (original != null) {
            if (prev != null && prev.endOr(nowMillis) != newStart) {
                dao.updateSegment(prev.copy(endMillis = newStart, updatedAt = nowMillis))
            }
            if (next != null && next.startMillis != newEnd) {
                dao.updateSegment(next.copy(startMillis = newEnd, updatedAt = nowMillis))
            }
            val first = entries.first()
            dao.clearSegmentEvents(original.id)
            dao.updateSegment(
                original.copy(
                    startMillis = first.startMillis,
                    endMillis = first.endMillis,
                    note = first.note.trim(),
                    updatedAt = nowMillis,
                )
            )
            replaceEvents(original.id, first.eventIds)
            for (entry in entries.drop(1)) {
                val id = UUID.randomUUID().toString()
                dao.insertSegment(
                    SegmentEntity(
                        id = id,
                        startMillis = entry.startMillis,
                        endMillis = entry.endMillis,
                        note = entry.note.trim(),
                        createdAt = nowMillis,
                        updatedAt = nowMillis,
                    )
                )
                replaceEvents(id, entry.eventIds)
            }
            if (liveOriginal) {
                // Splitting the live tail keeps exactly one live clip starting at newEnd.
                val newLiveId = "live-${UUID.randomUUID()}"
                dao.insertSegment(
                    SegmentEntity(
                        id = newLiveId,
                        startMillis = newEnd,
                        endMillis = null,
                        note = "",
                        createdAt = nowMillis,
                        updatedAt = nowMillis,
                    )
                )
            }
        } else {
            for (entry in entries) {
                val id = "dayfill-${entry.startMillis}-${entry.endMillis}"
                dao.insertSegment(
                    SegmentEntity(
                        id = id,
                        startMillis = entry.startMillis,
                        endMillis = entry.endMillis,
                        note = entry.note.trim(),
                        createdAt = nowMillis,
                        updatedAt = nowMillis,
                    )
                )
                replaceEvents(id, entry.eventIds)
            }
        }
        null
    }

    override suspend fun editClipRange(
        segmentId: String,
        eventIds: List<String>,
        note: String,
        newStart: Long,
        newEnd: Long?,
        nowMillis: Long,
    ): String? = db.withTransaction {
        val cleanNote = note.trim()
        val contentError = validateRecordedContent(eventIds, cleanNote)
        if (contentError != null) return@withTransaction contentError
        val original = dao.getSegments().firstOrNull { it.id == segmentId }
            ?: return@withTransaction "时间段不存在"
        val live = original.endMillis == null
        val originalEnd = original.endOr(nowMillis)
        if (newStart < original.startMillis) return@withTransaction "开始时间不能早于原记录"
        if (live) {
            if (newEnd == null) {
                // Still recording: only the start may have moved, the end stays at "now".
                if (originalEnd - newStart < MIN_SEGMENT_DURATION_MS) {
                    return@withTransaction "每个时间段不能为空"
                }
                dao.updateSegment(
                    original.copy(startMillis = newStart, note = cleanNote, updatedAt = nowMillis)
                )
                replaceEvents(original.id, eventIds)
                return@withTransaction null
            }
            if (newEnd > nowMillis) return@withTransaction "持续中的时间段不能延伸到未来"
            if (newEnd > originalEnd) return@withTransaction "结束时间不能晚于原记录"
            if (newEnd - newStart < MIN_SEGMENT_DURATION_MS) {
                return@withTransaction "每个时间段不能为空"
            }
            dao.updateSegment(
                original.copy(
                    startMillis = newStart,
                    endMillis = newEnd,
                    note = cleanNote,
                    updatedAt = nowMillis,
                )
            )
            replaceEvents(original.id, eventIds)
            // The time between newEnd and now stays uncovered; a fresh live tail resumes at now.
            dao.insertSegment(
                SegmentEntity(
                    id = "live-${UUID.randomUUID()}",
                    startMillis = nowMillis,
                    endMillis = null,
                    note = "",
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                )
            )
            return@withTransaction null
        }
        val targetEnd = newEnd ?: return@withTransaction "请选择结束时间"
        if (targetEnd > originalEnd) return@withTransaction "结束时间不能晚于原记录"
        if (targetEnd - newStart < MIN_SEGMENT_DURATION_MS) {
            return@withTransaction "每个时间段不能为空"
        }
        dao.updateSegment(
            original.copy(
                startMillis = newStart,
                endMillis = targetEnd,
                note = cleanNote,
                updatedAt = nowMillis,
            )
        )
        replaceEvents(original.id, eventIds)
        // Time dragged away from either end becomes a stored "待编辑" clip (purple dashed, ready
        // to refill or clear), never an uncategorized hole. Only fully adjacent fringes qualify.
        insertPendingEditFringe(original.startMillis, newStart, nowMillis)
        insertPendingEditFringe(targetEnd, originalEnd, nowMillis)
        null
    }

    /** Inserts a "待编辑" clip for [start, end) when it is a non-empty fringe freed by editing. */
    private suspend fun insertPendingEditFringe(start: Long, end: Long, nowMillis: Long) {
        if (end - start < MIN_SEGMENT_DURATION_MS) return
        val overlaps = dao.getSegments().any { existing ->
            val existingEnd = existing.endOr(nowMillis)
            start < existingEnd && end > existing.startMillis
        }
        if (overlaps) return
        dao.insertSegment(
            SegmentEntity(
                id = nextPendingEditId(start, end),
                startMillis = start,
                endMillis = end,
                note = "",
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        )
    }

    override suspend fun trimSegment(
        segmentId: String,
        newStart: Long?,
        newEnd: Long?,
        nowMillis: Long,
    ): String? = db.withTransaction {
        val segments = dao.getSegments().sortedBy { it.startMillis }
        val cur = segments.firstOrNull { it.id == segmentId }
            ?: return@withTransaction "时间段不存在"
        val domainSegments = segments.map { it.toTimeSegment() }
        var updated = cur
        // Neighbours are never moved: the boundary is clamped to their edges, so shrinking
        // leaves an uncovered interval that renders as blank; expanding can eat blank gaps.
        if (newStart != null) {
            val target = clampBoundary(domainSegments, segmentId, moveStart = true, newStart, nowMillis)
            updated = updated.copy(startMillis = target)
        }
        if (newEnd != null && updated.endMillis != null) {
            val target = clampBoundary(domainSegments, segmentId, moveStart = false, newEnd, nowMillis)
            updated = updated.copy(endMillis = target)
        }
        dao.updateSegment(updated.copy(updatedAt = nowMillis))
        null
    }

    /**
     * Moves one boundary of [segmentId] and drags the adjacent clip's boundary to the same instant.
     * The repository clamps the result so both clips keep at least one minute.
     */
    suspend fun dragBoundary(
        segmentId: String,
        moveStart: Boolean,
        boundaryAt: Long,
        nowMillis: Long,
    ): Boolean = db.withTransaction {
        val segments = dao.getSegments()
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withTransaction false
        val segment = segments[index]

        if (moveStart) {
            if (index == 0) return@withTransaction false
            val previous = segments[index - 1]
            val lower = previous.startMillis + MIN_SEGMENT_DURATION_MS
            val upper = segment.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
            if (lower > upper) return@withTransaction false
            val boundary = boundaryAt.coerceIn(lower, upper)
            if (boundary == segment.startMillis) return@withTransaction false
            dao.updateSegment(previous.copy(endMillis = boundary, updatedAt = nowMillis))
            dao.updateSegment(segment.copy(startMillis = boundary, updatedAt = nowMillis))
            true
        } else {
            if (segment.endMillis == null || index + 1 >= segments.size) return@withTransaction false
            val next = segments[index + 1]
            val lower = segment.startMillis + MIN_SEGMENT_DURATION_MS
            val upper = next.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
            if (lower > upper) return@withTransaction false
            val boundary = boundaryAt.coerceIn(lower, upper)
            if (boundary == segment.endMillis) return@withTransaction false
            dao.updateSegment(segment.copy(endMillis = boundary, updatedAt = nowMillis))
            dao.updateSegment(next.copy(startMillis = boundary, updatedAt = nowMillis))
            true
        }
    }

    /**
     * Applies event types, note and start/end of one clip in a single transaction.
     * Moving a boundary drags the adjacent clip along, so the partition stays gap-free.
     * Returns a user-facing error message, or null when saved.
     */
    override suspend fun editSegment(
        segmentId: String,
        eventIds: List<String>,
        note: String,
        newStart: Long,
        newEnd: Long?,
        nowMillis: Long,
        zone: ZoneId,
    ): String? = db.withTransaction {
        val contentError = validateRecordedContent(eventIds, note)
        if (contentError != null) return@withTransaction contentError
        val segments = dao.getSegments()
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withTransaction "时间段不存在"
        val original = segments[index]
        val live = original.endMillis == null

        val partition = segments.map { entity ->
            TimeSegment(
                id = entity.id,
                startMillis = entity.startMillis,
                endMillis = entity.endMillis,
                eventIds = emptyList(),
                note = entity.note,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
            )
        }
        // A plain category/note edit leaves the boundaries untouched (saveClipEdit passes the
        // original start/end). Skip time validation entirely in that case: otherwise short clips
        // freshly recorded by the instant-clip timer (< 1 min) get rejected with "至少保留 1 分钟"
        // and the save silently appears to do nothing.
        val timeChanged = newStart != original.startMillis || (!live && newEnd != original.endMillis)
        val error = if (timeChanged) {
            validateTimeEdit(
                segments = partition,
                segmentId = segmentId,
                newStart = newStart,
                newEnd = if (live) null else newEnd,
                nowMillis = nowMillis,
                zone = zone,
            )
        } else null
        if (error != null) return@withTransaction error

        var updated = original.copy(updatedAt = nowMillis)
        val (timePrevious, timeNext) = timeNeighbors(partition, segmentId)
        if (newStart != original.startMillis) {
            // Only move the shared edge when the neighbour is actually adjacent; otherwise the
            // gap before this clip stays blank and the neighbour is untouched.
            if (timePrevious == null) return@withTransaction "这是时间轴起点，开始时间不可修改"
            if (timePrevious.endMillis == original.startMillis) {
                val previous = segments.firstOrNull { it.id == timePrevious.id }
                    ?: return@withTransaction "这是时间轴起点，开始时间不可修改"
                dao.updateSegment(previous.copy(endMillis = newStart, updatedAt = nowMillis))
            }
            updated = updated.copy(startMillis = newStart)
        }
        if (!live && newEnd != null && newEnd != original.endMillis) {
            if (timeNext == null) return@withTransaction "找不到后一时间段"
            if (timeNext.startMillis == original.endMillis) {
                val next = segments.firstOrNull { it.id == timeNext.id }
                    ?: return@withTransaction "找不到后一时间段"
                dao.updateSegment(next.copy(startMillis = newEnd, updatedAt = nowMillis))
            }
            updated = updated.copy(endMillis = newEnd)
        }
        updated = updated.copy(note = note)
        replaceEvents(segmentId, eventIds)
        dao.updateSegment(updated)
        null
    }

    /** Applies both start and end of a single clip, keeping the partition intact. */
    suspend fun editTimes(
        segmentId: String,
        newStart: Long?,
        newEnd: Long?,
        nowMillis: Long,
    ): Boolean = db.withTransaction {
        val segments = dao.getSegments()
        val index = segments.indexOfFirst { it.id == segmentId }
        if (index < 0) return@withTransaction false
        var current = segments[index]
        var changed = false

        if (newStart != null && newStart != current.startMillis && index > 0) {
            val previous = segments[index - 1]
            val lower = previous.startMillis + MIN_SEGMENT_DURATION_MS
            val upper = current.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
            if (lower <= upper) {
                val boundary = newStart.coerceIn(lower, upper)
                if (boundary != current.startMillis && current.endOr(nowMillis) - boundary >= MIN_SEGMENT_DURATION_MS) {
                    dao.updateSegment(previous.copy(endMillis = boundary, updatedAt = nowMillis))
                    current = current.copy(startMillis = boundary, updatedAt = nowMillis)
                    changed = true
                }
            }
        }

        if (newEnd != null && current.endMillis != null && index + 1 < segments.size) {
            val next = segments[index + 1]
            val lower = current.startMillis + MIN_SEGMENT_DURATION_MS
            val upper = next.endOr(nowMillis) - MIN_SEGMENT_DURATION_MS
            if (lower <= upper) {
                val boundary = newEnd.coerceIn(lower, upper)
                if (boundary != current.endMillis && boundary - current.startMillis >= MIN_SEGMENT_DURATION_MS) {
                    current = current.copy(endMillis = boundary, updatedAt = nowMillis)
                    dao.updateSegment(next.copy(startMillis = boundary, updatedAt = nowMillis))
                    changed = true
                }
            }
        }

        if (changed) dao.updateSegment(current)
        changed
    }

    /** Merges a contiguous run of selected clips. Returns the surviving (leftmost) id. */
    suspend fun mergeSegments(ids: List<String>, nowMillis: Long): String? = db.withTransaction {
        val distinctIds = ids.distinct()
        if (distinctIds.size < 2) return@withTransaction null
        val segments = dao.getSegments()
        val selected = segments.withIndex()
            .filter { it.value.id in distinctIds }
            .sortedBy { it.index }
        if (selected.size != distinctIds.size) return@withTransaction null
        if (selected.last().index - selected.first().index + 1 != selected.size) return@withTransaction null

        val first = selected.first().value
        val mergedRefs = LinkedHashMap<String, SegmentEventEntity>()
        val notes = ArrayList<String>()
        for ((_, segment) in selected) {
            dao.getSegmentRefs(segment.id).sortedBy { it.position }
                .forEach { mergedRefs.putIfAbsent(it.eventId, it) }
            val trimmed = segment.note.trim()
            if (trimmed.isNotEmpty() && trimmed !in notes) notes.add(trimmed)
        }

        val merged = first.copy(
            endMillis = selected.last().value.endMillis,
            note = notes.joinToString("\n"),
            updatedAt = nowMillis,
        )
        dao.updateSegment(merged)
        for (i in 1 until selected.size) {
            val other = selected[i].value
            dao.clearSegmentEvents(other.id)
            dao.deleteSegment(other.id)
        }
        dao.clearSegmentEvents(first.id)
        if (mergedRefs.isNotEmpty()) {
            dao.insertSegmentEvents(
                mergedRefs.values.mapIndexed { index, ref ->
                    ref.copy(segmentId = first.id, position = index)
                }
            )
        }
        first.id
    }

    /**
     * Merges the selected clips (which may be non-adjacent) into one clip spanning from the
     * earliest selected start to the latest selected end. Every clip in between — recorded or
     * not — is overwritten and removed; only the selected clips contribute categories/notes
     * (or just the chosen [sourceId] when categories differ).
     */
    override suspend fun mergeSegments(
        ids: List<String>,
        sourceId: String?,
        nowMillis: Long,
    ): Boolean = db.withTransaction {
        val distinctIds = ids.distinct()
        if (distinctIds.size < 2) return@withTransaction false
        val segments = dao.getSegments().sortedBy { it.startMillis }
        // Resolve each selected id to an interval: stored clips by id, virtual gaps by their
        // encoded range (they carry no content).
        val resolved = distinctIds.map { id ->
            segments.firstOrNull { it.id == id }?.let { MergeItem(it.id, it.startMillis, it.endMillis, it) }
                ?: run {
                    val gap = parseVirtualGap(id) ?: return@withTransaction false
                    MergeItem(id, gap.first, gap.second, null)
                }
        }.sortedBy { it.start }
        if (resolved.any { it.end == null }) return@withTransaction false
        val first = resolved.first()
        val last = resolved.last()
        val lastEnd = last.end!!
        // Anything stored that overlaps the merged span must be closed (no live clip inside).
        val covered = segments.filter { it.startMillis < lastEnd && it.endOr(nowMillis) > first.start }
        if (covered.any { it.endMillis == null }) return@withTransaction false

        val mergedRefs = LinkedHashMap<String, SegmentEventEntity>()
        val mergedNotes = ArrayList<String>()
        if (sourceId != null) {
            // Different types: keep the single category + note chosen in the dialog.
            val source = resolved.firstOrNull { it.id == sourceId } ?: return@withTransaction false
            if (source.stored != null) {
                val refs = dao.getSegmentRefs(source.id).sortedBy { it.position }
                if (validateRecordedContent(refs.map { it.eventId }, source.stored.note) != null) {
                    return@withTransaction false
                }
                refs.forEach { mergedRefs.putIfAbsent(it.eventId, it) }
                source.stored.note.trim().takeIf { it.isNotEmpty() }?.let { mergedNotes.add(it) }
            } else if (validateRecordedContent(emptyList(), "") != null) {
                return@withTransaction false
            }
        } else {
            // Same type: no dialog — combine the selected clips' categories and notes in time
            // order. Unselected clips inside the span are overwritten (their data is dropped).
            for (item in resolved) {
                if (item.stored == null) continue
                dao.getSegmentRefs(item.id).sortedBy { it.position }
                    .forEach { mergedRefs.putIfAbsent(it.eventId, it) }
                val trimmed = item.stored.note.trim()
                if (trimmed.isNotEmpty() && trimmed !in mergedNotes) mergedNotes.add(trimmed)
            }
            if (validateRecordedContent(mergedRefs.keys.toList(), mergedNotes.joinToString("\n")) != null) {
                return@withTransaction false
            }
        }

        // The survivor is the earliest selected interval; if it was virtual, insert it now so
        // the merged result has a real row.
        val survivorId = first.id
        val survivorRow = first.stored ?: SegmentEntity(
            id = survivorId,
            startMillis = first.start,
            endMillis = lastEnd,
            note = "",
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
        if (first.stored == null) dao.insertSegment(survivorRow)
        dao.updateSegment(
            survivorRow.copy(
                startMillis = first.start,
                endMillis = lastEnd,
                note = mergedNotes.joinToString("\n"),
                updatedAt = nowMillis,
            )
        )
        dao.clearSegmentEvents(survivorId)
        if (mergedRefs.isNotEmpty()) {
            dao.insertSegmentEvents(
                mergedRefs.values.mapIndexed { index, ref ->
                    ref.copy(segmentId = survivorId, position = index)
                },
            )
        }
        for (other in covered) {
            if (other.id == survivorId) continue
            dao.clearSegmentEvents(other.id)
            dao.deleteSegment(other.id)
        }
        true
    }

    private data class MergeItem(
        val id: String,
        val start: Long,
        val end: Long?,
        val stored: SegmentEntity?,
    )

    /** A fresh "待编辑" id that never collides with an existing clip (ids are unique keys). */
    private suspend fun nextPendingEditId(start: Long, end: Long): String {
        var id = pendingEditId(start, end)
        while (dao.getSegment(id) != null) id = pendingEditId(start, end) + "-" + UUID.randomUUID()
        return id
    }

    /** Removes the record from each clip but keeps its time slot as a "待编辑" clip. */
    override suspend fun clearSegments(ids: List<String>, nowMillis: Long): Int = db.withTransaction {
        var count = 0
        for (id in ids.distinct()) {
            val segment = dao.getSegment(id) ?: continue
            if (segment.endMillis == null) continue
            dao.clearSegmentEvents(id)
            val end = segment.endMillis
            // Re-key the clip as a "待编辑" one so clearing is distinguishable from uncovered
            // "（空）" time; the range is unchanged.
            dao.deleteSegment(id)
            dao.insertSegment(
                SegmentEntity(
                    id = nextPendingEditId(segment.startMillis, end),
                    startMillis = segment.startMillis,
                    endMillis = end,
                    note = "",
                    createdAt = segment.createdAt,
                    updatedAt = nowMillis,
                )
            )
            count++
        }
        count
    }

    override suspend fun deleteSegments(ids: List<String>): Int = db.withTransaction {
        var count = 0
        for (id in ids.distinct()) {
            val segment = dao.getSegment(id) ?: continue
            if (segment.endMillis == null) continue
            dao.clearSegmentEvents(id)
            dao.deleteSegment(id)
            count++
        }
        count
    }

    suspend fun setEvents(ids: List<String>, eventIds: List<String>, nowMillis: Long): Int =
        db.withTransaction {
            var count = 0
            for (id in ids.distinct()) {
                val segment = dao.getSegment(id) ?: continue
                replaceEvents(id, eventIds)
                dao.updateSegment(segment.copy(updatedAt = nowMillis))
                count++
            }
            count
        }

    suspend fun setNotes(ids: List<String>, note: String, nowMillis: Long): Int =
        db.withTransaction {
            var count = 0
            for (id in ids.distinct()) {
                val segment = dao.getSegment(id) ?: continue
                dao.updateSegment(segment.copy(note = note, updatedAt = nowMillis))
                count++
            }
            count
        }

    override suspend fun upsertEventType(event: EventType): String? = db.withTransaction {
        val name = event.name.trim()
        if (name.isEmpty()) return@withTransaction "名称不能为空"
        // Independent tags: the caller's colour is the tag's own colour (defaults to a soft
        // neutral when adding a brand-new tag with no colour picked yet).
        val color = if (event.colorArgb != 0L) event.colorArgb else 0xFF94A3B8L
        val existing = dao.getEventTypeById(event.id)
        if (existing != null) {
            dao.updateEventType(
                existing.copy(
                    name = name,
                    colorArgb = color,
                    groupId = event.groupId,
                    iconKey = event.iconKey,
                    tagsCsv = "",
                    hidden = false,
                )
            )
        } else {
            val sort = if (event.sortOrder >= 0) event.sortOrder else dao.maxEventTypeSortOrder() + 1
            dao.insertEventTypes(
                listOf(
                    EventTypeEntity(
                        id = event.id,
                        name = name,
                        colorArgb = color,
                        iconKey = event.iconKey,
                        sortOrder = sort,
                        builtin = false,
                        groupId = event.groupId,
                        tagsCsv = "",
                        hidden = false,
                    )
                )
            )
        }
        null
    }

    /** Persist the user's custom tag order as contiguous sortOrder values. */
    suspend fun reorderEventTypes(orderedIds: List<String>) = db.withTransaction {
        orderedIds.forEachIndexed { index, id ->
            val entity = dao.getEventTypeById(id) ?: return@forEachIndexed
            if (entity.sortOrder != index) dao.updateEventType(entity.copy(sortOrder = index))
        }
    }

    /** Soft-deletes a category for future selection only; history keeps its id → name/colour. */
    override suspend fun hideEventType(id: String): Boolean = db.withTransaction {
        if (dao.getEventTypeById(id) == null) return@withTransaction false
        dao.hideEventType(id)
        true
    }

    /**
     * Materializes a virtual gap: inserts exactly one closed segment for [startMillis, endMillis],
     * leaving the rest of the day virtual. Rejects overlaps with any stored segment.
     */
    override suspend fun insertDaySegment(
        startMillis: Long,
        endMillis: Long,
        eventIds: List<String>,
        note: String,
        nowMillis: Long,
    ): String? = db.withTransaction {
        val contentError = validateRecordedContent(eventIds, note)
        if (contentError != null) return@withTransaction contentError
        if (endMillis - startMillis < MIN_SEGMENT_DURATION_MS) return@withTransaction "时间段太短"
        val overlaps = dao.getSegments().any { existing ->
            val end = existing.endOr(nowMillis)
            startMillis < end && endMillis > existing.startMillis
        }
        if (overlaps) return@withTransaction "该时间段已有记录，请刷新后再试"
        val id = "dayfill-${startMillis}-${endMillis}"
        dao.insertSegment(
            SegmentEntity(
                id = id,
                startMillis = startMillis,
                endMillis = endMillis,
                note = note.trim(),
                createdAt = nowMillis,
                updatedAt = nowMillis,
            )
        )
        replaceEvents(id, eventIds)
        null
    }

    override suspend fun createClip(
        startMillis: Long,
        endMillis: Long,
        eventIds: List<String>,
        note: String,
        nowMillis: Long,
    ): String? = createClips(
        listOf(ClipSaveEntry(startMillis, endMillis, eventIds, note.trim())),
        nowMillis,
    )

    /** One Room transaction for a whole complementary run, so a partial save is impossible. */
    override suspend fun createClips(
        entries: List<ClipSaveEntry>,
        nowMillis: Long,
    ): String? = db.withTransaction {
        if (entries.isEmpty()) return@withTransaction null
        val ordered = entries.sortedBy { it.startMillis }
        for (entry in ordered) {
            val contentError = validateRecordedContent(entry.eventIds, entry.note)
            if (contentError != null) return@withTransaction contentError
            if (entry.endMillis - entry.startMillis < MIN_SEGMENT_DURATION_MS) {
                return@withTransaction "时间段不能为空"
            }
        }
        for (i in 1 until ordered.size) {
            if (ordered[i].startMillis < ordered[i - 1].endMillis) {
                return@withTransaction "时间段之间不能重叠"
            }
        }
        var current = dao.getSegments().map {
            TimeSegment(it.id, it.startMillis, it.endMillis, emptyList(), it.note, it.createdAt, it.updatedAt)
        }
        for (entry in ordered) {
            val plan = planCreateClip(
                segments = current,
                startMillis = entry.startMillis,
                endMillis = entry.endMillis,
                eventIds = entry.eventIds,
                note = entry.note.trim(),
                nowMillis = nowMillis,
                newId = "clip-${UUID.randomUUID()}",
                newLiveId = "live-${UUID.randomUUID()}",
            ) ?: return@withTransaction "该时间段已有记录，请调整起止时间"
            plan.liveToDeleteId?.let { id ->
                dao.clearSegmentEvents(id)
                dao.deleteSegment(id)
            }
            plan.liveToClose?.let { s ->
                dao.updateSegment(SegmentEntity(s.id, s.startMillis, s.endMillis, s.note, s.createdAt, s.updatedAt))
            }
            val created = plan.created
            dao.insertSegment(
                SegmentEntity(created.id, created.startMillis, created.endMillis, created.note, created.createdAt, created.updatedAt)
            )
            replaceEvents(created.id, created.eventIds)
            plan.newLive?.let { s ->
                dao.insertSegment(SegmentEntity(s.id, s.startMillis, s.endMillis, s.note, s.createdAt, s.updatedAt))
            }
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
        null
    }

    private suspend fun replaceEvents(segmentId: String, eventIds: List<String>) {
        val validIds = dao.getEventTypes().map { it.id }.toSet()
        val snapshots = snapshotMap()
        val cleaned = eventIds.filter { it in validIds }.distinct()
        dao.clearSegmentEvents(segmentId)
        if (cleaned.isNotEmpty()) {
            dao.insertSegmentEvents(
                cleaned.mapIndexed { index, eventId ->
                    val snap = snapshots[eventId]
                    SegmentEventEntity(
                        segmentId = segmentId,
                        eventId = eventId,
                        position = index,
                        name = snap?.name.orEmpty(),
                        colorArgb = snap?.colorArgb ?: 0L,
                        iconKey = snap?.iconKey.orEmpty(),
                    )
                }
            )
        }
    }

    private suspend fun snapshotMap(): Map<String, EventSnapshot> =
        dao.getAllEventTypes().associate { entity ->
            entity.id to EventSnapshot(entity.id, entity.name, entity.colorArgb, entity.iconKey)
        }
}

private fun SegmentEventEntity.toSnapshot(fallback: EventType?): EventSnapshot = EventSnapshot(
    id = eventId,
    name = name.ifEmpty { fallback?.name.orEmpty() },
    colorArgb = colorArgb.takeIf { it != 0L } ?: fallback?.colorArgb ?: 0xFF94A3B8L,
    iconKey = iconKey.ifEmpty { fallback?.iconKey.orEmpty() },
)

private fun SegmentEntity.endOr(nowMillis: Long): Long = endMillis ?: nowMillis

private fun SegmentEntity.toTimeSegment(): TimeSegment = TimeSegment(
    id = id,
    startMillis = startMillis,
    endMillis = endMillis,
    eventIds = emptyList(),
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private const val KEY_FAMILY_COLORS_V1 = "family_colors_v1"
private const val KEY_LIVE_FUTURE_FIX_V1 = "live_future_fix_v1"

private fun EventTypeEntity.toDomain(): EventType = EventType(
    id = id,
    name = name,
    colorArgb = colorArgb,
    iconKey = iconKey,
    sortOrder = sortOrder,
    builtin = builtin,
    groupId = groupId,
    hidden = hidden,
)

private fun EventType.toEntity(): EventTypeEntity = EventTypeEntity(
    id = id,
    name = name,
    colorArgb = colorArgb,
    iconKey = iconKey,
    sortOrder = sortOrder,
    builtin = builtin,
    groupId = groupId,
    tagsCsv = "",
    hidden = hidden,
)
