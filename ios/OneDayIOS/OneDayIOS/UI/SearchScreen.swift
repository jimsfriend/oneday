import SwiftUI

/// Standalone SearchRoute: frozen timeline with hit highlighting, i/n navigation, no dock.
struct SearchScreen: View {
    @ObservedObject var state: AppState
    @StateObject private var controller = TimelineController()
    @State private var query = ""
    @State private var hitIndex = 0
    @FocusState private var focused: Bool

    private var hits: [SearchHit] {
        searchTimeline(state.timeline.segments, state.timeline.events,
                       query: query, nowMillis: state.nowMillis)
    }
    private var tokens: [String] { searchTokens(query) }
    private var hitIds: Set<String> { Set(hits.map { $0.segmentId }) }

    var body: some View {
        VStack(spacing: 0) {
            SearchHeader(
                query: $query, focused: $focused,
                count: hits.count, index: $hitIndex,
                onBack: { state.pop() },
                onStep: { step in
                    guard !hits.isEmpty else { return }
                    hitIndex = (hitIndex + step + hits.count) % hits.count
                    if let hit = hits[safe: hitIndex] {
                        controller.scrollY = controller.yForMillis(hit.startMillis) - 120
                    }
                }
            )
            .background(OneDayColors.sheet)

            TimelineCanvasView(
                state: state, controller: controller, zone: state.zone,
                segments: state.timeline.segments, events: state.timeline.events,
                hideLiveChip: true, searchTokens: tokens, hitIds: hitIds,
                initialMinute: 0, minZoomFit: true,
                onTap: { clip in
                    guard hitIds.contains(clip.segment.id) else { return }
                    guard let seg = state.timeline.segments.first(where: { $0.id == clip.segment.id }) else { return }
                    state.openEditor(seg)
                },
                onLongPress: { _ in }
            )
        }
        .background(OneDayColors.background)
        .onAppear {
            let today = ODDate.today(in: state.zone)
            controller.anchorMillis = dayStartMillis(today, state.zone)
            controller.frozenNow = dayStartMillis(today, state.zone)
        }
    }
}

private struct SearchHeader: View {
    @Binding var query: String
    @FocusState.Binding var focused: Bool
    let count: Int
    @Binding var index: Int
    let onBack: () -> Void
    let onStep: (Int) -> Void

    var body: some View {
        HStack(spacing: 8) {
            Button(action: onBack) {
                Image(systemName: "chevron.left")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(OneDayColors.ink)
                    .frame(width: 34, height: 34)
            }
            HStack(spacing: 6) {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(OneDayColors.muted)
                TextField("搜索备注或分类…", text: $query)
                    .font(.system(size: 14))
                    .focused($focused)
                    .submitLabel(.search)
                if !query.isEmpty {
                    Button { query = "" } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundStyle(OneDayColors.muted)
                    }
                }
            }
            .padding(.horizontal, 10)
            .frame(height: 38)
            .background(OneDayColors.field)
            .clipShape(RoundedRectangle(cornerRadius: 11))

            if !query.isEmpty {
                Text(count == 0 ? "无命中" : "\(min(index + 1, count))/\(count)")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(OneDayColors.muted)
                Button { onStep(-1) } label: {
                    Image(systemName: "chevron.up").font(.system(size: 14, weight: .bold))
                        .foregroundStyle(OneDayColors.primary).frame(width: 26, height: 32)
                }
                Button { onStep(1) } label: {
                    Image(systemName: "chevron.down").font(.system(size: 14, weight: .bold))
                        .foregroundStyle(OneDayColors.primary).frame(width: 26, height: 32)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
    }
}

extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}
