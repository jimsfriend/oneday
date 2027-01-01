import Foundation

struct SearchHit: Equatable {
    let segmentId: String
    let startMillis: Int64
    let endMillis: Int64
}

func searchTokens(_ raw: String) -> [String] {
    raw.trimmingCharacters(in: .whitespacesAndNewlines)
        .lowercased()
        .split(whereSeparator: { $0.isWhitespace })
        .map(String.init)
        .filter { !$0.isEmpty }
}

func searchTimeline(_ segments: [TimeSegment], _ events: [EventType],
                    query: String, nowMillis: Int64) -> [SearchHit] {
    let tokens = searchTokens(query)
    if tokens.isEmpty { return [] }
    let eventById = Dictionary(uniqueKeysWithValues: events.map { ($0.id, $0) })
    var hits: [SearchHit] = []
    for segment in segments {
        if isVirtualGap(segment.id) || segment.isLive { continue }
        let categoryName = segment.displayEvent(eventById)?.name ?? ""
        let haystack = "\(segment.note)\n\(categoryName)".lowercased()
        if tokens.allSatisfy { haystack.contains($0) } {
            hits.append(SearchHit(segmentId: segment.id, startMillis: segment.startMillis,
                                  endMillis: segment.endOr(nowMillis)))
        }
    }
    return hits.sorted { $0.startMillis < $1.startMillis }
}
