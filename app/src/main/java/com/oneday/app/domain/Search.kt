package com.oneday.app.domain

/** One matching clip on the timeline; hits are ordered oldest → newest (same as the vertical axis). */
data class SearchHit(
    val segmentId: String,
    val startMillis: Long,
    val endMillis: Long,
)

private val SEARCH_TOKEN_SPLIT = Regex("\\s+")

/** Whitespace-separated lowercase tokens; every token must match (AND). */
fun searchTokens(raw: String): List<String> =
    raw.trim().lowercase().split(SEARCH_TOKEN_SPLIT).filter { it.isNotEmpty() }

/**
 * Pure in-memory search over each clip's note and its display category names.
 * Uses [TimeSegment.displayEvents] so frozen snapshots are searched (a clip found under the
 * category's historical name stays searchable after a rename). Virtual slots never match.
 */
fun searchTimeline(
    segments: List<TimeSegment>,
    events: List<EventType>,
    query: String,
    nowMillis: Long,
): List<SearchHit> {
    val tokens = searchTokens(query)
    if (tokens.isEmpty()) return emptyList()
    val eventById = events.associateBy { it.id }
    val hits = ArrayList<SearchHit>()
    for (segment in segments) {
        if (isVirtualGap(segment.id)) continue
        // The in-progress clip is not a finished record: it is hidden in search mode.
        if (segment.isLive) continue
        val names = segment.displayEvents(eventById).joinToString(" ") { it.name }
        val haystack = (segment.note + "\n" + names).lowercase()
        if (tokens.all { haystack.contains(it) }) {
            hits.add(SearchHit(segment.id, segment.startMillis, segment.endOr(nowMillis)))
        }
    }
    hits.sortBy { it.startMillis }
    return hits
}
