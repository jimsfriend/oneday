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

    private let maxScrollAbs: Float = 8_000_000
    private let maxTimeOffsetMs: Int64 = 3_153_600_000_000 // ±100 years, Int64-safe

    var stops: [Float] {
        let fit = max(0.4, baseFitPxPerMinute)
        return stopMultipliers.map { fit * $0 }
    }
    private var safeMinScale: Float { min(stops[0], stops[stops.count - 1]) }
    private var safeMaxScale: Float { max(stops[0], stops[stops.count - 1]) }

    private func sanitizeScale(_ s: Float) -> Float {
        guard s.isFinite, s > 0 else { return max(0.4, baseFitPxPerMinute) }
        return s.clamped(to: safeMinScale...safeMaxScale)
    }
    private func sanitizeScroll(_ s: Float) -> Float {
        guard s.isFinite else { return 0 }
        return s.clamped(to: -maxScrollAbs...maxScrollAbs)
    }

    func yForMinute(_ minute: Float) -> Float {
        let raw = verticalInsetPx + minute * pxPerMinute - scrollY
        guard raw.isFinite else { return verticalInsetPx }
        return raw.clamped(to: -100_000...100_000)
    }
    func yForMillis(_ millis: Int64) -> Float {
        yForMinute(Float(millis - anchorMillis) / 60_000)
    }
    func minuteForY(_ y: Float) -> Float {
        guard pxPerMinute > 0 else { return 0 }
        let raw = (scrollY + (y - verticalInsetPx)) / pxPerMinute
        return raw.isFinite ? raw : 0
    }
    func millisForY(_ y: Float) -> Int64 {
        let offset = (minuteForY(y) * 60_000).rounded()
        guard offset.isFinite else { return anchorMillis }
        return anchorMillis + Int64(offset.clamped(to: Float(-maxTimeOffsetMs)...Float(maxTimeOffsetMs)))
    }
    func visibleRange(nowMillis: Int64) -> (Int64, Int64) {
        let from = millisForY(-60)
        let to = millisForY(Float(viewportSize.height) + 60)
        // When pinched far away from "now", growing the range back to nowMillis would
        // generate hundreds of virtual slots in one frame; keep the viewport range only.
        if to - from > 3 * TIMELINE_LENGTH_MS { return (from, to) }
        return (min(from, nowMillis), max(to, nowMillis))
    }

    func onSizeChanged(_ size: CGSize, initialMinute: Float, nowMillis: Int64) {
        viewportSize = size
        guard size.height > 0 else { return }
        let fit = usableHeightPx / 1440.0
        if baseFitPxPerMinute == 0 { baseFitPxPerMinute = fit }
        if !initialized {
            initialized = true
            pxPerMinute = sanitizeScale(fit)
            // Preserve the initial "now" framing at 68% of the viewport (Android default).
            scrollY = sanitizeScroll(initialMinute * fit - usableHeightPx * 0.68)
            isFollowing = false
        } else {
            pxPerMinute = sanitizeScale(pxPerMinute)
            scrollY = sanitizeScroll(scrollY)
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
                self.scrollY = self.sanitizeScroll(from + (target - from) * Float(eased))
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

    /// Android jumpToMillis: frame [millis] at [viewportFraction] of the usable viewport.
    func jumpToMillis(_ millis: Int64, viewportFraction: Float = 0) {
        guard initialized, pxPerMinute > 0 else { return }
        cancelMotion()
        let minute = Float(millis - anchorMillis) / 60_000
        scrollY = sanitizeScroll(minute * pxPerMinute - usableHeightPx * viewportFraction)
        isFollowing = false
        updateNowVisibility()
    }

    /// Android animateToMillis: glide along the continuous timeline to [millis].
    func animateToMillis(_ millis: Int64, viewportFraction: Float = 0, duration: TimeInterval = 0.28) {
        guard initialized, pxPerMinute > 0 else { return }
        cancelMotion()
        isFollowing = false
        let minute = Float(millis - anchorMillis) / 60_000
        let dest = sanitizeScroll(minute * pxPerMinute - usableHeightPx * viewportFraction)
        animateScroll(to: dest, duration: duration)
    }

    /// Android resetToDefaultScale: animate the zoom back to the day-fit baseline around centre.
    func resetToDefaultScale() {
        guard initialized, baseFitPxPerMinute > 0 else { return }
        cancelMotion()
        isFollowing = false
        let startScale = pxPerMinute
        let targetScale = sanitizeScale(baseFitPxPerMinute)
        if abs(targetScale - startScale) < 0.0001 { return }
        let centerY = Float(viewportSize.height) * 0.5
        let centerMinute = minuteForY(centerY)
        let from = Date()
        motionCancellable = Timer.publish(every: 1.0 / 60.0, on: .main, in: .common)
            .autoconnect()
            .sink { [weak self] now in
                guard let self = self else { return }
                let p = min(1, now.timeIntervalSince(from) / 0.26)
                let eased = 1 - pow(1 - p, 3)
                let scale = startScale + (targetScale - startScale) * Float(eased)
                self.pxPerMinute = self.sanitizeScale(scale)
                self.scrollY = self.sanitizeScroll(centerMinute * self.pxPerMinute - (centerY - self.verticalInsetPx))
                self.updateNowVisibility()
                if p >= 1 { self.cancelMotion() }
            }
    }

    func autoFollow(_ nowMillis: Int64, frozenAt: Int64? = nil) {
        syncNow(nowMillis)
        if frozenAt != nil { return }
        guard isFollowing, motionCancellable == nil, pxPerMinute > stops.first! + 0.01 else { return }
        let limit = Float(viewportSize.height) - verticalInsetPx - 10
        let y = yForMinute(currentNowMinute)
        if y > limit { scrollY = sanitizeScroll(scrollY + y - limit); updateNowVisibility() }
    }

    /// Unbounded pan, matching Android TimelineController.panByPixels.
    func panByPixels(_ dy: Float) {
        guard initialized, pxPerMinute > 0 else { return }
        cancelMotion()
        isFollowing = false
        scrollY = sanitizeScroll(scrollY - dy)
        updateNowVisibility()
    }

    /// Focal-point invariant matching Android TimelineController.onPinch:
    /// [anchorCentroid] is the CENTROID OF THE PREVIOUS FRAME (Compose calculateCentroid(useCurrent=false))
    /// and [panY] is this frame's centroid delta. Using the current centroid here as well would
    /// subtract panY twice and make the content drift/jump continuously during pinch.
    func onPinch(anchorCentroid: CGPoint, panY: CGFloat, zoom: CGFloat) {
        guard initialized, pxPerMinute > 0, zoom > 0, zoom.isFinite else { return }
        cancelMotion()
        isFollowing = false
        let oldScale = sanitizeScale(pxPerMinute)
        let contentY = scrollY + (Float(anchorCentroid.y) - verticalInsetPx)
        let anchorTime = contentY / oldScale
        let newScale = sanitizeScale(oldScale * Float(zoom))
        pxPerMinute = newScale
        scrollY = sanitizeScroll(anchorTime * newScale -
                                 (Float(anchorCentroid.y) - verticalInsetPx) - Float(panY))
        updateNowVisibility()
    }

    /// Natural decay fling matching Android exponentialDecay(frictionMultiplier = 1.1).
    func fling(velocityY: Float) {
        guard initialized, velocityY.isFinite, abs(velocityY) > 40 else { return }
        isFollowing = false
        let target = sanitizeScroll(scrollY - velocityY * 0.18)
        animateScroll(to: target, duration: 0.34)
    }

    func zoom(factor: Float, focusY: Float) {
        guard initialized, factor.isFinite else { return }
        cancelMotion()
        let minScale = frozenNow == nil ? safeMinScale : max(baseFitPxPerMinute, safeMinScale)
        let maxScale = safeMaxScale
        let contentMinute = minuteForY(focusY)
        let next = (pxPerMinute * factor).clamped(to: min(minScale, maxScale)...max(minScale, maxScale))
        pxPerMinute = next
        scrollY = sanitizeScroll(contentMinute * next - (focusY - verticalInsetPx))
        isFollowing = false
        updateNowVisibility()
    }

    func zoomToStop(_ index: Int, focusY: Float = 0) {
        let s = stops
        guard !s.isEmpty else { return }
        cancelMotion()
        let target = sanitizeScale(s[index.clamped(to: 0...(s.count - 1))])
        let contentMinute = minuteForY(focusY)
        pxPerMinute = target
        scrollY = sanitizeScroll(contentMinute * target - (focusY - verticalInsetPx))
        updateNowVisibility()
    }

    var isReady: Bool { initialized }

    /// Mirrors Android TimelineController.focusRange: zoom so the hit reads comfortably
    /// (at least 72pt tall) without zooming out below the day-fit baseline, then centre it.
    func focusRange(startMillis: Int64, endMillis: Int64, minHeightPt: Float = 72,
                    viewportFraction: Float = 0.5) {
        guard initialized, pxPerMinute > 0, !stops.isEmpty else { return }
        cancelMotion()
        let durationMinutes = Float(max(60_000, endMillis - startMillis)) / 60_000
        let minPpm = baseFitPxPerMinute > 0 ? baseFitPxPerMinute : stops[0]
        let lo = min(minPpm, stops[stops.count - 1])
        let hi = max(minPpm, stops[stops.count - 1])
        let targetPpm = (minHeightPt / durationMinutes).clamped(to: lo...hi)
        pxPerMinute = sanitizeScale(targetPpm)
        isFollowing = false
        let centerMillis = (startMillis + endMillis) / 2
        let centerMinute = Float(centerMillis - anchorMillis) / 60_000
        let targetY = Float(viewportSize.height) * viewportFraction
        let dest = centerMinute * pxPerMinute - (targetY - verticalInsetPx)
        animateScroll(to: sanitizeScroll(dest), duration: 0.28)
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

/// Dashed rounded-rectangle outline (Android Stroke + PathEffect.dashPathEffect 7dp / 5dp).
/// SwiftUI GraphicsContext.stroke has no dash parameter, so we emit short line segments
/// along the rounded perimeter. Shared by the timeline's live chip and the edit sheet.
func dashedRoundedRectPath(_ rect: CGRect, radius: CGFloat, dash: CGFloat, gap: CGFloat) -> Path {
    guard rect.origin.x.isFinite, rect.origin.y.isFinite,
          rect.size.width.isFinite, rect.size.height.isFinite else { return Path() }
    let w = max(2, rect.width), h = max(2, rect.height)
    let r = min(max(0, radius.isFinite ? radius : 0), min(w, h) / 2)
    let straightW = w - 2 * r
    let straightH = h - 2 * r
    let arcLen = CGFloat.pi * r / 2
    let total = 2 * straightW + 2 * straightH + 4 * arcLen
    guard total > 0, total.isFinite else { return Path() }

    func point(at s0: CGFloat) -> CGPoint {
        var s = s0.truncatingRemainder(dividingBy: total)
        if s < 0 { s += total }
        if s < straightW { return CGPoint(x: rect.minX + r + s, y: rect.minY) }
        s -= straightW
        if s < arcLen {
            let a = -Double.pi / 2 + (r > 0 ? Double(s / r) : 0)
            return CGPoint(x: rect.maxX - r + r * CGFloat(cos(a)), y: rect.minY + r + r * CGFloat(sin(a)))
        }
        s -= arcLen
        if s < straightH { return CGPoint(x: rect.maxX, y: rect.minY + r + s) }
        s -= straightH
        if s < arcLen {
            let a = r > 0 ? Double(s / r) : 0
            return CGPoint(x: rect.maxX - r + r * CGFloat(cos(a)), y: rect.maxY - r + r * CGFloat(sin(a)))
        }
        s -= arcLen
        if s < straightW { return CGPoint(x: rect.maxX - r - s, y: rect.maxY) }
        s -= straightW
        if s < arcLen {
            let a = Double.pi / 2 + (r > 0 ? Double(s / r) : 0)
            return CGPoint(x: rect.minX + r + r * CGFloat(cos(a)), y: rect.maxY - r + r * CGFloat(sin(a)))
        }
        s -= arcLen
        if s < straightH { return CGPoint(x: rect.minX, y: rect.maxY - r - s) }
        s -= straightH
        let a = Double.pi + (r > 0 ? Double(min(s, arcLen) / r) : 0)
        return CGPoint(x: rect.minX + r + r * CGFloat(cos(a)), y: rect.minY + r + r * CGFloat(sin(a)))
    }

    var path = Path()
    var s: CGFloat = 0
    // Cap sampled path points at ~2000 per outline even when a chip is very tall.
    let step: CGFloat = max(2.5, total / 2000)
    while s < total {
        let e = min(s + max(1, dash), total)
        path.move(to: point(at: s))
        var t = s + step
        while t < e {
            path.addLine(to: point(at: t))
            t += step
        }
        path.addLine(to: point(at: e))
        s = e + max(1, gap)
    }
    return path
}

/// Shared once-a-second follow tick. Creating a fresh `Timer.publish` inside `body` re-created
/// and re-subscribed the timer on every re-render (dozens of times a second while panning),
/// starving the main run loop and making buttons feel laggy.
private let CANVAS_FOLLOW_TICK = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

/// SwiftUI Canvas rendering of the continuous timeline (TodayTimeline / SearchRoute shared).
/// Deliberately does NOT observe `controller`: the inner TimelineDrawView does, so a pan/zoom
/// frame only re-renders the canvas instead of this wrapper, its gesture host and the page.
struct TimelineCanvasView: View {
    @ObservedObject var state: AppState
    let controller: TimelineController
    var zone: TimeZone
    var segments: [TimeSegment]
    var events: [EventType]
    var hideLiveChip: Bool = false
    var searchTokens: [String] = []
    var hitIds: Set<String> = []
    var activeHitId: String? = nil
    var selectedIds: Set<String> = []
    var isEditing: Bool = false
    var initialMinute: Float = 0
    var minZoomFit: Bool = false
    var onTap: (DayClip) -> Void
    var onLongPress: (DayClip) -> Void

    private var nowMillis: Int64 { controller.frozenNow ?? state.nowMillis }

    private func visibleClips() -> [DayClip] {
        let range = controller.visibleRange(nowMillis: nowMillis)
        let all = clipsForRangeWithGaps(segments, from: range.0, to: range.1,
                                        nowMillis: nowMillis, anchorMillis: controller.anchorMillis)
        // Search mode (and the search page) never exposes the in-progress clip as a hit target:
        // Android skips it with `if (isLive && (hideLiveChip || search != null)) continue`.
        if hideLiveChip || !searchTokens.isEmpty {
            return all.filter { !$0.segment.isLive }
        }
        return all
    }

    var body: some View {
        TimelineDrawView(
            controller: controller, zone: zone, segments: segments, events: events,
            nowMillis: nowMillis, hideLiveChip: hideLiveChip, searchTokens: searchTokens,
            hitIds: hitIds, activeHitId: activeHitId, selectedIds: selectedIds, isEditing: isEditing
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
        .onReceive(CANVAS_FOLLOW_TICK) { _ in
            controller.autoFollow(nowMillis)
        }
    }
}

/// Direct UITouch tracker: one source of truth for 1-finger pan and 2-finger pinch,
/// mirroring Android's awaitPointerEvent loop. UIPinchGestureRecognizer.scale combined
/// with a simultaneous UIPanGestureRecognizer delivered inconsistent centroid / scale
/// frames when fingers landed or lifted, which caused occasional jumps during pinch.
private struct TimelineGestureHost: UIViewRepresentable {
    let controller: TimelineController
    let clips: () -> [DayClip]
    let onTap: (DayClip) -> Void
    let onLongPress: (DayClip) -> Void

    func makeUIView(context: Context) -> TimelineTouchView {
        let view = TimelineTouchView()
        view.controller = controller
        view.clips = clips
        view.onTap = onTap
        view.onLongPress = onLongPress
        return view
    }

    func updateUIView(_ uiView: TimelineTouchView, context: Context) {
        uiView.controller = controller
        uiView.clips = clips
        uiView.onTap = onTap
        uiView.onLongPress = onLongPress
    }
}

@MainActor
private final class TimelineTouchView: UIView {
    weak var controller: TimelineController?
    var clips: () -> [DayClip] = { [] }
    var onTap: (DayClip) -> Void = { _ in }
    var onLongPress: (DayClip) -> Void = { _ in }

    /// Rebuilt from event.allTouches on EVERY touch frame, mirroring Compose's awaitPointerEvent
    /// (which always reports all active pointers). Caching only the touches in the current
    /// callback left stationary/moved fingers with stale coordinates for one frame, producing
    /// intermittent centroid & span jumps during pinch + drag.
    private var points: [Int: CGPoint] = [:]
    private var touchOrder: [Int] = []
    private var lastCentroid: CGPoint = .zero
    private var lastSpan: CGFloat = 1
    private var lastSingle: CGPoint = .zero
    private var lastMoveTime = Date()
    private var lastVelocityY: CGFloat = 0
    private var downPoint: CGPoint = .zero
    private var skipSingleRebase = false
    private var settleTwoFinger = false
    private var gestureActive = false
    private var panning = false
    private var pinching = false
    private var longPressFired = false
    private var longPressTimer: Timer?

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isUserInteractionEnabled = true
        isMultipleTouchEnabled = true
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    private func syncPoints(from event: UIEvent?, fallback: Set<UITouch> = []) {
        var next: [Int: CGPoint] = [:]
        var order: [Int] = []
        let all = event?.allTouches ?? fallback
        for t in all {
            guard t.view === self else { continue }
            switch t.phase {
            case .began, .moved, .stationary:
                next[t.hash] = t.location(in: self)
                order.append(t.hash)
            default: break
            }
        }
        points = next
        touchOrder = order
    }

    /// Centroid of all active fingers; span of the first two (Android calculateZoom semantics).
    private func centerAndSpan() -> (CGPoint, CGFloat) {
        let coords = touchOrder.compactMap { points[$0] }
        guard !coords.isEmpty else { return (.zero, 1) }
        var cx: CGFloat = 0, cy: CGFloat = 0
        for p in coords { cx += p.x; cy += p.y }
        let centroid = CGPoint(x: cx / CGFloat(coords.count), y: cy / CGFloat(coords.count))
        var span: CGFloat = 1
        if coords.count >= 2 {
            let dx = Double(coords[0].x - coords[1].x)
            let dy = Double(coords[0].y - coords[1].y)
            span = max(1, CGFloat(hypot(dx, dy)))
        }
        return (centroid, span)
    }

    private func scheduleLongPress() {
        cancelLongPress()
        let timer = Timer(timeInterval: 0.45, repeats: false) { [weak self] _ in
            Task { @MainActor in
                guard let self = self, !self.panning, !self.pinching,
                      self.points.count == 1, !self.longPressFired else { return }
                self.longPressFired = true
                self.panning = true
                if let hit = self.hitClip(at: self.downPoint) { self.onLongPress(hit) }
            }
        }
        RunLoop.main.add(timer, forMode: .common)
        longPressTimer = timer
    }

    private func cancelLongPress() {
        longPressTimer?.invalidate()
        longPressTimer = nil
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let controller = controller else { return }
        controller.cancelMotion()
        // autoFollow's 1s timer could otherwise still write scrollY before the first move frame.
        controller.isFollowing = false
        syncPoints(from: event, fallback: touches)
        if !gestureActive && points.count == 1, let p = points.values.first {
            gestureActive = true
            downPoint = p
            lastSingle = p
            lastMoveTime = Date()
            lastVelocityY = 0
            panning = false
            pinching = false
            longPressFired = false
            skipSingleRebase = false
            settleTwoFinger = false
            scheduleLongPress()
        } else if points.count >= 2 {
            // Rebase the two-finger centroid and span at the exact frame the second finger lands.
            cancelLongPress()
            let (c, s) = centerAndSpan()
            lastCentroid = c
            lastSpan = max(1, s)
            lastSingle = c
            lastMoveTime = Date()
            panning = true
            pinching = true
            skipSingleRebase = true
            // Fingers landing almost on top of each other give a tiny, noisy baseline span;
            // wait until they spread past 8pt before taking the first zoom ratio.
            settleTwoFinger = s < 8
            gestureActive = true
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let controller = controller else { return }
        syncPoints(from: event, fallback: touches)
        let now = Date()
        if points.count >= 2 {
            let (centroid, span) = centerAndSpan()
            if settleTwoFinger {
                if span < 8 { return }
                lastCentroid = centroid
                lastSpan = span
                lastSingle = centroid
                lastMoveTime = now
                settleTwoFinger = false
                return
            }
            // Same focal-point invariant as Android TimelineController.onPinch:
            // previous-frame centroid + this-frame zoom / centroid delta.
            // Per-frame ratio is guarded so one bad coalesced frame cannot snap the scale.
            let zoom = (span / max(1, lastSpan)).clamped(to: 0.5...2.0)
            controller.onPinch(anchorCentroid: lastCentroid,
                               panY: centroid.y - lastCentroid.y,
                               zoom: zoom)
            lastCentroid = centroid
            lastSpan = span
            lastSingle = centroid
            lastMoveTime = now
            panning = true
            pinching = true
            cancelLongPress()
        } else if points.count == 1, let p = points.values.first {
            if skipSingleRebase {
                // A finger lifted from the pinch: the surviving finger jumps from the old
                // two-finger centroid to its own position. Skip that first delta.
                skipSingleRebase = false
                lastSingle = p
                lastMoveTime = now
                lastVelocityY = 0
                return
            }
            let dy = p.y - lastSingle.y
            lastSingle = p
            if !panning && CGFloat(hypot(Double(p.x - downPoint.x), Double(p.y - downPoint.y))) > 6 {
                panning = true
                cancelLongPress()
            }
            if panning {
                controller.panByPixels(Float(dy))
                let dt = CGFloat(max(0.008, now.timeIntervalSince(lastMoveTime)))
                lastVelocityY = lastVelocityY * 0.6 + (dy / dt) * 0.4
                lastMoveTime = now
            }
        }
    }

    private func finishTouches(_ touches: Set<UITouch>, with event: UIEvent?, cancelled: Bool) {
        syncPoints(from: event, fallback: touches)
        cancelLongPress()
        if points.count == 1, let p = points.values.first {
            // Second finger lifted: rebase the surviving finger before any further pan.
            skipSingleRebase = true
            settleTwoFinger = false
            lastSingle = p
            lastMoveTime = Date()
            lastVelocityY = 0
            return
        }
        if points.count >= 2 {
            let (c, s) = centerAndSpan()
            lastCentroid = c
            lastSpan = max(1, s)
            return
        }
        guard gestureActive else { return }
        gestureActive = false
        if !cancelled && !longPressFired && !panning && !pinching {
            if let hit = hitClip(at: downPoint) { onTap(hit) }
        } else if !cancelled && panning && !pinching {
            let elapsed = Date().timeIntervalSince(lastMoveTime)
            controller?.fling(velocityY: Float(elapsed > 0.12 ? 0 : lastVelocityY))
        }
        panning = false
        pinching = false
        longPressFired = false
        skipSingleRebase = false
        settleTwoFinger = false
        lastVelocityY = 0
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        finishTouches(touches, with: event, cancelled: false)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        finishTouches(touches, with: event, cancelled: true)
    }

    private func hitClip(at point: CGPoint) -> DayClip? {
        guard let controller = controller else { return nil }
        return clips().first { clip in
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
    let activeHitId: String?
    let selectedIds: Set<String>
    let isEditing: Bool

    var body: some View {
        // Read controller state during body evaluation so SwiftUI invalidates the Canvas
        // on every pan / zoom / now tick, not only on geometry changes.
        let timelineState = (controller.scrollY, controller.pxPerMinute,
                             controller.currentNowMinute, controller.anchorMillis,
                             controller.frozenNow, controller.viewportSize)
        ZStack {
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
                    // Android has no horizontal grid lines across the content lane: ticks and
                    // labels live strictly inside the left rail; the right side is chip content.
                    // Seconds subdivisions when zoomed far in (disabled when sStep == 0)
                    if sStep > 0 && sStep < 60 {
                        let base = controller.anchorMillis + tick * MINUTE_MS
                        var sec = 0
                        var secGuard = 0
                        while sec < 60 && secGuard < 120 {
                            secGuard += 1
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
            var drawn = 0
            for clip in clips {
                if drawn >= 120 { break }
                drawn += 1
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

                // Live (in-progress) clip: Android skips it entirely in search / hide mode
                // (`if (isLive && (hideLiveChip || search != null)) continue`), and draws the
                // animated breathing + shimmer body in LivePulseOverlay.
                if seg.isLive { continue }

                // Unified "待编辑" (Android): translucent grey body + dashed border, no solid chip.
                if pendingEdit && searchTokens.isEmpty {
                    let bodyRect = rect.insetBy(dx: 0, dy: min(0.8, max(0, (rect.height - 0.2) / 2)))
                    let path = Path(roundedRect: bodyRect, cornerRadius: min(13, bodyRect.height / 2))
                    context.fill(path, with: .color(OneDayColors.undefinedFill.opacity(0.38)))
                    let dashPath = dashedRoundedRectPath(
                        bodyRect.insetBy(dx: 0.6, dy: 0.6),
                        radius: max(0, min(13, bodyRect.height / 2) - 0.6),
                        dash: 6, gap: 5)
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
                // Android: `if (pendingEdit && search != null) continue` — blank slots are not
                // search results and must not be drawn dimmed in search mode.
                if pendingEdit { continue }

                var fill: Color
                var ink: Color
                if let cat = category {
                    fill = Color(argb: cat.colorArgb)
                    ink = bulkInk(cat.colorArgb)
                } else {
                    fill = OneDayColors.pendingEditFill
                    ink = OneDayColors.pendingEditText
                }
                if isDimmed { fill = fill.opacity(0.34); ink = OneDayColors.inkSoft.opacity(0.9) }

                let path = Path(roundedRect: rect, cornerRadius: 10)
                context.fill(path, with: .color(fill))
                if isSelected || isHit {
                    // Android TimelineCanvas: active hit = Sun 2.8dp, other hits = Primary 2dp.
                    let isActiveHit = activeHitId == seg.id
                    let strokeColor: Color = isSelected ? OneDayColors.selection :
                        (searchTokens.isEmpty ? OneDayColors.primary :
                            (isActiveHit ? OneDayColors.sun : OneDayColors.primary))
                    let lineW: CGFloat = isSelected ? 2 : (isActiveHit ? 2.8 : 2)
                    context.stroke(path, with: .color(strokeColor), lineWidth: lineW)
                }

                // Chip content when tall enough
                if height >= 24 {
                    let title = category?.name ?? (seg.note.isEmpty ? "待编辑" : "")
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
                }
            }

            // NOW marker: Sun pill on the left rail at the live instant + leader line (Android exact).
            let liveY = controller.yForMinute(controller.currentNowMinute)
            // Android showNowMarker = !timeEditing && !shareCapture; search freezes the clock.
            if !isEditing && controller.frozenNow == nil && liveY >= -20 && liveY <= h + 20 {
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
        if !hideLiveChip && searchTokens.isEmpty {
            LivePulseOverlay(controller: controller, segments: segments, nowMillis: nowMillis)
        }
        }
    }
}

/// Animated "进行中" chip body (Android TimelineCanvas livePulse): 1050ms FastOutSlowIn
/// breathing that lerps LiveFill→LiveFillHot, breathes the 2pt dashed outline, sweeps a
/// 42%-wide white band across the chip and pulses the green recording dot.
/// Drawn in its own TimelineView layer so only this chip repaints at 30fps, not the full canvas.
private struct LivePulseOverlay: View {
    @ObservedObject var controller: TimelineController
    let segments: [TimeSegment]
    let nowMillis: Int64

    /// 0→1→0 over a 2.1s full cycle (1050ms up + 1050ms down, Reverse), smoothstep easing.
    static func pulse(at t: TimeInterval) -> Double {
        let cycle = 2.1
        let phase = (t.truncatingRemainder(dividingBy: cycle) + cycle)
            .truncatingRemainder(dividingBy: cycle) / cycle
        let p = phase < 0.5 ? phase * 2 : (1 - phase) * 2
        return p * p * (3 - 2 * p)
    }

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: false)) { timeline in
            Canvas { context, size in
                guard let live = segments.first(where: { $0.isLive }) else { return }
                let w = Float(size.width), h = Float(size.height)
                let left = controller.chipLeftPx
                let y1 = controller.yForMillis(live.startMillis)
                let y2 = controller.yForMillis(nowMillis)
                let height = y2 - y1
                if height < 1 || y2 < -10 || y1 > h + 10 { return }
                let rect = CGRect(x: CGFloat(left), y: CGFloat(y1 + 1),
                                  width: CGFloat(max(20, w - left - 10)), height: CGFloat(max(2, height - 2)))
                let pulse = Self.pulse(at: timeline.date.timeIntervalSinceReferenceDate)
                let path = Path(roundedRect: rect, cornerRadius: 10)

                // Breathing warm fill: base + hot overlay == lerp(LiveFill, LiveFillHot, pulse).
                context.fill(path, with: .color(OneDayColors.liveFill))
                if pulse > 0.001 {
                    context.fill(path, with: .color(OneDayColors.liveFillHot.opacity(pulse)))
                }

                // Dashed outline marks the recording state; alpha breathes 0.72 → 1.0.
                let dashRect = rect.insetBy(dx: 1.1, dy: 1.1)
                let dashPath = dashedRoundedRectPath(dashRect, radius: max(0, CGFloat(10) - 1.1),
                                                     dash: 7, gap: 5)
                context.stroke(dashPath,
                               with: .color(OneDayColors.liveBorder.opacity(0.72 + pulse * 0.28)),
                               lineWidth: 2)

                // A light band sweeps left → right across the chip with the same phase.
                if rect.width > 4 && rect.height > 2 {
                    let bandWidth = rect.width * 0.42
                    let bandX = rect.minX - bandWidth + (rect.width + bandWidth) * CGFloat(pulse)
                    var bandCtx = context
                    bandCtx.clip(to: path)
                    let bandRect = CGRect(x: bandX, y: rect.minY, width: bandWidth, height: rect.height)
                    bandCtx.fill(
                        Path(bandRect),
                        with: .linearGradient(
                            Gradient(stops: [
                                .init(color: Color.white.opacity(0), location: 0),
                                .init(color: Color.white.opacity(0.34), location: 0.5),
                                .init(color: Color.white.opacity(0), location: 1),
                            ]),
                            startPoint: CGPoint(x: bandRect.minX, y: bandRect.midY),
                            endPoint: CGPoint(x: bandRect.maxX, y: bandRect.midY)))
                }

                // Content: pulsing green dot + "进行中" + note + compact duration.
                if height >= 24 {
                    let ink = OneDayColors.liveText
                    let y = CGFloat(y1 + (height >= 44 ? 7 : 3))
                    let dotRadius = CGFloat(4.0 * (0.86 + pulse * 0.14))
                    let dotCenter = CGPoint(x: CGFloat(left + 14), y: y + 6.5)
                    context.fill(Path(ellipseIn: CGRect(x: dotCenter.x - dotRadius,
                                                        y: dotCenter.y - dotRadius,
                                                        width: dotRadius * 2, height: dotRadius * 2)),
                                 with: .color(OneDayColors.liveDot))
                    let x = CGFloat(left + 24)
                    if let t = context.resolveText(at: CGPoint(x: x, y: y), text: "进行中",
                                                   font: .system(size: 12, weight: .bold),
                                                   color: ink, anchor: .topLeading) {
                        context.draw(t, at: CGPoint(x: x, y: y), anchor: .topLeading)
                    }
                    if height >= 44 && !live.note.isEmpty {
                        if let t = context.resolveText(at: CGPoint(x: x, y: y + 17), text: live.note,
                                                       font: .system(size: 11, weight: .regular),
                                                       color: ink.opacity(0.85), anchor: .topLeading) {
                            context.draw(t, at: CGPoint(x: x, y: y + 17), anchor: .topLeading)
                        }
                    }
                    if let t = context.resolveText(
                        at: CGPoint(x: CGFloat(w - 18), y: y),
                        text: formatCompactDuration(nowMillis - live.startMillis),
                        font: .system(size: 10.5, weight: .semibold), color: ink.opacity(0.8),
                        anchor: .topTrailing) {
                        context.draw(t, at: CGPoint(x: CGFloat(w - 18), y: y), anchor: .topTrailing)
                    }
                }
            }
        }
        .allowsHitTesting(false)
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

