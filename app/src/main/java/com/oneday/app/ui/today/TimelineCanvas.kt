@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.oneday.app.ui.today

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.oneday.app.domain.BoundaryDrag
import com.oneday.app.domain.DayClip
import com.oneday.app.domain.EventType
import com.oneday.app.domain.TIMELINE_LENGTH_MS
import com.oneday.app.domain.TimeSegment
import com.oneday.app.domain.applyBoundaryDrag
import com.oneday.app.domain.clipsForRangeWithGaps
import com.oneday.app.domain.axisDateLabel
import com.oneday.app.domain.formatCompactDuration
import com.oneday.app.domain.formatHm
import com.oneday.app.domain.formatRange
import com.oneday.app.domain.isVirtualFuture
import com.oneday.app.domain.isPendingEdit
import com.oneday.app.domain.PENDING_EVENT_ID
import com.oneday.app.ui.theme.OneDayColors
import com.oneday.app.ui.theme.eventIconFor
import com.oneday.app.ui.theme.eventInk
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class TimelineCallbacks(
    val onChipTap: (String) -> Unit,
    val onChipLongPress: (String) -> Unit,
)

/**
 * Search decoration for the shared timeline canvas: matched clips keep their colour and get
 * a ring, the active hit also gets a soft band, everything else is dimmed and stripped of text.
 */
data class TimelineSearchState(
    val hitIds: Set<String>,
    val activeHitId: String?,
    val tokens: List<String>,
)

private data class ChipLayout(
    val clip: DayClip,
    val lane: Int,
    val lanes: Int,
    /** All stored clips covered by this one visual chip (a run of adjacent undefined clips). */
    val segmentIds: List<String> = listOf(clip.segment.id),
)

private class ChipFillAnim(
    val from: Color,
    val to: Color,
    val startNanos: Long,
)

private class TimelinePaintMemory {
    private val fills = HashMap<String, ChipFillAnim>()

    fun retain(ids: Set<String>) {
        fills.keys.retainAll(ids)
    }

    fun fillFor(id: String, target: Color): Color {
        val now = System.nanoTime()
        val existing = fills[id]
        if (existing == null) {
            fills[id] = ChipFillAnim(target, target, now)
            return target
        }
        if (existing.to != target) {
            val current = currentColor(existing, now)
            fills[id] = ChipFillAnim(current, target, now)
            return current
        }
        return currentColor(existing, now)
    }

    private fun currentColor(anim: ChipFillAnim, now: Long): Color {
        val progress = ((now - anim.startNanos) / FILL_ANIM_NANOS).coerceIn(0f, 1f)
        if (progress >= 1f) return anim.to
        val eased = 1f - (1f - progress).pow(3)
        return lerp(anim.from, anim.to, eased)
    }

    private companion object {
        const val FILL_ANIM_NANOS = 240_000_000f
    }
}

private val AxisLabelStyle = TextStyle(
    fontSize = 12.5.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val AxisSecondLabelStyle = TextStyle(
    fontSize = 10.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val DayDividerStyle = TextStyle(
    fontSize = 13.5.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

private val YearDividerStyle = TextStyle(
    fontSize = 14.5.sp,
    fontWeight = FontWeight.ExtraBold,
    fontFeatureSettings = "tnum",
)

// One typography scale for every chip, regardless of its height tier. Previously each
// tier had its own font size, which made neighbouring chips look inconsistent.
private val ChipTitleStyle = TextStyle(
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

private val ChipTimeStyle = TextStyle(
    fontSize = 10.5.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val ChipRangeStyle = TextStyle(
    fontSize = 9.5.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val TagTextStyle = TextStyle(
    fontSize = 9.5.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val PillTextStyle = TextStyle(
    fontSize = 10.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

/** Matches the floating "NOW" chip: same weight and size so both marks read as one element. */
private val NowPillTextStyle = TextStyle(
    fontSize = 10.sp,
    fontWeight = FontWeight.Bold,
)

private val BubbleTextStyle = TextStyle(
    fontSize = 11.5.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

@Composable
fun TodayTimeline(
    segments: List<TimeSegment>,
    events: List<EventType>,
    zone: ZoneId,
    isEditing: Boolean,
    selectedIds: Set<String>,
    frozenAt: Long?,
    nowProvider: () -> Long,
    controller: TimelineController,
    callbacks: TimelineCallbacks,
    /** Draws the "NOW" pill at the live instant, styled like the floating NOW chip. */
    showNowMarker: Boolean = false,
    /** Hides the "进行中" live chip entirely (search page). */
    hideLiveChip: Boolean = false,
    flashStartMillis: Long? = null,
    search: TimelineSearchState? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 320)
    val pulseTransition = rememberInfiniteTransition(label = "liveChipPulse")
    // 0..1..0 breathing phase (Reverse keeps it smooth at the loop seam).
    // Faster and wider than the old subtle pulse so "进行中" is obvious at a glance.
    val livePulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "livePulse",
    )
    val paintMemory = remember { TimelinePaintMemory() }
    val iconPainters = rememberEventPainters(events)
    val fallbackPainter = rememberVectorPainter(Icons.Outlined.Label)
    val currentCallbacks = rememberUpdatedState(callbacks)
    val selectedState = rememberUpdatedState(selectedIds)
    val editingState = rememberUpdatedState(isEditing)
    // Press-down shrink for chips in multi-select mode: down scales the chip, lifting restores.
    val pressScale = remember { Animatable(1f) }
    var pressedChipId by remember { mutableStateOf<String?>(null) }
    var pressJob by remember { mutableStateOf<Job?>(null) }

    val motionScope = rememberCoroutineScope()
    val gestureModifier = Modifier
        .onSizeChanged { controller.onSizeChanged(it.width, it.height) }
        .pointerInput(controller, motionScope) {
            // Desktop / mouse: wheel zooms continuously around the cursor.
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    val change = event.changes.firstOrNull() ?: continue
                    val deltaY = change.scrollDelta.y
                    if (deltaY != 0f) {
                        change.consume()
                        controller.zoomStepByWheel(change.position, deltaY)
                    }
                }
            }
        }
        .pointerInput(controller, motionScope) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                controller.cancelMotion()

                var dragging = false
                var pinching = false
                var lastSinglePosition = down.position
                // When the second finger lifts, the surviving finger jumps from the two-finger
                // centroid to its own position. That gap (~half the finger span) would be read as
                // a pan and shove the view. Skip pan on that first single-finger frame.
                var rebaseSingleAfterPinch = false
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)

                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break

                    if (pressed.size >= 2) {
                        pinching = true
                        dragging = true
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = false)
                        controller.onPinch(centroid, pan, zoom)
                        lastSinglePosition = centroid + pan
                        rebaseSingleAfterPinch = true
                        event.changes.forEach { it.consume() }
                        continue
                    }

                    val change = pressed.firstOrNull { it.id == down.id } ?: pressed.first()

                    if (pinching) {
                        val delta = change.position - lastSinglePosition
                        lastSinglePosition = change.position
                        if (rebaseSingleAfterPinch) {
                            rebaseSingleAfterPinch = false
                        } else {
                            controller.panByPixels(delta.x, delta.y)
                        }
                        change.consume()
                        continue
                    }

                    if (pressed.size == 1) {
                        val delta = change.positionChange()
                        if (!dragging) {
                            val movedX = abs(change.position.x - down.position.x)
                            val movedY = abs(change.position.y - down.position.y)
                            if (movedX > slop || movedY > slop) dragging = true
                        }
                        if (dragging) {
                            controller.panByPixels(delta.x, delta.y)
                            tracker.addPosition(change.uptimeMillis, change.position)
                            change.consume()
                        }
                    }
                }

                // Continuous zoom: no snap on finger lift. The scale is already final.
                if (!pinching && dragging) {
                    val velocity = tracker.calculateVelocity()
                    controller.fling(motionScope, velocity.y)
                }
            }
        }
        .pointerInput(controller) {
            detectTapGestures(
                onPress = { position ->
                    val chip = controller.hitChip(position)
                    if (editingState.value && chip != null && !isVirtualFuture(chip.segmentId)) {
                        pressedChipId = chip.segmentId
                        pressJob?.cancel()
                        pressJob = motionScope.launch {
                            pressScale.animateTo(0.94f, tween(durationMillis = 90))
                        }
                        tryAwaitRelease()
                        pressedChipId = null
                        pressJob?.cancel()
                        pressJob = motionScope.launch {
                            pressScale.animateTo(1f, tween(durationMillis = 130))
                        }
                    }
                },
                onTap = { position ->
                    controller.hitChip(position)?.let { currentCallbacks.value.onChipTap(it.segmentId) }
                },
                onLongPress = { position ->
                    controller.hitChip(position)?.let { currentCallbacks.value.onChipLongPress(it.segmentId) }
                },
            )
        }

    Canvas(
        modifier = modifier
            .clipToBounds()
            .testTag(TIMELINE_TEST_TAG)
            .semantics {
                val level = controller.levelIndexFor(controller.pxPerMinute)
                timelineScaleLevel = level
                timelinePxPerMinute = controller.pxPerMinute
                timelineScrollY = controller.scrollY
                timelineRedMinutes = controller.redMinutes
                timelineNowVisible = controller.nowVisible
                stateDescription = "时间轴缩放级别 ${level + 1}/5"
            }
            .then(gestureModifier)
    ) {
        val nowStored = nowProvider()
        val timeNow = frozenAt ?: nowStored
        val todayDate = Instant.ofEpochMilli(nowStored).atZone(zone).toLocalDate()
        if (controller.viewportWidthPx <= 0f || controller.viewportHeightPx <= 0f) return@Canvas
        if (controller.pxPerMinute <= 0f) return@Canvas
        val anchor = controller.anchorMillis
        controller.currentNowMillis = nowStored
        controller.currentNowMinute = (nowStored - anchor) / 60_000f

        val d = density.density
        fun dp(value: Float): Float = value * d

        // Only the visible window is materialized, so unbounded scrolling costs the same as one day.
        val visibleStartMillis = controller.millisForY(-dp(16f))
        val visibleEndMillis = controller.millisForY(size.height + dp(16f))
        // The live tail grows on the timeline as a warm "进行中" chip; tapping it opens the add
        // sheet and only Save seals the boundary.
        val clips = clipsForRangeWithGaps(segments, visibleStartMillis, visibleEndMillis, timeNow, anchor)
        val layouts = layoutChips(clips)
        val eventById = events.associateBy { it.id }
        paintMemory.retain(layouts.mapTo(HashSet()) { it.clip.segment.id })

        val chipFrames = ArrayList<ChipHitFrame>(layouts.size)

        // --- Axis, labels and ticks ------------------------------------------------
        val lineX = controller.railLineX
        drawLine(
            color = OneDayColors.AxisLine,
            start = Offset(lineX, 0f),
            end = Offset(lineX, size.height),
            strokeWidth = dp(1.1f),
        )

        val labelStep = controller.labelStepMinutes
        val tickStep = controller.minorStepMinutes.toLong()
        val minMinute = Math.floorDiv(visibleStartMillis - anchor, 60_000L)
        val maxMinute = (visibleEndMillis - anchor) / 60_000L + 1
        var tick = Math.floorDiv(minMinute, tickStep) * tickStep
        // Steps are chosen by the shared 10dp tick / 22dp label spacing rule. Every candidate
        // step divides 60, so labelled ticks always include whole hours (and midnight). At
        // zoomed-out stops labelStep becomes 2h/4h/6h/12h, naturally labelling only even times.
        // No round dots.
        while (tick <= maxMinute) {
            val y = controller.yForMinute(tick.toFloat())
            val wholeHour = tick % 60L == 0L
            val labeled = tick % labelStep.toLong() == 0L
            val minuteOfDay = ((tick % 1440L) + 1440L) % 1440L
            val isMidnight = minuteOfDay == 0L
            // While zoomed in, whole hours get the longer tick; once labels are 2h+ apart the
            // labelled ticks themselves are the anchors and unlabelled hours shrink to minor ticks.
            val emphasized = if (labelStep >= 60) labeled else wholeHour
            val tickLengthDp = if (emphasized) 10f else 6.5f
            val tickWidthDp = if (emphasized) 1.8f else 1.4f
            drawLine(
                color = when {
                    isMidnight -> OneDayColors.Primary
                    emphasized -> OneDayColors.AxisTick
                    else -> OneDayColors.AxisTick.copy(alpha = 0.85f)
                },
                start = Offset(lineX - dp(tickLengthDp), y),
                end = Offset(lineX, y),
                strokeWidth = dp(tickWidthDp),
                cap = StrokeCap.Round,
            )
            if (labeled) {
                // 00:00 carries a date word ("今天" / "x月x日" / "xxxx年"); other ticks stay HH:mm.
                val (label, labelStyle) = if (isMidnight) {
                    val tickDate = Instant.ofEpochMilli(anchor + tick * 60_000L).atZone(zone).toLocalDate()
                    val dayLabel = axisDateLabel(tickDate, todayDate)
                    dayLabel.text to if (dayLabel.isYearBoundary) YearDividerStyle else DayDividerStyle
                } else {
                    "%02d:%02d".format(minuteOfDay / 60L, minuteOfDay % 60L) to AxisLabelStyle
                }
                val layout = textMeasurer.measure(
                    text = label,
                    style = labelStyle,
                    overflow = TextOverflow.Clip,
                    maxLines = 1,
                    softWrap = false,
                )
                drawText(
                    textLayoutResult = layout,
                    color = if (isMidnight) OneDayColors.Primary else OneDayColors.AxisText,
                    topLeft = Offset(lineX - dp(12f) - layout.size.width, y - layout.size.height / 2f),
                )
            }
            tick += tickStep
        }

        // --- Second-level ticks & labels at deep zoom ---------------------------
        val secStep = controller.minorStepSeconds
        if (secStep > 0) {
            val secLabelStep = controller.labelStepSeconds
            val minSecond = Math.floorDiv(visibleStartMillis - anchor, 1000L)
            val maxSecond = (visibleEndMillis - anchor) / 1000L
            var sec = Math.floorDiv(minSecond, secStep.toLong()) * secStep.toLong()
            while (sec <= maxSecond) {
                // Whole minutes already have their own ticks and labels.
                if (sec % 60L != 0L) {
                    val y = controller.yForMillis(anchor + sec * 1000L)
                    val labeled = sec % secLabelStep.toLong() == 0L
                    drawLine(
                        color = OneDayColors.AxisTick.copy(alpha = if (labeled) 0.8f else 0.45f),
                        start = Offset(lineX - dp(if (labeled) 5f else 3f), y),
                        end = Offset(lineX, y),
                        strokeWidth = dp(1f),
                        cap = StrokeCap.Round,
                    )
                    if (labeled) {
                        val label = "%02ds".format(Math.floorMod(sec, 60L))
                        val layout = textMeasurer.measure(
                            text = label,
                            style = AxisSecondLabelStyle,
                            overflow = TextOverflow.Clip,
                            maxLines = 1,
                            softWrap = false,
                        )
                        drawText(
                            textLayoutResult = layout,
                            color = OneDayColors.AxisText,
                            topLeft = Offset(lineX - dp(12f) - layout.size.width, y - layout.size.height / 2f),
                        )
                    }
                }
                sec += secStep
            }
        }

        // --- Clips ---------------------------------------------------------------
        val chipLeft = controller.chipLeftPx
        val chipRight = controller.chipRightPx
        val totalWidth = (chipRight - chipLeft).coerceAtLeast(1f)
        val laneGap = controller.laneGapPx

        // --- Search: soft band behind the active hit -----------------------------
        val searchActiveHitId = search?.activeHitId
        if (searchActiveHitId != null) {
            val activeLayout = layouts.firstOrNull { it.clip.segment.id == searchActiveHitId }
            if (activeLayout != null) {
                val hitTop = controller.yForMillis(activeLayout.clip.visibleStart)
                val hitBottom = controller.yForMillis(activeLayout.clip.visibleEnd)
                val bandCenter = (hitTop + hitBottom) / 2f
                val rawHeight = abs(hitBottom - hitTop) + dp(10f)
                val bandHeight = maxOf(rawHeight, dp(26f))
                val topY = bandCenter - bandHeight / 2f
                if (topY + bandHeight >= 0f && topY <= size.height) {
                    drawRoundRect(
                        color = OneDayColors.Sun.copy(alpha = 0.16f),
                        topLeft = Offset(chipLeft - dp(4f), topY),
                        size = Size(chipRight - chipLeft + dp(8f), bandHeight),
                        cornerRadius = CornerRadius(dp(14f), dp(14f)),
                    )
                }
            }
        }

        for (layout in layouts) {
            val clip = layout.clip
            val segment = clip.segment
            val isHit = search == null || segment.id in search.hitIds
            val isActiveHit = search?.activeHitId == segment.id
            val dimmed = search != null && !isHit
            val highlightTokens = if (isHit) search?.tokens.orEmpty() else emptyList()
            val laneWidth = (totalWidth - laneGap * (layout.lanes - 1)) / layout.lanes
            val left = chipLeft + layout.lane * (laneWidth + laneGap)
            val right = left + laneWidth
            val top = controller.yForMillis(clip.visibleStart)
            val bottom = controller.yForMillis(clip.visibleEnd)
            if (bottom < -dp(8f) || top > size.height + dp(8f)) continue
            val rect = Rect(left, top, right, bottom)
            val chipHeight = max(0f, bottom - top)
            // A slim vertical gap + hairline outline gives every clip a clear boundary, even
            // when two neighbouring clips share the same colour (e.g. right after a split).
            val bodyGap = if (chipHeight > dp(7f)) dp(0.8f) else 0f
            val bodyRect = Rect(left, top + bodyGap, right, bottom - bodyGap)
            val bodyHeight = max(0f, chipHeight - bodyGap * 2f)
            val heightDp = bodyHeight / d
            val radiusPx = minOf(dp(13f), bodyHeight / 2f, laneWidth / 2f)
            // Text labels and optical centring follow the segment's TRUE bounds, never the
            // viewport-clipped bounds — otherwise scrolling changes the displayed start time
            // and drags the centred text along with the clipping edge.
            val realStart = segment.startMillis
            val realEnd = segment.endOr(timeNow)
            val realHeightPx = (realEnd - realStart) / 60_000f * controller.pxPerMinute
            val realCenterY = controller.yForMillis((realStart + realEnd) / 2L)
            val realBottom = controller.yForMillis(realEnd)

            // At the widest zoom stops a short clip collapses into a hairline. Hide such clips
            // completely — no body, no ghost, no hit target — instead of a confusing sliver.
            // The live clip (recording state) and future tap slots (entry points) are exempt.
            if (realHeightPx < dp(4f) && !clip.isLive && !isVirtualFuture(segment.id)) continue

            val selectedEvents = segment.displayEvents(eventById)
            val rawPrimary = selectedEvents.firstOrNull()
            // A clip whose only category is the system "待补充" placeholder (created when the
            // user taps 完成 in the status bar) has not been filled in yet: it is 待编辑, not a
            // real category, even though it carries an event reference.
            val pendingByEvent = !clip.isLive && rawPrimary?.id == PENDING_EVENT_ID
            val primary = if (pendingByEvent) null else rawPrimary
            // Every blank slot — virtual gaps and stored clips without content — is the one
            // unified "待编辑" state (purple dashed, selectable, editable).
            // Live (in-progress) clips keep their own warm recording look — never 待编辑.
            val pendingEdit = !clip.isLive && (
                segment.isPendingEdit() ||
                    (pendingByEvent && segment.note.isBlank()) ||
                    (rawPrimary == null && segment.note.isBlank())
                )

            // Future slots stay visually blank — no virtual chip — but keep a tap target so
            // any future time can still be pre-recorded.
            if (isVirtualFuture(segment.id)) {
                val hitHalf = dp(20f)
                val centerY = (top + bottom) / 2f
                chipFrames.add(
                    ChipHitFrame(
                        segment.id,
                        rect,
                        Rect(
                            left = max(0f, left - dp(4f)),
                            top = if (chipHeight >= hitHalf * 2f) top else centerY - hitHalf,
                            right = min(size.width, right + dp(4f)),
                            bottom = if (chipHeight >= hitHalf * 2f) bottom else centerY + hitHalf,
                        ),
                    )
                )
                continue
            }

            val isLive = clip.isLive
            // Search mode never shows the in-progress chip: no body, no text, no hit target.
            if (isLive && (hideLiveChip || search != null)) continue
            // Unified "待编辑": virtual gaps and stored blank clips share the same dashed look.
            // Grey (the pre-existing 未记录 colour), only the label differs.
            if (pendingEdit && search == null) {
                if (bodyHeight > 0.2f) {
                    drawRoundRect(
                        color = OneDayColors.UndefinedFill.copy(alpha = 0.38f),
                        topLeft = Offset(bodyRect.left, bodyRect.top),
                        size = Size(bodyRect.width, bodyHeight),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        color = OneDayColors.UndefinedBorder.copy(alpha = 0.78f),
                        topLeft = Offset(bodyRect.left + dp(0.6f), bodyRect.top + dp(0.6f)),
                        size = Size(
                            (bodyRect.width - dp(1.2f)).coerceAtLeast(0f),
                            (bodyHeight - dp(1.2f)).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(
                            max(0f, radiusPx - dp(0.6f)),
                            max(0f, radiusPx - dp(0.6f)),
                        ),
                        style = Stroke(
                            width = dp(1.1f),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dp(6f), dp(5f)), 0f),
                        ),
                    )
                }
                if (heightDp >= 12f && laneWidth >= dp(56f) && bodyHeight > dp(2f)) {
                    val pStartDay = Math.floorDiv(realStart - anchor, TIMELINE_LENGTH_MS)
                    val pEndDay = Math.floorDiv((realEnd - 1L) - anchor, TIMELINE_LENGTH_MS)
                    val pendingRange = if (pStartDay == pEndDay) {
                        val dayStartOfClip = anchor + pStartDay * TIMELINE_LENGTH_MS
                        val startLabel = if (realStart == dayStartOfClip) "00:00" else formatHm(realStart, zone)
                        val endLabel = if (realEnd == dayStartOfClip + TIMELINE_LENGTH_MS) "24:00"
                        else formatHm(realEnd, zone)
                        "$startLabel – $endLabel"
                    } else {
                        formatRange(realStart, realEnd, zone)
                    }
                    val pendingPath = Path().apply {
                        addRoundRect(RoundRect(bodyRect, CornerRadius(radiusPx, radiusPx)))
                    }
                    clipPath(pendingPath) {
                        drawChipContent(
                            textMeasurer = textMeasurer,
                            rect = bodyRect,
                            heightDp = realHeightPx / d,
                            realHeightPx = realHeightPx,
                            centerY = realCenterY,
                            realBottom = realBottom,
                            density = d,
                            ink = OneDayColors.UndefinedText.copy(alpha = 0.72f),
                            primary = null,
                            extras = emptyList(),
                            iconPainters = iconPainters,
                            fallbackPainter = fallbackPainter,
                            title = "待编辑",
                            rangeText = pendingRange,
                            durationText = formatCompactDuration(realEnd - realStart),
                            isNeutral = true,
                            eventId = null,
                            noGlyph = true,
                        )
                    }
                }
                val hitHalf = dp(20f)
                val centerY = (top + bottom) / 2f
                chipFrames.add(
                    ChipHitFrame(
                        segment.id,
                        rect,
                        Rect(
                            left = max(0f, left - dp(4f)),
                            top = if (chipHeight >= hitHalf * 2f) top else centerY - hitHalf,
                            right = min(size.width, right + dp(4f)),
                            bottom = if (chipHeight >= hitHalf * 2f) bottom else centerY + hitHalf,
                        ),
                    )
                )
                continue
            }
            // Ghost (虚拟空档) branch is gone — unified into "待编辑" above.
            if (pendingEdit && search != null) continue
            // Multi-select press feedback: shrink the chip under the finger until it lifts.
            val pressValue = if (isEditing && pressedChipId == segment.id) pressScale.value else 1f
            val pressScaled = pressValue < 0.999f
            if (pressScaled) {
                val cx = bodyRect.center.x
                val cy = bodyRect.center.y
                drawContext.canvas.save()
                drawContext.canvas.translate(cx, cy)
                drawContext.canvas.scale(pressValue, pressValue)
                drawContext.canvas.translate(-cx, -cy)
            }
            val targetFill = when {
                isLive -> OneDayColors.LiveFill
                primary == null -> OneDayColors.PendingEditFill
                else -> Color(primary.colorArgb)
            }
            val fill = paintMemory.fillFor(segment.id, targetFill)
            val bodyFill = if (dimmed) fill.copy(alpha = 0.34f) else fill

            // Soft body. No min-height: its height is always the exact real duration.
            if (bodyHeight > 0.2f) {
                drawRoundRect(
                    color = bodyFill,
                    topLeft = Offset(bodyRect.left, bodyRect.top),
                    size = Size(bodyRect.width, bodyHeight),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                )
                if (isLive && !dimmed) {
                    // Warm fill brightens with the beat, plus a soft outer glow and a strong
                    // inner outline. Together these make the recording state unmistakable.
                    drawRoundRect(
                        color = lerp(OneDayColors.LiveFill, OneDayColors.LiveFillHot, livePulse),
                        topLeft = Offset(bodyRect.left, bodyRect.top),
                        size = Size(bodyRect.width, bodyHeight),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    // Dashed outline marks the recording state; no outer glow halo.
                    drawRoundRect(
                        color = OneDayColors.LiveBorder.copy(alpha = 0.72f + livePulse * 0.28f),
                        topLeft = Offset(bodyRect.left + dp(1.1f), bodyRect.top + dp(1.1f)),
                        size = Size(
                            (bodyRect.width - dp(2.2f)).coerceAtLeast(0f),
                            (bodyHeight - dp(2.2f)).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(
                            max(0f, radiusPx - dp(1.1f)),
                            max(0f, radiusPx - dp(1.1f)),
                        ),
                        style = Stroke(
                            width = dp(2f),
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(dp(7f), dp(5f)), 0f
                            ),
                        ),
                    )
                    // A light band sweeps across the chip with the same breathing phase.
                    val bandWidth = bodyRect.width * 0.42f
                    val bandX = bodyRect.left - bandWidth + (bodyRect.width + bandWidth) * livePulse
                    clipPath(
                        Path().apply {
                            addRoundRect(RoundRect(bodyRect, CornerRadius(radiusPx, radiusPx)))
                        }
                    ) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.34f),
                                    Color.Transparent,
                                )
                            ),
                            topLeft = Offset(bandX, bodyRect.top),
                            size = Size(bandWidth, bodyHeight),
                        )
                    }
                }
            }
            // A freshly added instant clip is flashed with a breathing outline so the add is
            // unmistakable even when the clip is only a few minutes tall on the 24h axis.
            if (flashStartMillis != null && kotlin.math.abs(clip.visibleEnd - flashStartMillis) < 60_000L) {
                val flashH = max(bodyHeight, dp(16f))
                val flashTop = bodyRect.top + (bodyHeight - flashH) / 2f
                val flashRect = Rect(bodyRect.left, flashTop, bodyRect.right, flashTop + flashH)
                val flashRadius = min(dp(13f), flashH / 2f)
                drawRoundRect(
                    color = OneDayColors.Primary.copy(alpha = 0.18f + livePulse * 0.18f),
                    topLeft = Offset(flashRect.left, flashRect.top),
                    size = Size(flashRect.width, flashRect.height),
                    cornerRadius = CornerRadius(flashRadius, flashRadius),
                )
                drawRoundRect(
                    color = OneDayColors.Primary,
                    topLeft = Offset(flashRect.left, flashRect.top),
                    size = Size(flashRect.width, flashRect.height),
                    cornerRadius = CornerRadius(flashRadius, flashRadius),
                    style = Stroke(width = dp(2.4f)),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.85f),
                    topLeft = Offset(flashRect.left + dp(2.2f), flashRect.top + dp(2.2f)),
                    size = Size(
                        (flashRect.width - dp(4.4f)).coerceAtLeast(0f),
                        (flashRect.height - dp(4.4f)).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(
                        max(0f, flashRadius - dp(2.2f)),
                        max(0f, flashRadius - dp(2.2f)),
                    ),
                    style = Stroke(width = dp(1.2f)),
                )
            }
            // Pure fill only. The slim vertical gap between neighbouring clips is the separator;
            // no outlines, including the live/undefined dashes.
            val ink = when {
                // Dimmed (non-matching) clips keep their text readable in dark ink on the pale fill.
                dimmed -> OneDayColors.InkSoft.copy(alpha = 0.9f)
                isLive -> OneDayColors.LiveText
                primary == null -> OneDayColors.PendingEditText
                else -> OneDayColors.White // coloured chips use white text/icons
            }
            // Same-day clips use "HH:mm – HH:mm" (24:00 at midnight); multi-day clips include dates.
            val startDayIndex = Math.floorDiv(realStart - anchor, TIMELINE_LENGTH_MS)
            val endDayIndex = Math.floorDiv((realEnd - 1L) - anchor, TIMELINE_LENGTH_MS)
            val rangeText = if (startDayIndex == endDayIndex) {
                val dayStartOfClip = anchor + startDayIndex * TIMELINE_LENGTH_MS
                val startLabel = if (realStart == dayStartOfClip) "00:00" else formatHm(realStart, zone)
                val endLabel = if (realEnd == dayStartOfClip + TIMELINE_LENGTH_MS) "24:00"
                else formatHm(realEnd, zone)
                "$startLabel – $endLabel"
            } else {
                formatRange(realStart, realEnd, zone)
            }

            if (heightDp >= 12f && laneWidth >= dp(56f) && bodyHeight > dp(2f)) {
                val clipPath = Path().apply {
                    addRoundRect(RoundRect(bodyRect, CornerRadius(radiusPx, radiusPx)))
                }
                clipPath(clipPath) {
                    drawChipContent(
                        textMeasurer = textMeasurer,
                        rect = bodyRect,
                        heightDp = realHeightPx / d,
                        realHeightPx = realHeightPx,
                        centerY = realCenterY,
                        realBottom = realBottom,
                        density = d,
                        ink = ink,
                        primary = primary,
                        extras = selectedEvents.drop(1),
                        iconPainters = iconPainters,
                        fallbackPainter = fallbackPainter,
                        // A note, when present, is the most specific thing the user recorded,
                        // so show it as the chip's primary text. Fall back to the live/undefined
                        // state or category name otherwise.
                        title = segment.note.trim().replace('\n', ' ').ifEmpty {
                            when {
                                isLive -> "进行中"
                                primary == null -> "待编辑"
                                else -> primary.name
                            }
                        },
                        rangeText = rangeText,
                        durationText = formatCompactDuration(realEnd - realStart),
                        isNeutral = isLive || primary == null,
                        eventId = primary?.id,
                        livePulse = if (isLive) livePulse else null,
                        highlightTokens = highlightTokens,
                    )
                }
            }

            // Search focus ring: every hit keeps its colour and gets an outline; the active
            // hit uses a wider Sun ring on top of the band drawn earlier.
            if (search != null && isHit) {
                val inset = dp(1.2f)
                val ringRadius = minOf(dp(14f), chipHeight / 2f, laneWidth / 2f)
                drawRoundRect(
                    color = if (isActiveHit) OneDayColors.Sun else OneDayColors.Primary,
                    topLeft = Offset(left + inset, top + inset),
                    size = Size(
                        (right - left - inset * 2f).coerceAtLeast(0f),
                        (chipHeight - inset * 2f).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(
                        max(0f, ringRadius - inset),
                        max(0f, ringRadius - inset),
                    ),
                    style = Stroke(width = dp(if (isActiveHit) 2.8f else 2.0f)),
                )
            }

            val hitHalf = dp(20f)
            val centerY = (top + bottom) / 2f
            val hitRect = Rect(
                left = max(0f, left - dp(4f)),
                top = if (chipHeight >= hitHalf * 2f) top else centerY - hitHalf,
                right = min(size.width, right + dp(4f)),
                bottom = if (chipHeight >= hitHalf * 2f) bottom else centerY + hitHalf,
            )
            for (id in layout.segmentIds) {
                chipFrames.add(ChipHitFrame(id, rect, hitRect))
            }
            if (pressScaled) drawContext.canvas.restore()
        }

        // --- Cut / split pulse ---------------------------------------------------
        val pulseElapsed = (System.nanoTime() - controller.pulseStartNanos) / 1_000_000_000f
        val pulseY = controller.yForMillis(controller.pulseTimeMillis)
        if (controller.pulseStartNanos > 0L && pulseElapsed in 0f..0.42f &&
            pulseY >= -dp(16f) && pulseY <= size.height + dp(16f)
        ) {
            val progress = (pulseElapsed / 0.42f).coerceIn(0f, 1f)
            val eased = 1f - (1f - progress).pow(3)
            val color = Color(controller.pulseColorArgb)
            val alpha = 1f - progress
            val horizontalInset = totalWidth * 0.16f * (1f - eased)
            drawLine(
                color = Color.White.copy(alpha = 0.7f * alpha),
                start = Offset(chipLeft + horizontalInset, pulseY),
                end = Offset(chipRight - horizontalInset, pulseY),
                strokeWidth = dp(5.5f) * (1f - progress * 0.55f),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = color.copy(alpha = 0.9f * alpha),
                start = Offset(chipLeft + horizontalInset, pulseY),
                end = Offset(chipRight - horizontalInset, pulseY),
                strokeWidth = dp(2.1f),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = dp(2.8f),
                center = Offset(chipLeft + horizontalInset, pulseY),
            )
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = dp(2.8f),
                center = Offset(chipRight - horizontalInset, pulseY),
            )
        }

        // --- Selected outlines ---------------------------------------------------
        val editing = isEditing
        if (editing || selectedIds.isNotEmpty()) {
            for (layout in layouts) {
                val id = layout.clip.segment.id
                if (id !in selectedIds) continue
                val frame = chipFrames.firstOrNull { it.segmentId == id } ?: continue
                val r = frame.visualRect
                if (r.height < 0.5f) continue
                val radius = minOf(dp(14f), r.height / 2f, r.width / 2f)
                val inset = dp(1.2f)
                drawRoundRect(
                    color = OneDayColors.Selection,
                    topLeft = Offset(r.left + inset, r.top + inset),
                    size = Size((r.width - inset * 2f).coerceAtLeast(0f), (r.height - inset * 2f).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(max(0f, radius - inset), max(0f, radius - inset)),
                    style = Stroke(width = dp(2.2f)),
                )
            }
        }

        // --- NOW marker (normal mode) --------------------------------------------
        // A small Sun pill on the left rail at the live instant, with a short leader
        // line linking it to the axis so the current moment is unmistakable. Same dot
        // + bold "NOW" recipe as the floating chip, only much more compact.
        val liveY = controller.yForMinute(controller.currentNowMinute)
        if (showNowMarker && liveY >= -dp(20f) && liveY <= size.height + dp(20f)) {
            val nowLayout = textMeasurer.measure(
                text = "NOW",
                style = NowPillTextStyle,
                overflow = TextOverflow.Clip,
                maxLines = 1,
                softWrap = false,
            )
            val dotR = dp(2.5f)
            val pillStart = dp(6f)
            val pillEnd = dp(6f)
            val pillH = dp(18f)
            val pillW = pillStart + dotR + dp(4f) + nowLayout.size.width + pillEnd
            val pillLeft = dp(6f)
            // Leader line from the pill's right edge to the axis rail, drawn first so
            // the pill covers its start cleanly.
            val railX = controller.railLineX
            val pillRight = pillLeft + pillW
            if (pillRight < railX) {
                drawLine(
                    color = OneDayColors.Sun.copy(alpha = 0.85f),
                    start = Offset(pillRight - dp(2f), liveY),
                    end = Offset(railX, liveY),
                    strokeWidth = dp(1.5f),
                )
            }
            drawRoundRect(
                color = OneDayColors.Sun,
                topLeft = Offset(pillLeft, liveY - pillH / 2f),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
            )
            drawCircle(
                color = OneDayColors.Ink,
                radius = dotR,
                center = Offset(pillLeft + pillStart, liveY),
            )
            drawText(
                textLayoutResult = nowLayout,
                color = OneDayColors.Ink,
                topLeft = Offset(pillLeft + pillStart + dotR + dp(4f), liveY - nowLayout.size.height / 2f),
            )
        }

        controller.updateFrames(
            chips = chipFrames,
            editHandles = emptyList(),
            redHandle = Rect.Zero,
        )
    }
}

@Composable
private fun rememberEventPainters(events: List<EventType>): Map<String, Painter> {
    val result = LinkedHashMap<String, Painter>()
    for (key in events.map { it.iconKey }.distinct()) {
        result[key] = rememberVectorPainter(eventIconFor(key))
    }
    return result
}

private fun alignToMinute(rawMillis: Long, anchorMillis: Long): Long {
    val relative = rawMillis - anchorMillis
    val aligned = Math.floorDiv(relative + 30_000L, 60_000L) * 60_000L
    return anchorMillis + aligned
}

/** Highlights every occurrence of each token (case-insensitive) with a sunny ink pill. */
private fun highlightMatches(text: String, tokens: List<String>): AnnotatedString {
    val lower = text.lowercase()
    val ranges = ArrayList<IntRange>()
    for (token in tokens) {
        if (token.isEmpty()) continue
        var from = 0
        while (from <= lower.length - token.length) {
            val index = lower.indexOf(token, from)
            if (index < 0) break
            val end = index + token.length
            if (end <= text.length) ranges.add(index until end)
            from = end
        }
    }
    if (ranges.isEmpty()) return AnnotatedString(text)
    ranges.sortBy { it.first }
    val merged = ArrayList<IntRange>()
    for (range in ranges) {
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last + 1) {
            if (range.last > last.last) merged[merged.lastIndex] = last.first..range.last
        } else {
            merged.add(range)
        }
    }
    val span = SpanStyle(
        background = OneDayColors.Sun,
        color = OneDayColors.Ink,
        fontWeight = FontWeight.Bold,
    )
    return buildAnnotatedString {
        append(text)
        for (range in merged) addStyle(span, range.first, range.last + 1)
    }
}

private fun layoutChips(clips: List<DayClip>): List<ChipLayout> {
    if (clips.isEmpty()) return emptyList()
    val sorted = clips.sortedWith(
        compareBy<DayClip> { it.visibleStart }.thenBy { it.visibleEnd }.thenBy { it.segment.id }
    )
    // Every clip stays independent — including adjacent "未记录" clips produced by the
    // instant-clip timer. They must never be merged into one big grey strip: each tap is a
    // distinct clip with its own boundaries and its own editor.
    val merged = sorted.map { it to listOf(it.segment.id) }

    val result = ArrayList<ChipLayout>(merged.size)
    var clusterStart = 0
    while (clusterStart < merged.size) {
        var clusterEnd = clusterStart + 1
        var clusterMaxEnd = merged[clusterStart].first.visibleEnd
        while (clusterEnd < merged.size && merged[clusterEnd].first.visibleStart < clusterMaxEnd) {
            clusterMaxEnd = max(clusterMaxEnd, merged[clusterEnd].first.visibleEnd)
            clusterEnd++
        }
        val count = clusterEnd - clusterStart
        val laneEnds = ArrayList<Long>(4)
        val laneOf = IntArray(count)
        for (i in 0 until count) {
            val clip = merged[clusterStart + i].first
            var chosen = -1
            for (lane in laneEnds.indices) {
                if (laneEnds[lane] <= clip.visibleStart) {
                    chosen = lane
                    break
                }
            }
            if (chosen == -1) {
                chosen = laneEnds.size
                laneEnds.add(clip.visibleEnd)
            } else {
                laneEnds[chosen] = clip.visibleEnd
            }
            laneOf[i] = chosen
        }
        val lanes = laneEnds.size
        for (i in 0 until count) {
            val entry = merged[clusterStart + i]
            result.add(ChipLayout(entry.first, laneOf[i], lanes, entry.second))
        }
        clusterStart = clusterEnd
    }
    return result
}

/**
 * Distance from the top of a measured single-line TextLayoutResult to the visual centre of
 * its glyphs. A layout box includes font ascent/descent padding, so centring by
 * `layout.size.height / 2` pushes real ink below the geometric centre and makes icons/time
 * look misaligned. The first baseline is the reliable anchor: ink centre sits a little above it.
 */
@OptIn(ExperimentalTextApi::class)
private fun glyphCenterOffset(layout: TextLayoutResult): Float {
    val fontSize = layout.layoutInput.style.fontSize
    val fontPx = if (fontSize.isSp) fontSize.value * layout.layoutInput.density.density else fontSize.value
    return layout.firstBaseline - fontPx * 0.34f
}

/**
 * Text and tag layout inside one clip.
 * Content density adapts to the clip's real pixel height; the clip geometry itself is never altered.
 */
private fun DrawScope.drawChipContent(
    textMeasurer: TextMeasurer,
    rect: Rect,
    heightDp: Float,
    realHeightPx: Float,
    centerY: Float,
    realBottom: Float,
    density: Float,
    ink: Color,
    primary: EventType?,
    extras: List<EventType>,
    iconPainters: Map<String, Painter>,
    fallbackPainter: Painter,
    title: String,
    rangeText: String,
    durationText: String,
    isNeutral: Boolean,
    eventId: String?,
    plusGlyph: Boolean = false,
    /** When true the leading glyph slot is skipped and the title starts at the left padding. */
    noGlyph: Boolean = false,
    livePulse: Float? = null,
    highlightTokens: List<String> = emptyList(),
) {
    fun dp(value: Float): Float = value * density

    fun measureText(text: String, style: TextStyle, maxWidth: Float) =
        textMeasurer.measure(
            text = text,
            style = style,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            softWrap = false,
            constraints = Constraints(maxWidth = maxWidth.roundToInt().coerceAtLeast(1)),
        )

    if (heightDp < 12f) return

    // Fixed horizontal metrics: icon | title (left) | duration (right). Titles >= 40dp tall
    // show the precise time range on a second line directly under the title, centred as one
    // block; shorter chips degrade to a single line so nothing ever collides.
    val pad = dp(10f)
    val iconSlot = dp(18f)
    val gap = dp(6f)
    val contentLeft = rect.left + pad
    val contentRight = rect.right - pad
    val titleX = if (noGlyph) contentLeft else contentLeft + iconSlot + gap
    val iconDraw = (realHeightPx - dp(4f)).coerceIn(dp(8f), iconSlot)
    val iconLeft = contentLeft + (iconSlot - iconDraw) / 2f
    val iconCenter = Offset(contentLeft + iconSlot / 2f, centerY)

    val durationLayout = measureText(durationText, ChipTimeStyle, dp(56f))
    val showTime = rect.width >= dp(130f)
    val titleMax = ((if (showTime) contentRight - durationLayout.size.width - gap else contentRight) - titleX)
        .coerceAtLeast(dp(24f))
    val titleLayout = if (highlightTokens.isEmpty()) {
        measureText(title, ChipTitleStyle, titleMax)
    } else {
        textMeasurer.measure(
            text = highlightMatches(title, highlightTokens),
            style = ChipTitleStyle,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            softWrap = false,
            constraints = Constraints(maxWidth = titleMax.roundToInt().coerceAtLeast(1)),
        )
    }
    val twoLine = heightDp >= 40f
    val rangeLayout = if (twoLine) {
        measureText(rangeText, ChipRangeStyle, (contentRight - titleX).coerceAtLeast(dp(24f)))
    } else null
    val blockHeight = titleLayout.size.height + (if (rangeLayout != null) dp(2f) + rangeLayout.size.height else 0f)
    val blockTop = centerY - blockHeight / 2f
    val titleCenterY = blockTop + titleLayout.size.height / 2f
    val rangeCenterY = blockTop + titleLayout.size.height + dp(2f) +
        (rangeLayout?.size?.height ?: 0).toFloat() / 2f

    // Each element uses its OWN glyph-centre offset, so the icon, title and duration ink centres
    // all land exactly on their optical centres even though their font metrics differ.
    if (noGlyph) {
        // no leading glyph: nothing drawn
    } else if (isNeutral) {
        if (livePulse != null) {
            drawLiveRecordingDot(iconCenter, OneDayColors.LiveDot, iconDraw * 0.31f, livePulse)
        } else if (plusGlyph) {
            drawUnrecordedGlyph(
                iconCenter,
                ink,
                iconDraw * 0.27f,
                iconDraw * 0.09f,
            )
        } else {
            drawNeutralGlyph(
                iconCenter,
                ink,
                iconDraw * 0.27f,
                iconDraw * 0.09f,
            )
        }
    } else {
        val painter = eventId?.let { primary?.let { iconPainters[it.iconKey] } } ?: fallbackPainter
        translate(left = iconLeft, top = centerY - iconDraw / 2f) {
            with(painter) {
                draw(size = Size(iconDraw, iconDraw), colorFilter = ColorFilter.tint(ink))
            }
        }
    }
    drawText(
        textLayoutResult = titleLayout,
        color = ink,
        topLeft = Offset(titleX, titleCenterY - glyphCenterOffset(titleLayout)),
    )
    if (rangeLayout != null) {
        drawText(
            textLayoutResult = rangeLayout,
            color = ink.copy(alpha = 0.72f),
            topLeft = Offset(titleX, rangeCenterY - glyphCenterOffset(rangeLayout)),
        )
    }
    if (showTime) {
        drawText(
            textLayoutResult = durationLayout,
            color = ink.copy(alpha = 0.84f),
            topLeft = Offset(contentRight - durationLayout.size.width, centerY - glyphCenterOffset(durationLayout)),
        )
    }

    // Optional tag row, drawn upward from the bottom edge of tall chips so it never pushes the
    // centred title/time line out of the middle.
    if (heightDp >= 64f && extras.isNotEmpty()) {
        var x = contentLeft
        var y = realBottom - dp(26f)
        val pillHeight = dp(20f)
        val barHeight = dp(12f)
        val padH = dp(8f)
        val iconGap = dp(4f)
        val pillGap = dp(5f)
        val minY = centerY + if (twoLine) dp(18f) else dp(10f)
        for (event in extras) {
            val tagLayout = measureText(event.name, TagTextStyle, dp(80f))
            val pillWidth = padH * 2f + barHeight + iconGap + tagLayout.size.width
            if (x + pillWidth > contentRight + dp(0.5f)) {
                x = contentLeft
                y -= pillHeight + dp(4f)
            }
            if (y < minY) break
            drawRoundRect(
                color = OneDayColors.White.copy(alpha = 0.52f),
                topLeft = Offset(x, y),
                size = Size(pillWidth, pillHeight),
                cornerRadius = CornerRadius(pillHeight / 2f, pillHeight / 2f),
            )
            val tagInk = eventInk(event)
            drawCircle(tagInk, radius = dp(3f), center = Offset(x + padH + barHeight / 2f - dp(2f), y + pillHeight / 2f))
            drawText(
                textLayoutResult = tagLayout,
                color = tagInk,
                topLeft = Offset(x + padH + barHeight + iconGap - dp(4f), y + (pillHeight - tagLayout.size.height) / 2f),
            )
            x += pillWidth + pillGap
        }
    }
}

private fun DrawScope.drawNeutralGlyph(center: Offset, ink: Color, radius: Float, stroke: Float) {
    drawCircle(
        color = ink.copy(alpha = 0.8f),
        radius = radius,
        center = center,
        style = Stroke(width = stroke),
    )
    drawCircle(
        color = ink.copy(alpha = 0.8f),
        radius = stroke * 0.65f,
        center = center,
    )
}

/** Circle with a plus: "未记录", inviting a tap to add a category or note. */
private fun DrawScope.drawUnrecordedGlyph(center: Offset, ink: Color, radius: Float, stroke: Float) {
    drawCircle(
        color = ink.copy(alpha = 0.8f),
        radius = radius,
        center = center,
        style = Stroke(width = stroke),
    )
    val arm = radius * 0.52f
    drawLine(
        color = ink.copy(alpha = 0.8f),
        start = Offset(center.x - arm, center.y),
        end = Offset(center.x + arm, center.y),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = ink.copy(alpha = 0.8f),
        start = Offset(center.x, center.y - arm),
        end = Offset(center.x, center.y + arm),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
}

/** A solid green record dot that gently breathes; no outer halo. */
private fun DrawScope.drawLiveRecordingDot(center: Offset, color: Color, radius: Float, pulse: Float) {
    drawCircle(
        color = color,
        radius = radius * (0.86f + pulse * 0.14f),
        center = center,
    )
}
