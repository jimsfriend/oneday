package online.playtogether.diary.domain

import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

/**
 * A user-selectable activity type shown as an icon + name + soft color.
 * [hidden] soft-deletes a category so built-in defaults never respawn.
 */
data class EventType(
    val id: String,
    val name: String,
    val colorArgb: Long,
    val iconKey: String,
    val sortOrder: Int,
    val builtin: Boolean,
    /** Semantic colour family this tag belongs to (see [EVENT_FAMILIES]). */
    val groupId: String = "other",
    val hidden: Boolean = false,
)

/** Frozen category appearance stored with each clip, so history never changes when a category is renamed, recoloured or deleted. */
data class EventSnapshot(
    val id: String,
    val name: String,
    val colorArgb: Long,
    val iconKey: String,
) {
    fun toEventType(): EventType = EventType(
        id = id,
        name = name,
        colorArgb = colorArgb,
        iconKey = iconKey,
        sortOrder = 0,
        builtin = false,
    )
}

/**
 * One clip on the continuous timeline.
 *
 * [endMillis] is null only for the single live tail clip, which keeps growing with real time.
 * All clips form one strict, gap-free partition from the tracking start to "now".
 * Every clip carries exactly one category ([eventId]) referencing the [EventType] table;
 * [eventSnapshot] keeps a copy of the category's name/colour/icon only as a fallback in case
 * that category is later removed, so display always follows current category settings.
 */
data class TimeSegment(
    val id: String,
    val startMillis: Long,
    val endMillis: Long?,
    val eventId: String? = null,
    val note: String,
    val createdAt: Long,
    val updatedAt: Long,
    val eventSnapshot: EventSnapshot? = null,
) {
    val isLive: Boolean get() = endMillis == null

    fun endOr(nowMillis: Long): Long = endMillis ?: nowMillis

    /** Category for display: live [EventType] table first, frozen snapshot only as fallback. */
    fun displayEvent(fallback: Map<String, EventType> = emptyMap()): EventType? =
        eventId?.let(fallback::get) ?: eventSnapshot?.toEventType()
}

/** A segment clipped to the visible 00:00-24:00 window of one calendar day. */
data class DayClip(
    val segment: TimeSegment,
    val visibleStart: Long,
    val visibleEnd: Long,
    val isLive: Boolean,
    val clippedStart: Boolean,
    val clippedEnd: Boolean,
)

/** In-memory preview while dragging a boundary. Kept for the domain math. */
data class BoundaryDrag(
    val segmentId: String,
    val moveStart: Boolean,
    val boundaryAt: Long,
    /** True after finger lift: keep geometry until the store reflects the new boundary, hide the bubble. */
    val committed: Boolean = false,
)

/**
 * Snapshot observed by the Today screen.
 * [events] contains hidden categories too so historical chips keep their original name/colour;
 * selection grids filter `!hidden` before offering categories for new records.
 */
data class TimelineData(
    val segments: List<TimeSegment> = emptyList(),
    val events: List<EventType> = DEFAULT_EVENTS,
)

/** One contiguous piece produced by splitting a chip in the edit sheet. */
data class ClipSaveEntry(
    val startMillis: Long,
    val endMillis: Long,
    val eventId: String?,
    val note: String,
)

/** One atomic commit from the clip edit sheet: either single-clip fields or [entries]. */
data class ClipSaveRequest(
    val eventId: String? = null,
    val note: String = "",
    val trimStart: Long? = null,
    val trimEnd: Long? = null,
    val splitAt: Long? = null,
    val entries: List<ClipSaveEntry>? = null,
)

/**
 * Storage boundary shared by the Android (Room) and desktop (in-memory) builds.
 * Every mutation must keep the timeline a gap-free partition ending in exactly one live clip.
 */
interface TimelineStore {
    val timeline: Flow<TimelineData>

    suspend fun ensureInitialized(nowMillis: Long, zone: ZoneId)

    suspend fun confirmCut(
        liveId: String,
        newLiveId: String,
        cutAt: Long,
        eventId: String?,
        note: String,
        nowMillis: Long,
    ): Boolean

    /**
     * Applies event types, note and start/end together.
     * Returns null on success, or a user-facing Chinese error message.
     */
    suspend fun editSegment(
        segmentId: String,
        eventId: String?,
        note: String,
        newStart: Long,
        newEnd: Long?,
        nowMillis: Long,
        zone: ZoneId,
    ): String?

    suspend fun splitSegment(segmentId: String, at: Long, newId: String, nowMillis: Long): Boolean

    /**
     * Rewrites one chip's category, note and its own [newStart, newEnd) range without moving
     * any neighbour. The range must stay inside the clip's original span, so shrinking leaves
     * the freed time uncovered (rendered as "未记录" ghosts) and can never overlap another clip.
     * For the live tail (endMillis == null): a null [newEnd] keeps it live (only its start may
     * move); a non-null [newEnd] before "now" closes it at [newEnd] and starts a fresh empty
     * live tail at [nowMillis] so recording keeps counting. Returns null or a Chinese error.
     */
    suspend fun editClipRange(
        segmentId: String,
        eventId: String?,
        note: String,
        newStart: Long,
        newEnd: Long?,
        nowMillis: Long,
    ): String?

    /**
     * Atomically replaces one closed clip (or one virtual gap identified by [segmentId]) with
     * [entries], which must be contiguous, gap-free, each >= 1 minute, and together cover
     * exactly [newStart, newEnd). Adjacent clips' boundaries are adjusted to keep the global
     * partition gap-free. Returns null on success, or a Chinese error message.
     */
    suspend fun replaceSegmentsInRange(
        segmentId: String,
        newStart: Long,
        newEnd: Long,
        entries: List<ClipSaveEntry>,
        nowMillis: Long,
    ): String?

    /**
     * Trims a clip's start and/or end by dragging its handles. Neighbours are never moved:
     * each boundary is clamped between the adjacent real clip's edge and this clip's own far
     * edge (kept >= 1 min), so shrinking leaves blank uncovered time and expanding can only
     * consume blank gaps. Returns null on success, or a user-facing Chinese error.
     * Both values are absolute millis; null = unchanged.
     */
    suspend fun trimSegment(
        segmentId: String,
        newStart: Long?,
        newEnd: Long?,
        nowMillis: Long,
    ): String?

    suspend fun clearSegments(ids: List<String>, nowMillis: Long): Int

    /**
     * Deletes real clips together with their categories/notes, leaving their intervals
     * uncovered (rendered as blank, backfillable time). The live tail cannot be deleted.
     * Returns the number of deleted clips.
     */
    suspend fun deleteSegments(ids: List<String>): Int

    /**
     * Merges a run of selected clips into one clip. The earliest clip's id survives and the span
     * runs from the earliest start to the latest end, so any unrecorded gap between the selected
     * clips is covered. Any unrecorded clips (empty real segments or virtual gaps) between
     * the selected ones are covered by the merge; another recorded clip in between is not.
     *
     * [sourceId] (one of [ids]) picks the single category and note to keep, used when the clips
     * have different types and the user must choose. Null means "same type (or all blank)":
     * keep that category and combine every note (deduplicated, in time order) automatically.
     * Returns false unless at least two selected clips form a valid run.
     */
    suspend fun mergeSegments(ids: List<String>, sourceId: String?, nowMillis: Long): Boolean

    /**
     * Materializes one virtual gap on a blank day into a real segment with [eventId]/[note].
     * Other gaps on that day stay virtual (still visible and editable). Each day is independent:
     * no neighbour in another day is touched. Returns null on success, or a Chinese error.
     */
    suspend fun insertDaySegment(
        startMillis: Long,
        endMillis: Long,
        eventId: String?,
        note: String,
        nowMillis: Long,
    ): String?

    /**
     * Unified add: materializes one clip on any user-chosen [startMillis, endMillis) interval
     * (past backfill, present capture, or future pre-record), adjusting the live tail around it
     * without ever overlapping an existing clip. Returns null on success, or a Chinese error.
     */
    suspend fun createClip(
        startMillis: Long,
        endMillis: Long,
        eventId: String?,
        note: String,
        nowMillis: Long,
    ): String?

    /**
     * Atomically creates a series of non-overlapping clips from [entries] (ordered by start),
     * adjusting the live tail around them. Returns null on success, or a Chinese error message.
     */
    suspend fun createClips(
        entries: List<ClipSaveEntry>,
        nowMillis: Long,
    ): String?

    /** Creates or updates a category. Returns null on success. */
    suspend fun upsertEventType(event: EventType): String?

    /** Soft-deletes a category from future selection; historical clips keep their name/colour. */
    suspend fun hideEventType(id: String): Boolean

    /** Restores built-in categories' default colours by stable id. Returns the number changed. */
    suspend fun resetDefaultEventColors(): Int = 0
}
