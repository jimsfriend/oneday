package com.oneday.app.ui.today

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class ChipHitFrame(
    val segmentId: String,
    val visualRect: Rect,
    val hitRect: Rect,
)

data class EditHandleFrame(
    val segmentId: String,
    val moveStart: Boolean,
    val boundaryMillis: Long,
    val rect: Rect,
)

/**
 * Geometry and gesture brain of the unbounded continuous timeline.
 *
 * The axis has no start or end: [scrollY] is a free relative offset from a fixed [anchorMillis]
 * (the session day's 00:00), so the user can pan arbitrarily far into the past or future.
 * Scale / scroll / red line are draw-phase states: while pinching, dragging or growing,
 * only the Canvas is invalidated, never the surrounding screen.
 */
class TimelineController(
    private val density: Density,
    initialRedMinute: Int,
    initialNowMinute: Int,
    initialAnchorMillis: Long,
) {
    private val unit = density.density
    private fun dp(value: Float): Float = value * unit

    /** Fixed coordinate epoch in epoch millis. Never changes while scrolling; avoids Float
     *  precision loss that would occur if absolute epoch millis were multiplied by pxPerMinute. */
    val anchorMillis: Long = initialAnchorMillis
    private val initialMinute: Float = initialNowMinute.toFloat()

    var viewportWidthPx by mutableFloatStateOf(0f)
        private set
    var viewportHeightPx by mutableFloatStateOf(0f)
        private set

    /** dp per minute expressed in pixels. Single source of truth for every vertical position. */
    var pxPerMinute by mutableFloatStateOf(0f)
        private set

    /** Unbounded pixels of content scrolled above the viewport top. Negative = past, positive = future. */
    var scrollY by mutableFloatStateOf(0f)
        private set

    /** Red playhead position as minute relative to [anchorMillis] (integer, for labels and cuts). */
    var redMinutes by mutableIntStateOf(initialRedMinute)
        private set

    /** Fractional playhead position used for drawing, so following "now" glides smoothly. */
    var redVisualMinute by mutableFloatStateOf(initialRedMinute.toFloat())
        private set

    /** True while the single red playhead tracks wall-clock "now"; a drag detaches it. */
    var redFollowNow by mutableStateOf(true)
        private set

    /** True during an active red-handle drag. */
    var redDragging by mutableStateOf(false)
        private set

    /** True while a finger is pressing the red handle; the canvas shows the cut time only then. */
    var redHandlePressed by mutableStateOf(false)

    /** False when the current instant is outside the viewport at a zoomed-in scale. */
    var nowVisible by mutableStateOf(true)
        private set

    var pulseTimeMillis by mutableLongStateOf(-1L)
        private set
    var pulseStartNanos by mutableLongStateOf(0L)
        private set
    var pulseColorArgb by mutableLongStateOf(0xFFFFFFFF)
        private set

    private var stops = FloatArray(0)
    /** Day-fit scale captured at first layout (before any IME shows): the "1x" reference for search
     *  focus so keyboard height can never shrink the day into a compressed view. */
    private var baseFitPxPerMinute = 0f
    private var initialized = false
    private var isFollowing = false
    private var flingJob: Job? = null
    private var redReturnJob: Job? = null

    private var redFloatMinutes = Float.NaN

    var currentNowMinute: Float = initialNowMinute.toFloat()
    var currentNowMillis: Long = 0L

    private var chipHits: List<ChipHitFrame> = emptyList()
    private var editHandleHits: List<EditHandleFrame> = emptyList()
    private var redHandleRect: Rect? = null

    val verticalInsetPx: Float get() = dp(14f)
    val railWidthPx: Float get() = dp(92f)
    val railLineX: Float get() = railWidthPx - dp(4f)
    val chipLeftPx: Float get() = railWidthPx + dp(16f)
    val chipRightPx: Float get() = viewportWidthPx - dp(24f)
    val laneGapPx: Float get() = dp(8f)
    val usableHeightPx: Float get() = (viewportHeightPx - 2f * verticalInsetPx).coerceAtLeast(1f)

    /**
     * Viewport height fractions (relative to full day) for the zoom stops: zoom out to ~6.7 days
     * per screen (0.15x) and in up to 384x the day fit.
     */
    private val stopMultipliers = floatArrayOf(
        0.15f, 0.3f, 0.6f, 1f, 1.38f, 2.2f, 4.3f, 12f, 36f, 96f, 192f, 384f,
    )

    /** Single spacing rule for every tick and label, independent of the zoom stop index. */
    private val minTickGapPx: Float get() = dp(10f)
    private val minLabelGapPx: Float get() = dp(22f)
    // Past 60 the steps stay on whole even hours (2h/4h/12h, each dividing the next) so a
    // zoomed-out multi-day view only labels even times instead of crowded hour labels.
    private val minuteSteps = intArrayOf(1, 2, 5, 10, 15, 30, 60, 120, 240, 720)
    private val secondSteps = intArrayOf(1, 2, 5, 10, 15, 30)

    /** Finest natural step whose pixel spacing is at least [minGapPx], or 0 if none fits. */
    private fun finestStep(pxPerUnit: Float, candidates: IntArray, minGapPx: Float): Int {
        if (pxPerUnit <= 0f) return 0
        for (step in candidates) {
            if (step * pxPerUnit >= minGapPx) return step
        }
        return 0
    }

    fun onSizeChanged(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (width == viewportWidthPx.toInt() && height == viewportHeightPx.toInt() && initialized) return
        viewportWidthPx = width.toFloat()
        viewportHeightPx = height.toFloat()
        val fit = usableHeightPx / 1440f
        stops = FloatArray(stopMultipliers.size) { index -> fit * stopMultipliers[index] }
        if (!initialized) {
            pxPerMinute = fit
            baseFitPxPerMinute = fit
            // Preserve the initial "now" framing instead of pinning the axis at an arbitrary 00:00.
            scrollY = initialMinute * fit - usableHeightPx * 0.68f
            initialized = true
            isFollowing = false
            nowVisible = true
            cancelMotion()
        } else {
            // A later resize (e.g. the search page's keyboard opening / closing) must not throw
            // away the user's zoom level or scroll position: keep the same scale and top instant.
            pxPerMinute = pxPerMinute.coerceIn(stops.first(), stops.last())
            updateNowVisibility()
        }
    }

    /** Absolute minute relative to [anchorMillis] -> viewport Y. Unbounded. */
    fun yForMinute(minute: Float): Float = verticalInsetPx + minute * pxPerMinute - scrollY

    /** Absolute epoch millis -> viewport Y. Unbounded. */
    fun yForMillis(millis: Long): Float =
        verticalInsetPx + ((millis - anchorMillis) / 60_000f) * pxPerMinute - scrollY

    /** Viewport Y -> absolute minute relative to [anchorMillis]. Unbounded. */
    fun minuteForY(y: Float): Float = (scrollY + (y - verticalInsetPx)) / pxPerMinute

    /** Viewport Y -> absolute epoch millis. Unbounded. */
    fun millisForY(y: Float): Long =
        anchorMillis + (minuteForY(y) * 60_000f).toLong()

    fun levelIndexFor(scale: Float): Int {
        if (stops.isEmpty() || scale <= 0f) return 0
        var best = 0
        var bestDistance = Float.MAX_VALUE
        for (index in stops.indices) {
            val distance = abs(ln(scale / stops[index]))
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }

    /** Whole-minute ticks and labels: finest step meeting the 10dp / 22dp gaps, coarsest as fallback. */
    val minorStepMinutes: Int
        get() = finestStep(pxPerMinute, minuteSteps, minTickGapPx).takeIf { it > 0 } ?: minuteSteps.last()
    val labelStepMinutes: Int
        get() = finestStep(pxPerMinute, minuteSteps, minLabelGapPx).takeIf { it > 0 } ?: minuteSteps.last()

    /** Second-level ticks / labels: 0 disables second ticks when even 30 s is tighter than 10dp. */
    val minorStepSeconds: Int
        get() = finestStep(pxPerMinute / 60f, secondSteps, minTickGapPx)
    val labelStepSeconds: Int
        get() = finestStep(pxPerMinute / 60f, secondSteps, minLabelGapPx).takeIf { it > 0 } ?: 30

    fun cancelMotion() {
        flingJob?.cancel()
        redReturnJob?.cancel()
        flingJob = null
        redReturnJob = null
        redFloatMinutes = Float.NaN
    }

    val isReady: Boolean get() = initialized && pxPerMinute > 0f

    /** Instantly frames [millis] at [viewportFraction] of the usable height (0 = top, 1 = bottom). */
    fun jumpToMillis(millis: Long, viewportFraction: Float = 0f) {
        if (!initialized || pxPerMinute <= 0f) return
        cancelMotion()
        scrollY = ((millis - anchorMillis) / 60_000f) * pxPerMinute - usableHeightPx * viewportFraction
        isFollowing = false
        updateNowVisibility()
    }

    /**
     * Smoothly scrolls to [millis] framed at [viewportFraction]. The duration scales with the
     * distance in screenfuls (not days, so zoom level never changes the perceived speed). Distances
     * beyond [maxScreensBeforeWarp] warp to [warpLeadScreens] screens before the target first, so
     * the visible glide is always short and never turns into a blur.
     */
    fun animateToMillis(
        millis: Long,
        viewportFraction: Float,
        scope: CoroutineScope,
        maxScreensBeforeWarp: Float = 6f,
        warpLeadScreens: Float = 3f,
    ): Job {
        if (!initialized || pxPerMinute <= 0f) return Job().apply { complete() }
        cancelMotion()
        isFollowing = false
        val targetScroll = ((millis - anchorMillis) / 60_000f) * pxPerMinute -
            usableHeightPx * viewportFraction
        val distanceScreens = abs(targetScroll - scrollY) / viewportHeightPx
        val duration: Int
        if (distanceScreens > maxScreensBeforeWarp) {
            val direction = if (targetScroll > scrollY) 1f else -1f
            scrollY = targetScroll - direction * warpLeadScreens * viewportHeightPx
            duration = 700
        } else {
            duration = (280f + distanceScreens * 110f).coerceIn(280f, 940f).roundToInt()
        }
        flingJob = scope.launch {
            animate(
                initialValue = scrollY,
                targetValue = targetScroll,
                animationSpec = tween(duration, easing = FastOutSlowInEasing),
            ) { value, _ -> scrollY = value }
            updateNowVisibility()
        }
        return flingJob!!
    }

    /**
     * Frames [startMillis, endMillis) for the search page: zooms so the clip is at least
     * [minHeightDp] tall (very short clips collapse to slivers at day-fit scale) and glides
     * the midpoint to [viewportFraction] of the usable height.
     */
    fun focusRange(
        startMillis: Long,
        endMillis: Long,
        scope: CoroutineScope,
        minHeightDp: Float = 72f,
        viewportFraction: Float = 0.5f,
    ) {
        if (!initialized || pxPerMinute <= 0f || stops.isEmpty()) return
        cancelMotion()
        val durationMinutes = (endMillis - startMillis).coerceAtLeast(60_000L) / 60_000f
        // Never zoom out below the day-fit baseline: long clips simply stay at day-fit and are
        // centred. Using the initial (pre-keyboard) fit as the floor keeps the picture stable
        // when the search keyboard opens or closes.
        val minPpm = if (baseFitPxPerMinute > 0f) baseFitPxPerMinute else stops.first()
        val targetPpm = (dp(minHeightDp) / durationMinutes).coerceIn(minPpm, stops.last())
        pxPerMinute = targetPpm
        isFollowing = false
        animateToMillis((startMillis + endMillis) / 2L, viewportFraction, scope)
    }

    fun resetRedLine(minute: Int) {
        redMinutes = minute
        redVisualMinute = minute.toFloat()
        redFloatMinutes = Float.NaN
        redFollowNow = true
    }

    /** Detaches the red line from wall-clock now so time-edit mode can park it on a clip. */
    fun detachRedLine() {
        redReturnJob?.cancel()
        redReturnJob = null
        redFollowNow = false
    }

    /** Keeps the playhead on "now" while it is in follow mode; a detached playhead is untouched. */
    fun syncRedToNow(minute: Float) {
        if (!redFollowNow) return
        redVisualMinute = minute
        // Truncate (not round) so the cut minute never sits in the future relative to "now".
        val whole = minute.toInt()
        if (redMinutes != whole) redMinutes = whole
    }

    // ------------------------------------------------------------------
    // Transform: pinch zoom around finger centroid + pan, scroll, fling.
    // ------------------------------------------------------------------

    /**
     * Focal-point invariant: the content instant under [centroid] before the gesture stays under
     * the fingers after scale and pan are applied. [pan] moves content with the fingers.
     */
    fun onPinch(centroid: Offset, pan: Offset, zoom: Float) {
        if (!initialized || pxPerMinute <= 0f) return
        // A manual zoom is an explicit "I want to look here": stop following now so autoFollow
        // cannot fight the gesture (or the snap animation) for control of scrollY.
        flingJob?.cancel()
        isFollowing = false
        val oldScale = pxPerMinute
        val contentY = scrollY + (centroid.y - verticalInsetPx)
        val anchorTime = contentY / oldScale
        val minScale = stops.first()
        val maxScale = stops.last()
        val newScale = (oldScale * zoom).coerceIn(minScale, maxScale)
        val newScroll = anchorTime * newScale - (centroid.y - verticalInsetPx) - pan.y
        pxPerMinute = newScale
        scrollY = newScroll
        // Continuous zoom: the scale at finger lift is final. No snap, no anchor bookkeeping —
        // the last onPinch frame already left the focal instant under the fingers.
        updateNowVisibility()
    }

    fun panByPixels(dx: Float, dy: Float) {
        if (!initialized) return
        flingJob?.cancel()
        isFollowing = false
        scrollY -= dy
        updateNowVisibility()
    }

    /**
     * Mouse-wheel zoom: each notch applies a small continuous scale factor around the cursor —
     * no fixed stops and no snap. Direction uses only the sign, so behaviour stays consistent
     * across platforms whose scrollDelta magnitudes differ wildly.
     */
    fun zoomStepByWheel(anchor: Offset, scrollDeltaY: Float) {
        if (!initialized || stops.isEmpty() || pxPerMinute <= 0f) return
        val factor = exp(if (scrollDeltaY < 0f) 0.12f else -0.12f)
        val newScale = (pxPerMinute * factor).coerceIn(stops.first(), stops.last())
        if (abs(newScale - pxPerMinute) < 0.0001f) return
        flingJob?.cancel()
        isFollowing = false
        val anchorY = anchor.y.coerceIn(0f, viewportHeightPx)
        val anchorTime = (scrollY + (anchorY - verticalInsetPx)) / pxPerMinute
        pxPerMinute = newScale
        scrollY = anchorTime * newScale - (anchorY - verticalInsetPx)
        updateNowVisibility()
    }

    fun fling(scope: CoroutineScope, velocityY: Float) {
        if (!initialized) return
        if (abs(velocityY) < dp(90f)) return
        isFollowing = false
        flingJob?.cancel()
        flingJob = scope.launch {
            val state = AnimationState(
                initialValue = scrollY,
                initialVelocity = -velocityY,
            )
            state.animateDecay(
                animationSpec = exponentialDecay(frictionMultiplier = 1.1f, absVelocityThreshold = dp(30f)),
            ) {
                scrollY = value
            }
            updateNowVisibility()
        }
    }

    fun goToNow(scope: CoroutineScope) {
        if (!initialized) return
        flingJob?.cancel()
        // Explicit "back to now" is the only action that resumes following the playhead.
        isFollowing = true
        val target = currentNowMinute * pxPerMinute - usableHeightPx * 0.68f
        flingJob = scope.launch {
            animate(
                initialValue = scrollY,
                targetValue = target,
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            ) { value, _ -> scrollY = value }
            updateNowVisibility()
        }
    }

    /**
     * Restores the default day-fit zoom (1x, ~one day per screen) while keeping the instant at
     * the viewport centre fixed, so resetting the scale never loses the user's place.
     */
    fun resetToDefaultScale(scope: CoroutineScope) {
        if (!initialized || baseFitPxPerMinute <= 0f) return
        cancelMotion()
        isFollowing = false
        val startScale = pxPerMinute
        val targetScale = baseFitPxPerMinute
        if (abs(targetScale - startScale) < 0.0001f) return
        val centerY = viewportHeightPx * 0.5f
        val centerMinute = minuteForY(centerY)
        val targetScroll = centerMinute * targetScale - (centerY - verticalInsetPx)
        flingJob = scope.launch {
            animate(
                initialValue = startScale,
                targetValue = targetScale,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            ) { scale, _ ->
                pxPerMinute = scale
                scrollY = centerMinute * scale - (centerY - verticalInsetPx)
            }
            pxPerMinute = targetScale
            scrollY = targetScroll
            updateNowVisibility()
        }
    }

    /**
     * When entering edit mode the action dock grows upward over the canvas. If the pressed clip
     * would end up under that dock, scroll just enough to keep it visible (no-op at full-day fit).
     */
    fun revealRangeAboveBottom(
        startMillis: Long,
        endMillis: Long,
        overlayBottomPx: Float,
        scope: CoroutineScope,
    ) {
        if (!initialized || pxPerMinute <= stops.first() + 0.01f) return
        val topMinute = (startMillis - anchorMillis) / 60_000f
        val bottomMinute = (endMillis - anchorMillis) / 60_000f
        val bottomY = verticalInsetPx + bottomMinute * pxPerMinute - scrollY
        val hiddenBottom = viewportHeightPx - overlayBottomPx
        var target = scrollY
        if (bottomY > hiddenBottom) target += bottomY - hiddenBottom
        val topY = verticalInsetPx + topMinute * pxPerMinute - target
        val minTop = verticalInsetPx + dp(6f)
        if (topY < minTop) target -= minTop - topY
        if (abs(target - scrollY) < 0.5f) return
        flingJob?.cancel()
        flingJob = scope.launch {
            animate(
                initialValue = scrollY,
                targetValue = target,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            ) { value, _ -> scrollY = value }
            updateNowVisibility()
        }
    }

    /**
     * Called once per frame before drawing. If the user was watching "now", keep the growing
     * now-line inside the viewport by scrolling down with it; otherwise leave the viewport alone.
     */
    fun autoFollow(nowMillis: Long, frozenAt: Long?) {
        currentNowMillis = nowMillis
        currentNowMinute = (nowMillis - anchorMillis) / 60_000f
        if (!initialized || frozenAt != null) return
        if (!isFollowing) return
        if (pxPerMinute <= stops.first() + 0.01f) return
        val limit = viewportHeightPx - verticalInsetPx - dp(10f)
        val yNow = yForMinute(currentNowMinute)
        if (yNow > limit) scrollY += yNow - limit
    }

    private fun updateNowVisibility() {
        if (!initialized) return
        val yNow = yForMinute(currentNowMinute)
        val visible = yNow >= verticalInsetPx + dp(2f) &&
            yNow <= viewportHeightPx - verticalInsetPx - dp(2f)
        if (nowVisible != visible) nowVisible = visible
        // isFollowing is a user-intent flag, not derived from visibility. It is enabled only
        // by goToNow() and disabled by any manual zoom/pan. Deriving it here made autoFollow
        // fight the zoom snap: after zooming in, now crept back into view and autoFollow kept
        // rewriting scrollY, so the view appeared to "scroll" after the fingers lifted.
    }

    // ------------------------------------------------------------------
    // Red line & pulse.
    // ------------------------------------------------------------------

    fun beginRedDrag() {
        // A drag takes manual control: stop following "now" and cancel any pending return
        // animation so it cannot fight the finger mid-gesture.
        redDragging = true
        redReturnJob?.cancel()
        redReturnJob = null
        redFollowNow = false
        redFloatMinutes = redMinutes.toFloat()
        redVisualMinute = redFloatMinutes
    }

    fun endRedDrag() {
        redDragging = false
    }

    fun dragRedLineByPixels(deltaY: Float) {
        if (!initialized || pxPerMinute <= 0f) return
        if (redFloatMinutes.isNaN()) redFloatMinutes = redVisualMinute
        // pxPerMinute is already pixels per minute, so the delta needs no unit conversion.
        redFloatMinutes += deltaY / pxPerMinute
        redVisualMinute = redFloatMinutes
        val newMinute = redFloatMinutes.roundToInt()
        if (newMinute != redMinutes) redMinutes = newMinute
    }

    /** Smoothly returns the playhead to "now" after a period of inactivity or a cut. */
    fun animateRedLineTo(targetMinute: Int, scope: CoroutineScope, durationMillis: Int = 380) {
        redReturnJob?.cancel()
        redFollowNow = false
        val from = if (redFloatMinutes.isNaN()) redVisualMinute else redFloatMinutes
        val target = targetMinute.toFloat()
        redReturnJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis, easing = FastOutSlowInEasing)) { value, _ ->
                redFloatMinutes = from + (target - from) * value
                redVisualMinute = redFloatMinutes
                val minute = redFloatMinutes.roundToInt()
                if (minute != redMinutes) redMinutes = minute
            }
            redFloatMinutes = Float.NaN
            redVisualMinute = target
            redMinutes = targetMinute
            // Back on "now": resume live tracking so the one playhead keeps moving again.
            redFollowNow = true
        }
    }

    fun triggerPulse(timeMillis: Long, argb: Long) {
        pulseTimeMillis = timeMillis
        pulseStartNanos = System.nanoTime()
        pulseColorArgb = argb
    }

    // ------------------------------------------------------------------
    // Hit testing against frames recorded during the last draw.
    // ------------------------------------------------------------------

    fun updateFrames(
        chips: List<ChipHitFrame>,
        editHandles: List<EditHandleFrame>,
        redHandle: Rect?,
    ) {
        chipHits = chips
        editHandleHits = editHandles
        redHandleRect = redHandle
    }

    fun hitChip(position: Offset): ChipHitFrame? =
        chipHits.filter { it.hitRect.contains(position) }
            .minByOrNull { abs(position.y - it.visualRect.center.y) }

    fun hitRedHandle(position: Offset): Boolean = redHandleRect?.contains(position) == true

    fun hitEditHandle(position: Offset): EditHandleFrame? =
        editHandleHits.firstOrNull { it.rect.contains(position) }
}
