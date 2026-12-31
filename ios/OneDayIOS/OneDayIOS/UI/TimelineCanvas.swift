import SwiftUI
import UIKit
import Combine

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
    var currentNowMillis: Int64 = 0
    var currentNowMinute: Float = 0
    private var initialized = false
    private var motionCancellable: AnyCancellable?

    var verticalInsetPx: Float { 14 }
    var railWidthPx: Float { 92 }
    var railLineX: Float { railWidthPx - 4 }
    var chipLeftPx: Float { railWidthPx + 16 }
    var usableHeightPx: Float { max(1, Float(viewportSize.height) - 2 * verticalInsetPx) }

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
        let fit = usableHeightPx / 1440.0
        if baseFitPxPerMinute == 0 { baseFitPxPerMinute = fit }
        if !initialized {
            initialized = true
            pxPerMinute = fit
            // Preserve the initial "now" framing at 68% of the viewport (Android default).
            scrollY = initialMinute * fit - usableHeightPx * 0.68
            isFollowing = false
        } else {
            pxPerMinute = pxPerMinute.clamped(to: stops.first!...stops.last!)
        }
        syncNow(nowMillis)
    }

    func syncNow(_ nowMillis: Int64) {
        currentNowMillis = nowMillis
        currentNowMinute = Float(nowMillis - anchorMillis) / 60_000
        redMinutes = Int(currentNowMinute.rounded())
        updateNowVisibility()
    }

    private func updateNowVisibility() {
        let y = yForMinute(currentNowMinute)
        nowVisible = y >= verticalInsetPx + 2 && y <= Float(viewportSize.height) - verticalInsetPx - 2
    }

    /// Stops any running fling / goToNow animation. Android cancels flingJob at the start of
    /// every gesture; without this, an implicit SwiftUI animation keeps writing scrollY and
    /// fights the fingers, producing sudden position jumps.
    func cancelMotion() {
        motionCancellable?.cancel()
        motionCancellable = nil
    }

    private func animateScroll(to target: Float, duration: TimeInterval) {
        cancelMotion()
        let from = scrollY
        let start = Date()
        motionCancellable = Timer.publish(every: 1.0 / 60.0, on: .main, in: .common)
            .autoconnect()
            .sink { [weak self] now in
                guard let self = self else { return }
                let p = min(1, now.timeIntervalSince(start) / duration)
                let eased = 1 - pow(1 - p, 3)
                self.scrollY = from + (target - from) * Float(eased)
                self.updateNowVisibility()
                if p >= 1 { self.cancelMotion() }
            }
    }

    func goToNow(_ nowMillis: Int64) {
        syncNow(nowMillis)
        isFollowing = true
        let target = Float(viewportSize.height) * 0.68
        let dest = currentNowMinute * pxPerMinute - (target - verticalInsetPx)
        animateScroll(to: dest, duration: 0.28)
    }

    func autoFollow(_ nowMillis: Int64) {
        syncNow(nowMillis)
        guard isFollowing, motionCancellable == nil, pxPerMinute > stops.first! + 0.01 else { return }
        let limit = Float(viewportSize.height) - verticalInsetPx - 10
        let y = yForMinute(currentNowMinute)
        if y > limit { scrollY += y - limit; updateNowVisibility() }
    }

    /// Unbounded pan, matching Android TimelineController.panByPixels.
    func panByPixels(_ dy: Float) {
        guard initialized, pxPerMinute > 0 else { return }
        cancelMotion()
        isFollowing = false
        scrollY -= dy
        updateNowVisibility()
    }

    /// Focal-point invariant matching Android TimelineController.onPinch:
    /// [anchorCentroid] is the CENTROID OF THE PREVIOUS FRAME (Compose calculateCentroid(useCurrent=false))
    /// and [panY] is this frame's centroid delta. Using the current centroid here as well would
    /// subtract panY twice and make the content drift/jump continuously during pinch.
    func onPinch(anchorCentroid: CGPoint, panY: CGFloat, zoom: CGFloat) {
        guard initialized, pxPerMinute > 0, zoom > 0 else { return }
        cancelMotion()
        isFollowing = false
        let oldScale = pxPerMinute
        let contentY = scrollY + (Float(anchorCentroid.y) - verticalInsetPx)
        let anchorTime = contentY / oldScale
        let newScale = (oldScale * Float(zoom)).clamped(to: stops.first!...stops.last!)
        pxPerMinute = newScale
        scrollY = anchorTime * newScale - (Float(anchorCentroid.y) - verticalInsetPx) - Float(panY)
        updateNowVisibility()
    }

    /// Natural decay fling matching Android exponentialDecay(frictionMultiplier = 1.1).
    func fling(velocityY: Float) {
        guard initialized, abs(velocityY) > 40 else { return }
        isFollowing = false
        let target = scrollY - velocityY * 0.18
        animateScroll(to: target, duration: 0.34)
    }

    func zoom(factor: Float, focusY: Float) {
        guard initialized else { return }
        cancelMotion()
        let minScale = frozenNow == nil ? stops.first! : baseFitPxPerMinute
        let maxScale = stops.last!
        let contentMinute = minuteForY(focusY)
        let next = (pxPerMinute * factor).clamped(to: minScale...maxScale)
        pxPerMinute = next
        scrollY = contentMinute * next - (focusY - verticalInsetPx)
        isFollowing = false
        updateNowVisibility()
    }

    func zoomToStop(_ index: Int, focusY: Float = 0) {
        let s = stops
        guard !s.isEmpty else { return }
        cancelMotion()
        let target = s[index.clamped(to: 0...(s.count - 1))]
        let contentMinute = minuteForY(focusY)
        pxPerMinute = target
        scrollY = contentMinute * target - (focusY - verticalInsetPx)
        updateNowVisibility()
    }

    /// Finest natural step whose pixel spacing is at least [minGap], or 0 if none fits.
    /// Mirrors Android TimelineController.finestStep (returns 0 to disable second ticks).
    private func finestStep(_ pxPerUnit: Float, _ candidates: [Int], minGap: Float) -> Int {
        guard pxPerUnit > 0 else { return 0 }
        for step in candidates where Float(step) * pxPerUnit >= minGap { return step }
        return 0
    }

    func tickSteps() -> (Int, Int, Int, Int) {
        let ppm = pxPerMinute
        let minuteStep = finestStep(ppm, minuteSteps, minGap: minTickGapPx)
        let labelStep = finestStep(ppm, minuteSteps, minGap: minLabelGapPx)
        let pps = ppm / 60
        let secondStep = finestStep(pps, secondSteps, minGap: minTickGapPx)
        let secondLabelStep = finestStep(pps, secondSteps, minGap: minLabelGapPx)
        return (minuteStep > 0 ? minuteStep : minuteSteps.last!,
                labelStep > 0 ? labelStep : minuteSteps.last!,
                secondStep, secondLabelStep)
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

    private var nowMillis: Int64 { controller.frozenNow ?? state.nowMillis }

    private func visibleClips() -> [DayClip] {
        let range = controller.visibleRange(nowMillis: nowMillis)
        return clipsForRangeWithGaps(segments, from: range.0, to: range.1,
                                     nowMillis: nowMillis, anchorMillis: controller.anchorMillis)
    }

    var body: some View {
        TimelineDrawView(
            controller: controller, zone: zone, segments: segments, events: events,
            nowMillis: nowMillis, hideLiveChip: hideLiveChip, searchTokens: searchTokens,
            hitIds: hitIds, selectedIds: selectedIds, isEditing: isEditing
        )
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(OneDayColors.background)
        .overlay(
            TimelineGestureHost(
                controller: controller,
                clips: visibleClips,
                onTap: onTap,
                onLongPress: onLongPress
            )
        )
        .onGeometryChange(for: CGSize.self, of: { $0.size }, action: { size in
            controller.onSizeChanged(size, initialMinute: initialMinute, nowMillis: nowMillis)
            if minZoomFit { controller.zoomToStop(0, focusY: Float(size.height) / 2) }
        })
        .onReceive(Timer.publish(every: 1, on: .main, in: .common).autoconnect()) { _ in
            controller.autoFollow(nowMillis)
        }
    }
}

/// UIKit gesture host: replaces SwiftUI DragGesture/@State whose updated values are not
/// visible to consecutive onChanged frames (caused jitter / broken drag and pinch).
private struct TimelineGestureHost: UIViewRepresentable {
    @ObservedObject var controller: TimelineController
    let clips: () -> [DayClip]
    let onTap: (DayClip) -> Void
    let onLongPress: (DayClip) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(controller: controller, clips: clips, onTap: onTap, onLongPress: onLongPress)
    }

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.backgroundColor = .clear
        view.isUserInteractionEnabled = true
        let c = context.coordinator

        let pan = UIPanGestureRecognizer(target: c, action: #selector(Coordinator.handlePan(_:)))
        pan.minimumNumberOfTouches = 1
        pan.maximumNumberOfTouches = 1
        pan.delegate = c
        view.addGestureRecognizer(pan)
        c.pan = pan

        let pinch = UIPinchGestureRecognizer(target: c, action: #selector(Coordinator.handlePinch(_:)))
        pinch.delegate = c
        view.addGestureRecognizer(pinch)
        c.pinch = pinch

        let tap = UITapGestureRecognizer(target: c, action: #selector(Coordinator.handleTap(_:)))
        tap.delegate = c
        view.addGestureRecognizer(tap)
        c.tap = tap

        let long = UILongPressGestureRecognizer(target: c, action: #selector(Coordinator.handleLongPress(_:)))
        long.minimumPressDuration = 0.45
        long.allowableMovement = 8
        long.delegate = c
        view.addGestureRecognizer(long)
        c.longPress = long

        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        context.coordinator.controller = controller
        context.coordinator.clips = clips
        context.coordinator.onTap = onTap
        context.coordinator.onLongPress = onLongPress
    }

    @MainActor
    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var controller: TimelineController
        var clips: () -> [DayClip]
        var onTap: (DayClip) -> Void
        var onLongPress: (DayClip) -> Void
        weak var pan: UIPanGestureRecognizer?
        weak var pinch: UIPinchGestureRecognizer?
        weak var tap: UITapGestureRecognizer?
        weak var longPress: UILongPressGestureRecognizer?
        private var lastPanY: CGFloat = 0
        private var lastPinchCentroid: CGPoint = .zero
        private var lastPinchScale: CGFloat = 1
        private var pinchActive = false
        private var rebasePanAfterPinch = false
        private var longPressed = false
        private var panned = false

        init(controller: TimelineController, clips: @escaping () -> [DayClip],
             onTap: @escaping (DayClip) -> Void, onLongPress: @escaping (DayClip) -> Void) {
            self.controller = controller
            self.clips = clips
            self.onTap = onTap
            self.onLongPress = onLongPress
        }

        func gestureRecognizer(_ g: UIGestureRecognizer,
                               shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
            true
        }

        @objc func handlePan(_ g: UIPanGestureRecognizer) {
            guard let view = g.view else { return }
            let y = g.translation(in: view).y
            switch g.state {
            case .began:
                lastPanY = y
                panned = false
            case .changed:
                // Android rebaseSingleAfterPinch: when the second finger lifts, the surviving
                // finger jumps from the two-finger centroid to its own position. Skip that first
                // delta instead of shoving the whole timeline.
                if rebasePanAfterPinch {
                    lastPanY = y
                    rebasePanAfterPinch = false
                    return
                }
                guard !pinchActive else { lastPanY = y; return }
                let dy = y - lastPanY
                lastPanY = y
                // Android detectTapGestures uses a touch slop (~8dp). A 0.1pt threshold
                // turned every tap's micro-jitter into a pan and swallowed the tap.
                if !panned && abs(y) <= 6 { break }
                panned = true
                controller.panByPixels(Float(dy))
            case .ended, .cancelled:
                let vy = Float(g.velocity(in: view).y)
                if panned && !pinchActive { controller.fling(velocityY: vy) }
            default: break
            }
        }

        @objc func handlePinch(_ g: UIPinchGestureRecognizer) {
            guard let view = g.view else { return }
            switch g.state {
            case .began:
                controller.cancelMotion()
                pinchActive = true
                lastPinchCentroid = g.location(in: view)
                lastPinchScale = max(0.001, g.scale)
            case .changed:
                let centroid = g.location(in: view)
                let panY = centroid.y - lastPinchCentroid.y
                let factor = g.scale / lastPinchScale
                controller.onPinch(anchorCentroid: lastPinchCentroid, panY: panY, zoom: factor)
                lastPinchCentroid = centroid
                lastPinchScale = max(0.001, g.scale)
            case .ended, .cancelled:
                pinchActive = false
                rebasePanAfterPinch = true
            default: break
            }
        }

        private func hitClip(at point: CGPoint) -> DayClip? {
            clips().first { clip in
                let y1 = CGFloat(controller.yForMillis(clip.visibleStart))
                let y2 = CGFloat(controller.yForMillis(clip.visibleEnd))
                let height = y2 - y1
                let isBlank = isVirtualGap(clip.segment.id) || clip.segment.isPendingEdit
                let hitHalf: CGFloat = isBlank || isVirtualFuture(clip.segment.id) ? 20 : 1
                let top = height >= hitHalf * 2 ? y1 : (y1 + y2) / 2 - hitHalf
                let bottom = height >= hitHalf * 2 ? y2 : (y1 + y2) / 2 + hitHalf
                return point.y >= top && point.y <= bottom &&
                       point.x >= CGFloat(controller.chipLeftPx) - 4
            }
        }

        @objc func handleTap(_ g: UITapGestureRecognizer) {
            guard g.state == .ended, let view = g.view else { return }
            let wasPanned = panned
            panned = false
            guard !pinchActive, !longPressed, !wasPanned else { return }
            if let hit = hitClip(at: g.location(in: view)) { onTap(hit) }
        }

        @objc func handleLongPress(_ g: UILongPressGestureRecognizer) {
            guard !pinchActive, let view = g.view else { return }
            switch g.state {
            case .began:
                longPressed = true
                if let hit = hitClip(at: g.location(in: view)) { onLongPress(hit) }
            case .ended, .cancelled:
                longPressed = false
            default: break
            }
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
        // Read controller state during body evaluation so SwiftUI invalidates the Canvas
        // on every pan / zoom / now tick, not only on geometry changes.
        let timelineState = (controller.scrollY, controller.pxPerMinute,
                             controller.currentNowMinute, controller.anchorMillis,
                             controller.frozenNow, controller.viewportSize)
        Canvas { context, size in
            _ = timelineState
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

            // Ticks & labels (spacing-driven). Start on a multiple of tickStep exactly like
            // Android TimelineCanvas.kt (floorDiv(minMinute, tickStep) * tickStep). Starting
            // at an arbitrary visible minute made every `% mStep` / `% mLabel` test fail,
            // so ticks and time labels flickered in and out while scrolling.
            let (mStep, mLabel, sStep, sLabel) = controller.tickSteps()
            let minMinute = floorDiv(from - controller.anchorMillis, MINUTE_MS)
            let maxMinute = floorDiv(to - controller.anchorMillis, MINUTE_MS) + 1
            var tick = floorDiv(minMinute, Int64(mStep)) * Int64(mStep)
            let today = dateComponents(nowMillis, zone)
            var guardCount = 0
            while tick <= maxMinute && guardCount < 4000 {
                guardCount += 1
                let y = controller.yForMinute(Float(tick))
                if y >= inset - 4 && y <= h - inset + 4 {
                    let minuteOfDay = ((tick % Int64(DAY_MINUTES)) + Int64(DAY_MINUTES)) % Int64(DAY_MINUTES)
                    let isMidnight = minuteOfDay == 0
                    let wholeHour = tick % 60 == 0
                    let labeled = tick % Int64(mLabel) == 0
                    let emphasized = mLabel >= 60 ? labeled : wholeHour
                    let tickW: Float = emphasized ? 10 : 6.5
                    let lineW: Float = emphasized ? 1.8 : 1.4
                    let lineColor = isMidnight ? OneDayColors.primary :
                        (emphasized ? OneDayColors.axisTick : OneDayColors.axisTick.opacity(0.85))
                    context.stroke(Path { p in
                        p.move(to: CGPoint(x: CGFloat(railX - tickW), y: CGFloat(y)))
                        p.addLine(to: CGPoint(x: CGFloat(railX), y: CGFloat(y)))
                    }, with: .color(lineColor), lineWidth: CGFloat(lineW))
                    if labeled {
                        let label: String
                        let ink: Color
                        if isMidnight {
                            let tickDate = dateComponents(controller.anchorMillis + tick * MINUTE_MS, zone)
                            label = axisDateLabel(tickDate, today: today).text
                            ink = OneDayColors.primary
                        } else {
                            label = String(format: "%02d:%02d", Int(minuteOfDay / 60), Int(minuteOfDay % 60))
                            ink = OneDayColors.axisText
                        }
                        if let text = context.resolveText(
                            at: CGPoint(x: CGFloat(railX - 12), y: CGFloat(y)),
                            text: label, font: .system(size: 10, weight: .medium),
                            color: ink, anchor: .trailing) {
                            context.draw(text, at: CGPoint(x: CGFloat(railX - 12), y: CGFloat(y)), anchor: .trailing)
                        }
                    }
                    // Full-width faint guide on the hour
                    if wholeHour {
                        context.stroke(Path { p in
                            p.move(to: CGPoint(x: CGFloat(railX), y: CGFloat(y)))
                            p.addLine(to: CGPoint(x: CGFloat(w), y: CGFloat(y)))
                        }, with: .color(OneDayColors.hairline), lineWidth: 0.6)
                    }
                    // Seconds subdivisions when zoomed far in (disabled when sStep == 0)
                    if sStep > 0 && sStep < 60 {
                        let base = controller.anchorMillis + tick * MINUTE_MS
                        var sec = 0
                        while sec < 60 {
                            let sy = controller.yForMillis(base + Int64(sec) * 1000)
                            if sy >= inset && sy <= h - inset && sec % 60 != 0 {
                                let secLabeled = sec % sLabel == 0
                                context.stroke(Path { p in
                                    p.move(to: CGPoint(x: CGFloat(railX - (secLabeled ? 5 : 3)), y: CGFloat(sy)))
                                    p.addLine(to: CGPoint(x: CGFloat(railX), y: CGFloat(sy)))
                                }, with: .color(OneDayColors.axisTick.opacity(secLabeled ? 0.8 : 0.45)),
                                   lineWidth: 0.8)
                                if secLabeled && sec > 0 {
                                    if let secText = context.resolveText(
                                        at: CGPoint(x: CGFloat(railX - 12), y: CGFloat(sy)),
                                        text: "\(sec)s", font: .system(size: 10, weight: .medium),
                                        color: OneDayColors.axisTick, anchor: .trailing) {
                                        context.draw(secText, at: CGPoint(x: CGFloat(railX - 12), y: CGFloat(sy)), anchor: .trailing)
                                    }
                                }
                            }
                            sec += sStep
                        }
                    }
                }
                tick += Int64(mStep)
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
                let seg = clip.segment
                // Future time stays visually blank (Android: no virtual chip), but the
                // gesture host keeps a tap target so future time can still be pre-recorded.
                if isVirtualFuture(seg.id) { continue }
                let y1 = controller.yForMillis(clip.visibleStart)
                let y2 = controller.yForMillis(clip.visibleEnd)
                let height = y2 - y1
                if height < 1 { continue }
                let rect = CGRect(x: CGFloat(left), y: CGFloat(y1 + 1),
                                  width: CGFloat(max(20, w - left - 10)), height: CGFloat(max(2, height - 2)))
                let category = seg.displayEvent(eventsById)
                let isVirtual = isVirtualGap(seg.id)
                let isPending = !clip.isLive && (
                    seg.isPendingEdit ||
                    category?.id == PENDING_EVENT_ID && seg.note.isEmpty ||
                    (category == nil && seg.note.isEmpty)
                )
                let pendingEdit = !clip.isLive && (isVirtual || isPending)
                let isHit = !searchTokens.isEmpty && hitIds.contains(seg.id)
                let isDimmed = !searchTokens.isEmpty && !isHit
                let isSelected = selectedIds.contains(seg.id)

                // Unified "待编辑" (Android): translucent grey body + dashed border, no solid chip.
                if pendingEdit && searchTokens.isEmpty {
                    let bodyRect = rect.insetBy(dx: 0, dy: min(0.8, max(0, (rect.height - 0.2) / 2)))
                    let path = Path(roundedRect: bodyRect, cornerRadius: min(13, bodyRect.height / 2))
                    context.fill(path, with: .color(OneDayColors.undefinedFill.opacity(0.38)))
                    let dashPath = dashedRectPath(bodyRect.insetBy(dx: 0.6, dy: 0.6), dash: 6, gap: 5)
                    context.stroke(dashPath, with: .color(OneDayColors.undefinedBorder.opacity(0.78)),
                                   lineWidth: 1.1)
                    if isSelected {
                        context.stroke(path, with: .color(OneDayColors.selection), lineWidth: 2)
                    }
                    let realHeight = Float(seg.endOr(nowMillis) - seg.startMillis) / 60_000 * ppm
                    if realHeight >= 12 && height >= 28 {
                        let x = CGFloat(left + 10)
                        let y = CGFloat(y1 + 6)
                        let ink = OneDayColors.undefinedText.opacity(0.72)
                        if let t = context.resolveText(at: CGPoint(x: x, y: y), text: "待编辑",
                                                       font: .system(size: 12, weight: .bold),
                                                       color: ink, anchor: .topLeading) {
                            context.draw(t, at: CGPoint(x: x, y: y), anchor: .topLeading)
                        }
                        if let t = context.resolveText(
                            at: CGPoint(x: x, y: y + 17),
                            text: "\(formatHm(seg.startMillis, zone)) – \(formatHm(seg.endOr(nowMillis), zone))",
                            font: .system(size: 10.5, weight: .medium), color: ink, anchor: .topLeading) {
                            context.draw(t, at: CGPoint(x: x, y: y + 17), anchor: .topLeading)
                        }
                    }
                    continue
                }

                var fill: Color
                var ink: Color
                if seg.isLive {
                    fill = OneDayColors.liveFill
                    ink = OneDayColors.liveText
                } else if let cat = category {
                    fill = Color(argb: cat.colorArgb)
                    ink = bulkInk(cat.colorArgb)
                } else {
                    fill = OneDayColors.pendingEditFill
                    ink = OneDayColors.pendingEditText
                }
                if isDimmed { fill = fill.opacity(0.34); ink = OneDayColors.inkSoft.opacity(0.9) }

                let path = Path(roundedRect: rect, cornerRadius: 10)
                context.fill(path, with: .color(fill))
                let strokeColor: Color = isSelected ? OneDayColors.selection :
                    (isHit ? (searchTokens.isEmpty ? OneDayColors.primary : OneDayColors.sun) :
                        (seg.isLive ? OneDayColors.liveBorder : .clear))
                if strokeColor != .clear {
                    context.stroke(path, with: .color(strokeColor),
                                   lineWidth: isSelected || isHit ? 2 : 1)
                }

                // Chip content when tall enough
                if height >= 24 && !(hideLiveChip && seg.isLive) {
                    let title = seg.isLive ? "进行中" : (category?.name ?? (seg.note.isEmpty ? "待编辑" : ""))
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
                    // Android live chip pulses a green recording dot in the top-left corner.
                    if seg.isLive && height >= 24 {
                        context.fill(Path(ellipseIn: CGRect(x: CGFloat(left + 10), y: CGFloat(y1 + height - 11),
                                                           width: 6, height: 6)),
                                     with: .color(OneDayColors.liveDot))
                    }
                }
            }

            // NOW marker: Sun pill on the left rail at the live instant + leader line (Android exact).
            let liveY = controller.yForMinute(controller.currentNowMinute)
            if controller.frozenNow == nil && liveY >= -20 && liveY <= h + 20 {
                let pillLeft: Float = 6
                let pillH: Float = 18
                let pillW: Float = 44
                let pillRight = pillLeft + pillW
                if pillRight < railX {
                    context.stroke(Path { p in
                        p.move(to: CGPoint(x: CGFloat(pillRight - 2), y: CGFloat(liveY)))
                        p.addLine(to: CGPoint(x: CGFloat(railX), y: CGFloat(liveY)))
                    }, with: .color(OneDayColors.sun.opacity(0.85)), lineWidth: 1.5)
                }
                let pillRect = CGRect(x: CGFloat(pillLeft), y: CGFloat(liveY - pillH / 2),
                                      width: CGFloat(pillW), height: CGFloat(pillH))
                context.fill(Path(roundedRect: pillRect, cornerRadius: CGFloat(pillH / 2)),
                             with: .color(OneDayColors.sun))
                context.fill(Path(ellipseIn: CGRect(x: CGFloat(pillLeft + 6), y: CGFloat(liveY - 2.5),
                                                   width: 5, height: 5)), with: .color(OneDayColors.ink))
                if let t = context.resolveText(at: CGPoint(x: CGFloat(pillLeft + 16), y: CGFloat(liveY)),
                                               text: "NOW", font: .system(size: 10, weight: .heavy),
                                               color: OneDayColors.ink, anchor: .leading) {
                    context.draw(t, at: CGPoint(x: CGFloat(pillLeft + 16), y: CGFloat(liveY)), anchor: .leading)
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

/// Dashed rectangle outline (Android PathEffect.dashPathEffect 6dp / 5dp), built from
/// plain line segments because SwiftUI GraphicsContext.stroke has no dash parameter.
private func dashedRectPath(_ rect: CGRect, dash: CGFloat, gap: CGFloat) -> Path {
    var path = Path()
    let edges = [
        (CGPoint(x: rect.minX, y: rect.minY), CGPoint(x: rect.maxX, y: rect.minY)),
        (CGPoint(x: rect.maxX, y: rect.minY), CGPoint(x: rect.maxX, y: rect.maxY)),
        (CGPoint(x: rect.maxX, y: rect.maxY), CGPoint(x: rect.minX, y: rect.maxY)),
        (CGPoint(x: rect.minX, y: rect.maxY), CGPoint(x: rect.minX, y: rect.minY)),
    ]
    for (a, b) in edges {
        let dx = b.x - a.x, dy = b.y - a.y
        let len = hypot(dx, dy)
        guard len > 0 else { continue }
        var t: CGFloat = 0
        while t < len {
            let end = min(t + dash, len)
            path.move(to: CGPoint(x: a.x + dx * (t / len), y: a.y + dy * (t / len)))
            path.addLine(to: CGPoint(x: a.x + dx * (end / len), y: a.y + dy * (end / len)))
            t += dash + gap
        }
    }
    return path
}
