import SwiftUI

/// Port of TimelineController.kt: spacing-driven ticks, 12 zoom stops, focal-point pinch zoom.
@MainActor
final class TimelineController: ObservableObject {
    let stopMultipliers: [Float] = [0.15, 0.3, 0.6, 1, 1.38, 2.2, 4.3, 12, 36, 96, 192, 384]
    let minuteSteps = [1, 2, 5, 10, 15, 30, 60, 120, 240, 720]
    let secondSteps = [1, 2, 5, 10, 15, 30]
    let minTickGapPx: Float = 10
    let minLabelGapPx: Float = 22

    @Published var pxPerMinute: Float = 1
    @Published var scrollY: Float = 0
    @Published var viewportSize = CGSize.zero
    @Published var redMinutes: Int = 0
    @Published var nowVisible: Bool = true
    @Published var isFollowing: Bool = false

    var anchorMillis: Int64 = 0
    var baseFitPxPerMinute: Float = 0
    var frozenNow: Int64? = nil
    private var initialized = false
    private var lastScaleForStops: [Float] = []

    var verticalInsetPx: Float { 14 }
    var railWidthPx: Float { 92 }
    var railLineX: Float { railWidthPx - 4 }
    var chipLeftPx: Float { railWidthPx + 16 }
    var usableHeightPx: Float { Float(viewportSize.height) - 2 * verticalInsetPx }

    var stops: [Float] {
        let fit = max(0.4, baseFitPxPerMinute)
        return stopMultipliers.map { fit * $0 }
    }

    func yForMinute(_ minute: Float) -> Float {
        verticalInsetPx + minute * pxPerMinute - scrollY
    }
    func yForMillis(_ millis: Int64) -> Float {
        yForMinute(Float(millis - anchorMillis) / 60_000)
    }
    func minuteForY(_ y: Float) -> Float {
        (scrollY + (y - verticalInsetPx)) / pxPerMinute
    }
    func millisForY(_ y: Float) -> Int64 {
        anchorMillis + Int64((minuteForY(y) * 60_000).rounded())
    }
    func visibleRange(nowMillis: Int64) -> (Int64, Int64) {
        let from = millisForY(-60)
        let to = millisForY(Float(viewportSize.height) + 60)
        return (min(from, nowMillis), max(to, nowMillis))
    }

    func onSizeChanged(_ size: CGSize, initialMinute: Float, nowMillis: Int64) {
        viewportSize = size
        guard size.height > 0 else { return }
        let fit = Float(size.height - 28) / 1440.0
        if baseFitPxPerMinute == 0 { baseFitPxPerMinute = fit }
        if !initialized {
            initialized = true
            pxPerMinute = fit
            // Position initialMinute at 68% of the viewport (Android default).
            scrollY = initialMinute * fit - (Float(size.height) * 0.68 - verticalInsetPx)
        }
        syncNow(nowMillis)
    }

    func syncNow(_ nowMillis: Int64) {
        let minute = Float(nowMillis - anchorMillis) / 60_000
        redMinutes = Int(minute.rounded())
        let y = yForMinute(minute)
        nowVisible = y >= verticalInsetPx && y <= Float(viewportSize.height) - verticalInsetPx
    }

    func goToNow(_ nowMillis: Int64) {
        isFollowing = true
        let minute = Float(nowMillis - anchorMillis) / 60_000
        let target = Float(viewportSize.height) * 0.68
        scrollY = minute * pxPerMinute - (target - verticalInsetPx)
        syncNow(nowMillis)
    }

    func autoFollow(_ nowMillis: Int64) {
        syncNow(nowMillis)
        guard isFollowing, pxPerMinute > stops.first! + 0.01 else { return }
        let minute = Float(nowMillis - anchorMillis) / 60_000
        let limit = Float(viewportSize.height) - verticalInsetPx - 10
        let y = yForMinute(minute)
        if y > limit { scrollY += y - limit }
    }

    func panByPixels(_ dy: Float) {
        isFollowing = false
        scrollY = max(-verticalInsetPx - 40,
                      min(scrollY - dy, Float(DAY_MINUTES) * pxPerMinute + verticalInsetPx - Float(viewportSize.height) + 40))
    }

    func zoom(factor: Float, focusY: Float) {
        let minScale = frozenNow == nil ? stops.first! : baseFitPxPerMinute
        let maxScale = stops.last!
        let contentMinute = minuteForY(focusY)
        let next = (pxPerMinute * factor).clamped(to: minScale...maxScale)
        pxPerMinute = next
        scrollY = contentMinute * next - (focusY - verticalInsetPx)
        isFollowing = false
    }

    func zoomToStop(_ index: Int, focusY: Float = 0) {
        let s = stops
        guard !s.isEmpty else { return }
        let target = s[index.clamped(to: 0...(s.count - 1))]
        let contentMinute = minuteForY(focusY)
        pxPerMinute = target
        scrollY = contentMinute * target - (focusY - verticalInsetPx)
    }

    func levelIndex() -> Int {
        var best = 0, diff = Float.greatestFiniteMagnitude
        for (i, s) in stops.enumerated() {
            let d = abs(log(s / pxPerMinute))
            if d < diff { diff = d; best = i }
        }
        return best
    }

    private func finestStep(_ pxPerUnit: Float, _ candidates: [Int], minGap: Float) -> Int {
        for step in candidates where Float(step) * pxPerUnit >= minGap { return step }
        return candidates.last ?? 1
    }

    func tickSteps() -> (Int, Int, Int, Int) {
        let ppm = pxPerMinute
        let minuteStep = finestStep(ppm, minuteSteps, minGap: minTickGapPx)
        let labelStep = finestStep(ppm, minuteSteps, minGap: minLabelGapPx)
        let pps = ppm / 60
        let secondStep = finestStep(pps, secondSteps, minGap: minTickGapPx)
        let secondLabelStep = finestStep(pps, secondSteps, minGap: minLabelGapPx)
        return (minuteStep, labelStep, secondStep, secondLabelStep)
    }
}

/// SwiftUI Canvas rendering of the continuous timeline (TodayTimeline / SearchRoute shared).
struct TimelineCanvasView: View {
    @ObservedObject var state: AppState
    @ObservedObject var controller: TimelineController
    var zone: TimeZone
    var segments: [TimeSegment]
    var events: [EventType]
    var hideLiveChip: Bool = false
    var searchTokens: [String] = []
    var hitIds: Set<String> = []
    var selectedIds: Set<String> = []
    var isEditing: Bool = false
    var initialMinute: Float = 0
    var minZoomFit: Bool = false
    var onTap: (DayClip) -> Void
    var onLongPress: (DayClip) -> Void

    @State private var dragStart: CGPoint? = nil
    @State private var dragScrollY: Float = 0
    @State private var dragStartTime: Date? = nil
    @State private var pinchScale: CGFloat = 1
    @State private var pinchFocusY: CGFloat = 0

    private var nowMillis: Int64 { controller.frozenNow ?? state.nowMillis }

    var body: some View {
        TimelineDrawView(
            controller: controller, zone: zone, segments: segments, events: events,
            nowMillis: nowMillis, hideLiveChip: hideLiveChip, searchTokens: searchTokens,
            hitIds: hitIds, selectedIds: selectedIds, isEditing: isEditing
        )
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(OneDayColors.background)
        .onGeometryChange(for: CGSize.self, of: { $0.size }, action: { size in
            controller.onSizeChanged(size, initialMinute: initialMinute, nowMillis: nowMillis)
            if minZoomFit { controller.zoomToStop(0, focusY: Float(size.height) / 2) }
        })
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    if dragStart == nil {
                        dragStart = value.startLocation
                        dragScrollY = controller.scrollY
                        dragStartTime = Date()
                    }
                    let dy = Float(value.location.y - (dragStart?.y ?? value.startLocation.y))
                    controller.scrollY = dragScrollY - dy
                    controller.isFollowing = false
                }
                .onEnded { value in
                    let dist = value.location.y - (dragStart?.y ?? value.startLocation.y)
                    let duration = max(0.05, Date().timeIntervalSince(dragStartTime ?? Date()))
                    let velocity = Float(dist / duration)
                    let minScroll = -controller.verticalInsetPx - 40
                    let maxScroll = Float(DAY_MINUTES) * controller.pxPerMinute
                        + controller.verticalInsetPx - controller.usableHeightPx + 40
                    controller.scrollY = (dragScrollY - Float(dist)).clamped(to: minScroll...maxScroll)
                    // Simple fling decay over 0.35s.
                    let target = (controller.scrollY - velocity * 0.16).clamped(to: minScroll...maxScroll)
                    withAnimation(.easeOut(duration: 0.32)) { controller.scrollY = target }
                    dragStart = nil
                    // Tap / long press hit test when movement is small.
                    if abs(dist) < 8 {
                        let clips = clipsForRangeWithGaps(segments, from: controller.visibleRange(nowMillis: nowMillis).0,
                                                          to: controller.visibleRange(nowMillis: nowMillis).1,
                                                          nowMillis: nowMillis, anchorMillis: controller.anchorMillis)
                        if let hit = clips.first(where: {
                            CGFloat(controller.yForMillis($0.visibleStart)) <= value.location.y &&
                            CGFloat(controller.yForMillis($0.visibleEnd)) >= value.location.y &&
                            value.location.x >= CGFloat(controller.chipLeftPx)
                        }) {
                            if duration > 0.45 { onLongPress(hit) }
                            else { onTap(hit) }
                        }
                    }
                }
        )
        .simultaneousGesture(
            MagnificationGesture()
                .onChanged { scale in
                    let delta = Float(scale / pinchScale)
                    controller.zoom(factor: delta, focusY: Float(pinchFocusY))
                    pinchScale = scale
                }
                .onEnded { _ in pinchScale = 1 }
        )
        .onReceive(Timer.publish(every: 1, on: .main, in: .common).autoconnect()) { _ in
            controller.autoFollow(nowMillis)
        }
    }
}

private struct TimelineDrawView: View {
    @ObservedObject var controller: TimelineController
    let zone: TimeZone
    let segments: [TimeSegment]
    let events: [EventType]
    let nowMillis: Int64
    let hideLiveChip: Bool
    let searchTokens: [String]
    let hitIds: Set<String>
    let selectedIds: Set<String>
    let isEditing: Bool

    var body: some View {
        Canvas { context, size in
            let w = Float(size.width), h = Float(size.height)
            let inset = controller.verticalInsetPx
            let railX = controller.railLineX
            let left = controller.chipLeftPx
            let ppm = controller.pxPerMinute
            let from = controller.millisForY(-40)
            let to = controller.millisForY(h + 40)

            // Background rail strip
            context.fill(Path(CGRect(x: 0, y: 0, width: Double(railX), height: Double(h))),
                         with: .color(OneDayColors.background))

            // Ticks & labels (spacing-driven)
            let (mStep, mLabel, sStep, sLabel) = controller.tickSteps()
            let startMinute = floor(Double(from - controller.anchorMillis) / 60_000)
            let endMinute = ceil(Double(to - controller.anchorMillis) / 60_000)
            var minute = Int(startMinute)
            var guardCount = 0
            while minute <= Int(endMinute) && guardCount < 4000 {
                guardCount += 1
                let y = controller.yForMinute(Float(minute))
                if y >= inset - 4 && y <= h - inset + 4 {
                    let isLabel = (minute % mLabel == 0)
                    let isTick = (minute % mStep == 0)
                    let tickW: Float = isLabel ? 11 : 6
                    let lineColor = isLabel ? OneDayColors.axisLine : OneDayColors.hairline
                    context.stroke(Path { p in
                        p.move(to: CGPoint(x: CGFloat(railX - tickW), y: CGFloat(y)))
                        p.addLine(to: CGPoint(x: CGFloat(railX), y: CGFloat(y)))
                    }, with: .color(lineColor), lineWidth: 1)
                    if isLabel, let text = context.resolveText(
                        at: CGPoint(x: CGFloat(railX - 14), y: CGFloat(y)),
                        text: String(format: "%02d:%02d", (minute / 60) % 24, minute % 60),
                        font: .system(size: 10, weight: .medium), color: OneDayColors.axisText,
                        anchor: .trailing) {
                        context.draw(text, at: CGPoint(x: CGFloat(railX - 14), y: CGFloat(y)), anchor: .trailing)
                    }
                    // Full-width faint guide on the hour
                    if minute % 60 == 0 {
                        context.stroke(Path { p in
                            p.move(to: CGPoint(x: CGFloat(railX), y: CGFloat(y)))
                            p.addLine(to: CGPoint(x: CGFloat(w), y: CGFloat(y)))
                        }, with: .color(OneDayColors.hairline), lineWidth: 0.6)
                    }
                    // Seconds subdivisions when zoomed far in
                    if ppm > 60 && sStep < 60 {
                        let base = controller.anchorMillis + Int64(minute) * MINUTE_MS
                        var sec = 0
                        while sec < 60 {
                            let sy = controller.yForMillis(base + Int64(sec) * 1000)
                            if sy >= inset && sy <= h - inset && sec % sStep == 0 {
                                context.stroke(Path { p in
                                    p.move(to: CGPoint(x: CGFloat(railX - 4), y: CGFloat(sy)))
                                    p.addLine(to: CGPoint(x: CGFloat(railX), y: CGFloat(sy)))
                                }, with: .color(OneDayColors.axisTick), lineWidth: 0.8)
                                if sec % sLabel == 0 && sec > 0 {
                                    if let secText = context.resolveText(
                                        at: CGPoint(x: CGFloat(railX - 14), y: CGFloat(sy)),
                                        text: "\(sec)s", font: .system(size: 10, weight: .medium),
                                        color: OneDayColors.axisText, anchor: .trailing) {
                                        context.draw(secText, at: CGPoint(x: CGFloat(railX - 14), y: CGFloat(sy)), anchor: .trailing)
                                    }
                                }
                            }
                            sec += sStep
                        }
                    }
                }
                minute += mStep > 0 ? mStep : 1
            }

            // Vertical rail line
            context.stroke(Path { p in
                p.move(to: CGPoint(x: CGFloat(railX), y: 0))
                p.addLine(to: CGPoint(x: CGFloat(railX), y: CGFloat(h)))
            }, with: .color(OneDayColors.axisLine), lineWidth: 1)

            // Clips + virtual slots
            let clips = clipsForRangeWithGaps(segments, from: from, to: to,
                                              nowMillis: nowMillis, anchorMillis: controller.anchorMillis)
            let eventsById = Dictionary(uniqueKeysWithValues: events.map { ($0.id, $0) })
            for clip in clips {
                let y1 = controller.yForMillis(clip.visibleStart)
                let y2 = controller.yForMillis(clip.visibleEnd)
                let height = y2 - y1
                if height < 1 { continue }
                let rect = CGRect(x: CGFloat(left), y: CGFloat(y1 + 1),
                                  width: CGFloat(max(20, w - left - 10)), height: CGFloat(max(2, height - 2)))
                let seg = clip.segment
                let category = seg.displayEvent(eventsById)
                let isVirtual = isVirtualGap(seg.id)
                let isPending = seg.isPendingEdit
                let isHit = !searchTokens.isEmpty && hitIds.contains(seg.id)
                let isDimmed = !searchTokens.isEmpty && !isHit
                let isSelected = selectedIds.contains(seg.id)

                var fill: Color
                var ink: Color
                if isVirtual || isPending {
                    fill = isPending ? OneDayColors.pendingEditFill : OneDayColors.undefinedFill
                    ink = isPending ? OneDayColors.pendingEditText : OneDayColors.undefinedText
                } else if seg.isLive {
                    fill = OneDayColors.liveFill
                    ink = OneDayColors.liveText
                } else if let cat = category {
                    fill = Color(argb: cat.colorArgb)
                    ink = bulkInk(cat.colorArgb)
                } else {
                    fill = OneDayColors.undefinedFill
                    ink = OneDayColors.undefinedText
                }
                if isDimmed { fill = fill.opacity(0.34); ink = OneDayColors.inkSoft.opacity(0.9) }

                let path = Path(roundedRect: rect, cornerRadius: 10)
                context.fill(path, with: .color(fill))
                let strokeColor: Color = isSelected ? OneDayColors.selection :
                    (isHit ? (searchTokens.isEmpty ? OneDayColors.primary : OneDayColors.sun) :
                        (isVirtual || isPending ? (isPending ? Color(hex: 0xFF9B5CF6) : OneDayColors.undefinedBorder) :
                            (seg.isLive ? OneDayColors.liveBorder : .clear)))
                if strokeColor != .clear {
                    context.stroke(path, with: .color(strokeColor),
                                   lineWidth: isSelected || isHit ? 2 : 1)
                }
                if isPending || isVirtual {
                    context.stroke(path, with: .color(OneDayColors.undefinedBorder), lineWidth: 0.8)
                }

                // Chip content when tall enough
                if height >= 24 && !isVirtual && !(hideLiveChip && seg.isLive) {
                    let title = seg.isLive ? "进行中" : (category?.name ?? (seg.note.isEmpty ? "未记录" : ""))
                    let note = seg.note.isEmpty ? "" : seg.note
                    let duration = formatCompactDuration(seg.endOr(nowMillis) - seg.startMillis)
                    let x = CGFloat(left + 10)
                    let y = CGFloat(y1 + (height >= 44 ? 7 : 3))
                    if let t = context.resolveText(at: CGPoint(x: x, y: y), text: title,
                                                   font: .system(size: 12, weight: .bold),
                                                   color: ink, anchor: .topLeading) {
                        context.draw(t, at: CGPoint(x: x, y: y), anchor: .topLeading)
                    }
                    if height >= 44 && !note.isEmpty {
                        if let t = context.resolveText(at: CGPoint(x: x, y: y + 17), text: note,
                                                       font: .system(size: 11, weight: .regular),
                                                       color: ink.opacity(0.85), anchor: .topLeading) {
                            context.draw(t, at: CGPoint(x: x, y: y + 17), anchor: .topLeading)
                        }
                    }
                    if let t = context.resolveText(
                        at: CGPoint(x: CGFloat(w - 18), y: y), text: duration,
                        font: .system(size: 10.5, weight: .semibold), color: ink.opacity(0.8),
                        anchor: .topTrailing) {
                        context.draw(t, at: CGPoint(x: CGFloat(w - 18), y: y), anchor: .topTrailing)
                    }
                } else if isVirtual && height >= 28 && searchTokens.isEmpty {
                    if let t = context.resolveText(at: CGPoint(x: CGFloat(left + 10), y: CGFloat(y1 + 6)),
                                                   text: "（空）", font: .system(size: 11, weight: .medium),
                                                   color: OneDayColors.undefinedText, anchor: .topLeading) {
                        context.draw(t, at: CGPoint(x: CGFloat(left + 10), y: CGFloat(y1 + 6)), anchor: .topLeading)
                    }
                }
            }

            // NOW red line + dot
            let nowY = controller.yForMillis(nowMillis)
            if nowY >= inset - 20 && nowY <= h - inset + 20 {
                context.stroke(Path { p in
                    p.move(to: CGPoint(x: 0, y: CGFloat(nowY)))
                    p.addLine(to: CGPoint(x: CGFloat(w), y: CGFloat(nowY)))
                }, with: .color(OneDayColors.red), lineWidth: 1.4)
                context.fill(Path(ellipseIn: CGRect(x: CGFloat(railX - 4), y: CGFloat(nowY - 4),
                                                   width: 8, height: 8)), with: .color(OneDayColors.red))
                // NOW capsule at bottom-left of the timeline
                let pill = "NOW \(formatHm(nowMillis, zone))"
                let pillRect = CGRect(x: 8, y: CGFloat(h - 30), width: 78, height: 20)
                context.fill(Path(roundedRect: pillRect, cornerRadius: 10), with: .color(OneDayColors.red))
                if let t = context.resolveText(at: CGPoint(x: pillRect.midX, y: pillRect.midY),
                                               text: pill, font: .system(size: 10, weight: .bold),
                                               color: .white, anchor: .center) {
                    context.draw(t, at: CGPoint(x: pillRect.midX, y: pillRect.midY), anchor: .center)
                }
            }
        }
    }
}

extension GraphicsContext {
    mutating func resolveText(at point: CGPoint, text: String, font: Font, color: Color,
                              anchor: UnitPoint) -> ResolvedText? {
        let t = Text(verbatim: text).font(font).foregroundColor(color)
        _ = point; _ = anchor
        return resolve(t)
    }
}
