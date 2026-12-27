package com.oneday.app.ui.today

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.oneday.app.domain.ClipSaveEntry
import com.oneday.app.domain.ClipSaveRequest
import com.oneday.app.domain.DEFAULT_EVENTS
import com.oneday.app.domain.EventType
import com.oneday.app.domain.EVENT_FAMILIES
import com.oneday.app.domain.MIN_SEGMENT_DURATION_MS
import com.oneday.app.domain.PENDING_EVENT_ID
import com.oneday.app.domain.TimeSegment
import com.oneday.app.domain.formatDateHeader
import com.oneday.app.domain.formatDuration
import com.oneday.app.domain.formatHm
import com.oneday.app.domain.formatRange
import com.oneday.app.domain.isPendingEdit
import com.oneday.app.domain.selectableEvents
import com.oneday.app.ui.components.AuxButton
import com.oneday.app.ui.components.AuxButtonTone
import com.oneday.app.ui.components.AuxIconButton
import com.oneday.app.ui.theme.OneDayColors
import com.oneday.app.ui.theme.eventIconFor
import com.oneday.app.ui.theme.eventInk
import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun SheetDragHandle() {
    Box(
        Modifier
            .padding(top = 9.dp, bottom = 2.dp)
            .size(width = 40.dp, height = 4.dp)
            .background(OneDayColors.AxisTick.copy(alpha = 0.8f), CircleShape)
    )
}

/**
 * In-window bottom sheet shared by Android and desktop.
 * It lives in the same composition as the timeline (no separate dialog window), so mouse-wheel
 * and trackpad scrolling work on desktop and tap-outside dismisses it everywhere.
 */
@Composable
internal fun OneDaySheet(
    onDismissRequest: () -> Unit,
    maxHeightFraction: Float = 0.94f,
    fixedHeightFraction: Float? = null,
    fillContent: Boolean = false,
    /** When false the content column is not scrollable, so children may use weight() to share height. */
    scrollContent: Boolean = true,
    headerEndPadding: Dp = 18.dp,
    /** Optional handle to the content scroll state, so callers can scroll it programmatically. */
    contentScrollState: ScrollState? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visibleState = remember {
        MutableTransitionState(false).apply { targetState = true }
    }
    // Reserve IME insets on the parent so maxHeight and bottom alignment already exclude
    // the keyboard; otherwise the sheet grows behind the keyboard and clips the input area.
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val sheetHeight =
            if (fixedHeightFraction != null) maxHeight * fixedHeightFraction
            else null
        val sheetMaxHeight = maxHeight * maxHeightFraction
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(OneDayColors.Scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest,
                )
        )
        AnimatedVisibility(
            visibleState = visibleState,
            enter = slideInVertically(animationSpec = tween(240)) { height -> height } +
                fadeIn(animationSpec = tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (sheetHeight != null) Modifier.height(sheetHeight) else Modifier)
                        .heightIn(max = sheetMaxHeight)
                        .background(
                            color = OneDayColors.Sheet,
                            shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp),
                        )
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .navigationBarsPadding(),
                ) {
                    // Header stays pinned at the top; only the middle content scrolls.
                    if (header != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(OneDayColors.Sheet)
                                .padding(start = 18.dp, end = headerEndPadding),
                            content = header,
                        )
                    }
                    val contentModifier = if (scrollContent) {
                        Modifier
                            .fillMaxWidth()
                            .then(if (fillContent) Modifier.weight(1f, fill = true) else Modifier)
                            .verticalScroll(contentScrollState ?: rememberScrollState())
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = true)
                    }
                    Column(
                        modifier = contentModifier.padding(
                            start = 18.dp,
                            end = 18.dp,
                            bottom = if (footer == null) 10.dp else 0.dp,
                        ),
                        content = content,
                    )
                    if (footer != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(OneDayColors.Sheet)
                                .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 12.dp),
                            content = footer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SolidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    AuxButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        tone = AuxButtonTone.Primary,
        enabled = enabled,
    )
}

/** Top-right close affordance shared by the add and edit sheets (32dp, soft field circle). */
@Composable
private fun SheetCloseButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(OneDayColors.Field)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = "关闭",
            modifier = Modifier.size(16.dp),
            tint = OneDayColors.InkSoft,
        )
    }
}

@Composable
private fun SoftButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    AuxButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        icon = icon,
        tone = AuxButtonTone.Soft,
        enabled = enabled,
    )
}

@Composable
fun EventGrid(
    events: List<EventType>,
    selectedIds: List<String>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
    cellHeight: Dp = 58.dp,
    square: Boolean = false,
    horizontal: Boolean = false,
    columns: Int = 3,
    onAdd: (() -> Unit)? = null,
    onLongPress: ((EventType) -> Unit)? = null,
    addLabel: String = "添加新分类",
) {
    // When an add-cell is requested, reserve the final slot for a dashed "+" tile.
    val cells = if (onAdd != null) events + null else events
    val rows = cells.chunked(columns)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                row.forEachIndexed { index, event ->
                    if (event == null) {
                        AddCell(
                            label = addLabel,
                            onClick = onAdd!!,
                            modifier = Modifier.weight(1f),
                            height = cellHeight,
                            square = square,
                            horizontal = horizontal,
                        )
                    } else {
                        key(event.id) {
                            EventCell(
                                event = event,
                                selected = event.id in selectedIds,
                                onClick = { onToggle(event.id) },
                                onLongClick = onLongPress?.let { handler -> { handler(event) } },
                                modifier = Modifier.weight(1f),
                                height = cellHeight,
                                square = square,
                                horizontal = horizontal,
                            )
                        }
                    }
                }
                repeat(columns - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Dashed "+" tile used as the final category cell: opens the category editor. */
@Composable
private fun AddCell(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 58.dp,
    square: Boolean = false,
    horizontal: Boolean = false,
) {
    val radiusDp = if (square) 12.dp else 16.dp
    Box(
        modifier = modifier
            .then(if (square) Modifier.aspectRatio(1f) else Modifier.height(if (horizontal) 42.dp else height))
            .background(OneDayColors.Sheet, RoundedCornerShape(radiusDp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = radiusDp.toPx()
            drawRoundRect(
                color = OneDayColors.PrimaryDark.copy(alpha = 0.85f),
                topLeft = Offset(1f, 1f),
                size = Size(size.width - 2f, size.height - 2f),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(
                    width = 1.6f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                ),
            )
        }
        if (horizontal) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = OneDayColors.PrimaryDark,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = label,
                    color = OneDayColors.PrimaryDark,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(21.dp),
                    tint = OneDayColors.PrimaryDark,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    color = OneDayColors.PrimaryDark,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EventCell(
    event: EventType,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 58.dp,
    square: Boolean = false,
    horizontal: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val ink = eventInk(event)
    // Horizontal chips use white icon + text; keep the dark ink for the selected checkmark badge.
    val contentInk = if (horizontal) OneDayColors.White else ink
    // Every category keeps its own bright fill whether selected or not;
    // selection is shown by the check mark only — no border, no second colour.
    val background = Color(event.colorArgb)
    Surface(
        modifier = modifier
            .then(
                if (square) Modifier.aspectRatio(1f)
                else Modifier.height(if (horizontal) 42.dp else height)
            )
            .semantics { this.selected = selected }
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            ),
        shape = RoundedCornerShape(if (square) 12.dp else if (horizontal) 12.dp else 14.dp),
        color = background,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (horizontal) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = eventIconFor(event.iconKey),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = contentInk,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = event.name,
                        color = contentInk,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = eventIconFor(event.iconKey),
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                        tint = ink,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = event.name,
                        color = ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(16.dp)
                        .background(ink, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = OneDayColors.White,
                    )
                }
            }
        }
    }
}


// ---------------------------------------------------------------------------
// Vertical focus ruler: the app's own timeline language, brought into the sheet.
// Shows previous clip + this clip + next clip at true relative durations. Drag
// the top/bottom handles to resize (neighbours give way), or the scissors to
// mark a split. Zoom magnifies the ruler so short clips stay draggable. Edits
// are held locally as a draft and only written when the user taps Save.
// ---------------------------------------------------------------------------

private enum class RulerHandle { START, END, SCISSORS }

private val RULER_HEIGHT_STEPS = listOf(200, 280, 380, 500)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun VerticalTimeRuler(
    segmentStart: Long,
    segmentEnd: Long,
    draftStart: Long,
    draftEnd: Long,
    scissors: Long?,
    prevStart: Long?,
    nextEnd: Long?,
    zone: ZoneId,
    onDraft: (start: Long, end: Long, scissors: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val minDur = com.oneday.app.domain.MIN_SEGMENT_DURATION_MS
    val baseStart = prevStart ?: (segmentStart - 40 * 60_000L)
    val baseEnd = nextEnd ?: (segmentEnd + 40 * 60_000L)
    val baseSpan = (baseEnd - baseStart).coerceAtLeast(60 * 60_000L)
    val rulerHeight = 300.dp

    var zoomStep by remember { mutableStateOf(0) }
    var panOffset by remember(segmentStart, segmentEnd) { mutableStateOf(0L) }
    var active by remember { mutableStateOf<RulerHandle?>(null) }
    var showSplit by remember(scissors != null) { mutableStateOf(scissors != null) }
    // Raw (unsnapped) values accumulate during a drag; snapping on every event would add
    // a full 15-minute step per pointer event and run the handle away from the finger.
    var rawStart by remember(segmentStart) { mutableStateOf(segmentStart.toFloat()) }
    var rawEnd by remember(segmentEnd) { mutableStateOf(segmentEnd.toFloat()) }
    var rawCut by remember(scissors) { mutableStateOf(scissors?.toFloat()) }

    val draftStartState = rememberUpdatedState(draftStart)
    val draftEndState = rememberUpdatedState(draftEnd)
    val scissorsState = rememberUpdatedState(scissors)

    fun snap(ms: Long): Long {
        val minute = ms / 60_000L
        return (minute / 15 * 15) * 60_000L
    }

    // Zoom narrows the visible window around the segment; pan slides it. Like the main axis,
    // zoom never adds finer ticks — whole hours, plus quarter hours once zoomed in.
    val zoomFrac = zoomStep / 3f
    val span = (baseSpan.toFloat() * (1f - 0.78f * zoomFrac)).toLong().coerceAtLeast(2 * minDur)
    val baseCenter = (baseStart + baseEnd) / 2L
    val segCenter = (segmentStart + segmentEnd) / 2L
    val wantedCenter = baseCenter + (segCenter - baseCenter) + panOffset
    val half = (span / 2f).toLong()
    val domainStart = (wantedCenter - half).coerceIn(baseStart - 30 * 60_000L, baseEnd - span + 30 * 60_000L)
    val domainEnd = domainStart + span

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "缩放",
                color = OneDayColors.Muted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.width(6.dp))
            RulerZoomButton(text = "−", enabled = zoomStep > 0) { zoomStep = (zoomStep - 1).coerceAtLeast(0) }
            Spacer(Modifier.width(5.dp))
            RulerZoomButton(text = "+", enabled = zoomStep < 3) { zoomStep = (zoomStep + 1).coerceAtMost(3) }
            Spacer(Modifier.width(5.dp))
            Text(
                text = "${zoomStep + 1}/4",
                color = OneDayColors.Muted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "双指缩放 · 拖动空白平移",
                color = OneDayColors.Muted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.height(9.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(rulerHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(OneDayColors.Field)
                // Pinch to zoom, drag empty area to pan — same gesture language as the main axis.
                .pointerInput(zoomStep) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom > 1.12f) zoomStep = (zoomStep + 1).coerceAtMost(3)
                        else if (zoom < 0.89f) zoomStep = (zoomStep - 1).coerceAtLeast(0)
                        if (pan.y != 0f) {
                            val h = size.height.toFloat()
                            val deltaMs = (-pan.y / h * span.toFloat()).toLong()
                            panOffset = (panOffset + deltaMs)
                                .coerceIn(-baseSpan / 2, baseSpan / 2)
                        }
                    }
                },
        ) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            fun px(t: Long): Float = ((t - domainStart).toFloat() / span.toFloat()) * h

            Canvas(modifier = Modifier.fillMaxSize()) {
                fun py(t: Long): Float = ((t - domainStart).toFloat() / span.toFloat()) * h
                val yS = py(draftStartState.value)
                val yE = py(draftEndState.value)
                val corner = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                // neighbours (give / take)
                if (prevStart != null && yS > 0f) {
                    drawRoundRect(
                        color = OneDayColors.UndefinedFill,
                        topLeft = Offset(0f, 0f),
                        size = Size(w, yS),
                        cornerRadius = corner,
                    )
                }
                if (nextEnd != null && yE < h) {
                    drawRoundRect(
                        color = OneDayColors.UndefinedFill,
                        topLeft = Offset(0f, yE),
                        size = Size(w, h - yE),
                        cornerRadius = corner,
                    )
                }
                // this clip
                drawRoundRect(
                    color = OneDayColors.PrimaryContainer,
                    topLeft = Offset(0f, yS),
                    size = Size(w, (yE - yS).coerceAtLeast(1f)),
                    cornerRadius = corner,
                )
                // ticks: whole hours; add quarter hours when zoomed
                val stepMin = if (zoomStep >= 1) 15L else 60L
                val firstTick = ((domainStart + stepMin * 60_000L - 1) / (stepMin * 60_000L)) * stepMin * 60_000L
                var tick = firstTick
                while (tick <= domainEnd) {
                    val y = py(tick)
                    val isHour = tick % (60 * 60_000L) == 0L
                    drawLine(
                        color = OneDayColors.Border.copy(alpha = if (isHour) 0.75f else 0.4f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = if (isHour) 1.dp.toPx() else 0.6.dp.toPx(),
                    )
                    tick += stepMin * 60_000L
                }
                // scissors preview
                scissorsState.value?.let { at ->
                    val yCut = py(at)
                    drawLine(
                        color = OneDayColors.Danger,
                        start = Offset(0f, yCut),
                        end = Offset(w, yCut),
                        strokeWidth = 2.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())),
                    )
                }
            }

            // Hour labels sit in the left gutter, outside the clip's text.
            val labelStep = if (zoomStep >= 1) 60L else 60L
            var lab = ((domainStart + labelStep * 60_000L - 1) / (labelStep * 60_000L)) * labelStep * 60_000L
            while (lab <= domainEnd) {
                Text(
                    text = formatRulerHm(lab, zone),
                    color = OneDayColors.Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.offset(x = 8.dp, y = with(LocalDensity.current) { (px(lab) - 7.dp.toPx()).toDp() }),
                )
                lab += labelStep * 60_000L
            }

            fun handleDelta(handle: RulerHandle, deltaPx: Float, heightPx: Float) {
                val deltaMs = deltaPx / heightPx * span.toFloat()
                when (handle) {
                    RulerHandle.START -> {
                        rawStart = (rawStart + deltaMs).coerceIn(domainStart.toFloat(), (draftEndState.value - minDur).toFloat())
                        onDraft(snap(rawStart.toLong()), draftEndState.value, scissorsState.value)
                    }
                    RulerHandle.END -> {
                        rawEnd = (rawEnd + deltaMs).coerceIn((draftStartState.value + minDur).toFloat(), domainEnd.toFloat())
                        onDraft(draftStartState.value, snap(rawEnd.toLong()), scissorsState.value)
                    }
                    RulerHandle.SCISSORS -> {
                        val at = scissorsState.value ?: return
                        rawCut = (rawCut ?: at.toFloat()).plus(deltaMs)
                            .coerceIn((draftStartState.value + minDur).toFloat(), (draftEndState.value - minDur).toFloat())
                        onDraft(draftStartState.value, draftEndState.value, snap(rawCut!!.toLong()))
                    }
                }
            }

            RulerGrip(
                yPx = px(draftStart),
                heightPx = h,
                label = formatRulerHm(draftStart, zone),
                ink = OneDayColors.PrimaryDark,
                isActive = active == RulerHandle.START,
                onDragDelta = { d, hp -> handleDelta(RulerHandle.START, d, hp) },
                onActiveChange = { active = if (it) RulerHandle.START else null },
            )
            RulerGrip(
                yPx = px(draftEnd),
                heightPx = h,
                label = formatRulerHm(draftEnd, zone),
                ink = OneDayColors.PrimaryDark,
                isActive = active == RulerHandle.END,
                onDragDelta = { d, hp -> handleDelta(RulerHandle.END, d, hp) },
                onActiveChange = { active = if (it) RulerHandle.END else null },
            )
            if (showSplit && scissors != null) {
                RulerGrip(
                    yPx = px(scissors),
                    heightPx = h,
                    label = "✂ " + formatRulerHm(scissors, zone),
                    ink = OneDayColors.Danger,
                    isActive = active == RulerHandle.SCISSORS,
                    onDragDelta = { d, hp -> handleDelta(RulerHandle.SCISSORS, d, hp) },
                    onActiveChange = { active = if (it) RulerHandle.SCISSORS else null },
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "总区间：${formatRulerHm(draftStart, zone)} – ${formatRulerHm(draftEnd, zone)} · 内部切分请在「分段」页完成",
            color = OneDayColors.InkSoft,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = "未保存前不会改动时间轴，点「保存修改」才生效",
            color = OneDayColors.Muted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun RulerZoomButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (enabled) OneDayColors.Sheet else OneDayColors.Field)
            .border(0.5.dp, OneDayColors.Border, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = if (enabled) OneDayColors.Ink else OneDayColors.Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RulerGrip(
    yPx: Float,
    heightPx: Float,
    label: String,
    ink: Color,
    isActive: Boolean,
    onDragDelta: (deltaPx: Float, heightPx: Float) -> Unit,
    onActiveChange: (active: Boolean) -> Unit,
) {
    Box(
        modifier = Modifier
            .offset(y = with(LocalDensity.current) { (yPx - 18.dp.toPx()).toDp() })
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { onActiveChange(true) },
                    onDrag = { _, drag ->
                        onDragDelta(drag.y, heightPx)
                    },
                    onDragEnd = { onActiveChange(false) },
                    onDragCancel = { onActiveChange(false) },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (isActive) 5.dp else 3.dp)
                .background(ink.copy(alpha = if (isActive) 1f else 0.85f)),
        )
        Text(
            text = label,
            color = ink,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(start = 8.dp)
                .background(OneDayColors.Sheet.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

private fun formatRulerHm(ms: Long, zone: ZoneId): String {
    val t = java.time.Instant.ofEpochMilli(ms).atZone(zone)
    return "%02d:%02d".format(t.hour, t.minute)
}


@Composable
fun NoteField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    multiline: Boolean = false,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        textStyle = TextStyle(color = OneDayColors.Ink, fontSize = 14.5.sp, lineHeight = 20.sp),
        cursorBrush = SolidColor(OneDayColors.Primary),
        maxLines = if (multiline) 8 else 3,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (multiline) 108.dp else 46.dp)
                    .background(OneDayColors.Field, RoundedCornerShape(15.dp))
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                if (value.isEmpty()) {
                    Text(text = placeholder, color = OneDayColors.Muted, fontSize = 14.5.sp)
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun SelectedSummaryRow(
    count: Int,
    events: List<EventType>,
    selectedIds: List<String>,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        selectedIds.take(5).forEach { id ->
            val event = events.firstOrNull { it.id == id } ?: return@forEach
            Box(
                Modifier
                    .size(19.dp)
                    .background(Color(event.colorArgb), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = eventIconFor(event.iconKey),
                    contentDescription = event.name,
                    modifier = Modifier.size(11.dp),
                    tint = eventInk(event),
                )
            }
        }
        if (selectedIds.size > 5) {
            Text("+${selectedIds.size - 5}", color = OneDayColors.PrimaryDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(2.dp))
        Text(
            text = when {
                selectedIds.isEmpty() -> "还没有选择事件类型"
                count == 1 -> "已选 1 个时间段"
                else -> "已选 $count 个时间段"
            },
            color = OneDayColors.Muted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

// ---------------------------------------------------------------------------
// Scissor archive sheet (unchanged flow, refreshed palette)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchiveSheet(
    pending: PendingCut,
    events: List<EventType>,
    saving: Boolean,
    zone: ZoneId,
    onCancel: () -> Unit,
    onConfirm: (List<String>, String) -> Unit,
) {
    var selectedIds by remember(pending.liveId, pending.cutAt) { mutableStateOf(emptyList<String>()) }
    var note by remember(pending.liveId, pending.cutAt) { mutableStateOf("") }

    OneDaySheet(
        onDismissRequest = { if (!saving) onCancel() },
        maxHeightFraction = 0.86f,
        header = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SheetDragHandle() }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(OneDayColors.Sun, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCut,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = OneDayColors.Ink,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "标记刚刚的时间段",
                        color = OneDayColors.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${formatRange(pending.rangeStart, pending.cutAt, zone)} · " +
                            formatDuration(pending.cutAt - pending.rangeStart),
                        color = OneDayColors.Muted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 17.sp,
                    )
                }
            }
        },
        footer = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SoftButton(
                    text = "取消",
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    enabled = !saving,
                )
                SolidButton(
                    text = if (saving) "保存中…" else "确定",
                    onClick = { onConfirm(selectedIds, note) },
                    modifier = Modifier.weight(1f),
                    enabled = selectedIds.isNotEmpty() && !saving,
                )
            }
            if (selectedIds.isEmpty()) {
                Text(
                    text = "至少选择一个事件类型后即可确定",
                    color = OneDayColors.Muted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }
        },
    ) {
            Spacer(Modifier.height(6.dp))
            SelectedSummaryRow(selectedIds.size, events, selectedIds)
            Spacer(Modifier.height(8.dp))
            val chipGap = 5.dp
            for (row in events.selectableEvents().sortedBy { it.sortOrder }.chunked(3)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(chipGap),
                ) {
                    for (event in row) {
                        BulkCategoryChip(
                            event = event,
                            modifier = Modifier.weight(1f),
                            selected = event.id in selectedIds,
                            onClick = {
                                selectedIds = if (event.id in selectedIds) selectedIds - event.id else selectedIds + event.id
                            },
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(7.dp))
            }

            Spacer(Modifier.height(12.dp))
            NoteField(
                value = note,
                onValueChange = { if (it.length <= 200) note = it },
                placeholder = "添加说明信息（可选）…",
            )
            Spacer(Modifier.height(4.dp))
    }
}

// ---------------------------------------------------------------------------
// Clip form (shared by add and edit): one single-select category (one chip per save),
// a note with quick tags, and at the bottom a two-handle time track. The track defaults
// to the whole clip; dragging either end inward leaves the leftover sides as "待编辑"
// (unrecorded ghosts) on the timeline.
// ---------------------------------------------------------------------------

private val BULK_CHIP_HEIGHT = 36.dp
// First 6 are the in-use category colours (work/sleep/eat/life/health/entertainment/fun/other),
// shown as row 1.
private val FLAT_PALETTE_COLORS: List<Long> = listOf(
    0xFF3B82F6, 0xFF4F46E5, 0xFFF4511E, 0xFFA66BFF, 0xFF34D399, 0xFFFACC15,
    0xFF94A3B8, 0xFFFB7185, 0xFFF97316, 0xFF22C9B0, 0xFF8B5CF6, 0xFF60A5FA,
)
private const val NOTE_MAX_LENGTH = 300

@Composable
fun AddClipSheet(
    draft: AddClipDraft,
    events: List<EventType>,
    zone: ZoneId,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (List<ClipSaveEntry>) -> Unit,
    onOpenCategoryManager: () -> Unit = {},
) {
    ClipFormSheet(
        startMillis = draft.startMillis,
        endMillis = draft.endMillis,
        zone = zone,
        events = events,
        saving = saving,
        error = error,
        initialSelectedIds = emptyList(),
        initialNote = "",
        resetKey = draft.openedAt,
        isLiveRange = draft.isLiveRange,
        onDismiss = onDismiss,
        onSave = onSave,
        onOpenCategoryManager = onOpenCategoryManager,
    )
}

/**
 * Shared form for both adding and editing clips: one single-select category, note with quick
 * tags, and the time range as the last section. Saving writes exactly one chip covering the
 * chosen range; any time dragged away stays uncovered (rendered as "未记录" ghosts).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClipFormSheet(
    startMillis: Long,
    endMillis: Long,
    zone: ZoneId,
    events: List<EventType>,
    saving: Boolean,
    error: String?,
    initialSelectedIds: List<String>,
    initialNote: String,
    resetKey: Any,
    isLiveRange: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (List<ClipSaveEntry>) -> Unit,
    onOpenCategoryManager: () -> Unit,
) {
    val totalMillis = (endMillis - startMillis).coerceAtLeast(MIN_SEGMENT_DURATION_MS)
    val presetId = remember(resetKey) {
        initialSelectedIds.firstOrNull { id -> events.selectableEvents().any { it.id == id } }
    }
    var selectedId by remember(resetKey) { mutableStateOf(presetId) }
    // Range covered by this chip, relative to the original [startMillis, endMillis) span.
    var rangeStart by remember(resetKey) { mutableLongStateOf(0L) }
    var rangeEnd by remember(resetKey) { mutableLongStateOf(totalMillis) }
    var note by remember(resetKey) { mutableStateOf(initialNote) }
    var localError by remember(resetKey) { mutableStateOf<String?>(null) }
    // Sheet content scroll state + focus watch: when the note field gains focus (keyboard
    // opens), scroll the content to the top so the time-range section stays visible.
    val contentScroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    val displayedError = localError ?: error
    val selectedEvent = events.firstOrNull { it.id == selectedId }
    // With the keyboard up the sheet shrinks above it; fall back to the scrollable layout there
    // so the focused note field can be scrolled into view. With the keyboard down the content
    // column is fixed-height.
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // Keyboard opening: the sheet shrinks above the keyboard. Jump the content to the very top
    // (the category section) so the whole form stays readable and scrollable; the time section
    // is revealed by scrolling a little further down.
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            contentScroll.scrollTo(0)
            delay(120)
            contentScroll.scrollTo(0)
        }
    }

    fun attemptSave() {
        val id = selectedId
        if (id == null) {
            localError = "请选择一个分类"
            return
        }
        val from = startMillis + rangeStart
        val to = startMillis + rangeEnd
        if (to - from < MIN_SEGMENT_DURATION_MS) {
            localError = "每个时间段不能为空"
            return
        }
        localError = null
        onSave(
            listOf(
                ClipSaveEntry(
                    startMillis = from,
                    endMillis = to,
                    eventId = id,
                    note = note.trim(),
                )
            )
        )
    }

    Box(Modifier.fillMaxSize()) {
    OneDaySheet(
        onDismissRequest = { if (!saving) onDismiss() },
        // Keyboard up: a fixed sheet height (relative to the IME-reduced viewport) keeps the
        // content column bounded so it actually scrolls; down: the regular 0.74 sheet.
        fixedHeightFraction = if (imeVisible) 0.92f else 0.74f,
        maxHeightFraction = if (imeVisible) 0.96f else 0.94f,
        fillContent = true,
        scrollContent = true,
        contentScrollState = contentScroll,
        headerEndPadding = 16.dp,
        header = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                SheetCloseButton(onClick = onDismiss, enabled = !saving)
            }
        },
        footer = {
            Column(Modifier.fillMaxWidth()) {
                if (displayedError != null) {
                    Text(
                        text = displayedError,
                        color = OneDayColors.Danger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                SolidButton(
                    text = if (saving) "保存中…" else "保存",
                    onClick = { attemptSave() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving && selectedId != null,
                )
            }
        },
    ) {
        Spacer(Modifier.height(2.dp))
        // ---- 1 · 完成的事情（单选） ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "完成的事情",
                color = OneDayColors.Ink,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(onClick = onOpenCategoryManager),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = null,
                    tint = OneDayColors.Primary,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "编辑",
                    color = OneDayColors.Primary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        // Strict 3-column grid (9 categories → 3×3): chunk into rows so float rounding can
        // never wrap a fourth chip. Beyond 3 rows the grid scrolls inside its own box.
        val gridCells: List<EventType> = events.selectableEvents().sortedBy { it.sortOrder }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().heightIn(max = 156.dp)) {
            val chipGap = 5.dp
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(2.dp))
                for (row in gridCells.chunked(3)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(chipGap),
                    ) {
                        for (event in row) {
                            BulkCategoryChip(
                                event = event,
                                modifier = Modifier.weight(1f),
                                selected = event.id == selectedId,
                                onClick = {
                                    localError = null
                                    selectedId = if (selectedId == event.id) null else event.id
                                },
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(7.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---- 2 · 说明信息 ----
        Text(
            text = "说明信息",
            color = OneDayColors.Ink,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.height(6.dp))
        // Fixed-height note keeps the time section at the bottom from jumping.
        BasicTextField(
            value = note,
            onValueChange = { if (it.length <= NOTE_MAX_LENGTH) note = it },
            singleLine = false,
            textStyle = TextStyle(
                color = OneDayColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 21.sp,
            ),
            cursorBrush = SolidColor(OneDayColors.Primary),
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(OneDayColors.Field, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopStart) {
                    if (note.isEmpty()) {
                        Text("说明信息", color = OneDayColors.Muted, fontSize = 15.sp, lineHeight = 21.sp)
                    }
                    // Always compose inner(): the blinking cursor is drawn by inner(), so
                    // hiding it on an empty field would make the cursor disappear completely.
                    inner()
                }
            },
        )
        Spacer(Modifier.height(16.dp))

        // ---- 3 · 时间（表单最底部） ----
        TimeRangeSection(
            startMillis = startMillis,
            totalMillis = totalMillis,
            zone = zone,
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            event = selectedEvent,
            isLiveRange = isLiveRange,
            placeholderKind = if (selectedEvent == null && !isLiveRange) {
                RangePlaceholderKind.Pending
            } else RangePlaceholderKind.None,
            onCommit = { s, e ->
                rangeStart = s
                rangeEnd = e
                localError = null
            },
        )
        Spacer(Modifier.height(2.dp))
    }
    }
}

@Composable
private fun BulkCategoryChip(
    event: EventType,
    modifier: Modifier = Modifier,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val fill = if (selected) Color(event.colorArgb) else Color(0xFFFAF7FE)
    val ink = if (selected) OneDayColors.White else OneDayColors.Ink
    Box(
        modifier = modifier
            .height(BULK_CHIP_HEIGHT)
            .clip(RoundedCornerShape(10.dp))
            .background(fill)
            .border(
                width = if (selected) 0.dp else 0.5.dp,
                color = if (selected) Color.Transparent else Color(0xFFEEE6F8),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 1.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .background(if (selected) ink.copy(alpha = 0.55f) else Color(event.colorArgb), CircleShape),
            )
            Text(
                text = event.name,
                color = ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** Dashed rounded outline, used for the live chip and for "待编辑" leftovers in the time track. */
@Composable
private fun DashedRoundedOutline(
    shape: RoundedCornerShape,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 1.2.dp,
    dashOn: Dp = 4.dp,
    dashOff: Dp = 3.dp,
) {
    Canvas(modifier) {
        val stroke = strokeWidth.toPx()
        if (size.width < stroke * 2f || size.height < stroke * 2f) return@Canvas
        val inset = stroke / 2f
        val innerMin = minOf(size.width, size.height) - inset * 2f
        fun radiusOf(corner: androidx.compose.foundation.shape.CornerSize): Float =
            (corner.toPx(Size(maxOf(0f, innerMin), maxOf(0f, innerMin)), this) - inset).coerceAtLeast(0f)
        val tl = radiusOf(shape.topStart)
        val tr = radiusOf(shape.topEnd)
        val br = radiusOf(shape.bottomEnd)
        val bl = radiusOf(shape.bottomStart)
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(inset, inset, size.width - inset, size.height - inset),
                    topLeft = CornerRadius(tl, tl),
                    topRight = CornerRadius(tr, tr),
                    bottomRight = CornerRadius(br, br),
                    bottomLeft = CornerRadius(bl, bl),
                )
            )
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = stroke,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashOn.toPx(), dashOff.toPx()), 0f),
            ),
        )
    }
}

private val RANGE_TRACK_HEIGHT = 46.dp
private val RANGE_HANDLE_HIT = 28.dp
private val RANGE_HANDLE_WIDTH = 13.dp
private val RANGE_HANDLE_HEIGHT = 34.dp

/** What the chip's own body should look like when no category is selected yet. */
enum class RangePlaceholderKind { None, Pending, Empty }

/**
 * Part 3 of the clip form: shown start/end, duration pill, and a horizontal track with two
 * draggable end handles. Leftovers on either side are drawn as dashed "待编辑" areas.
 */
@Composable
private fun TimeRangeSection(
    startMillis: Long,
    totalMillis: Long,
    zone: ZoneId,
    rangeStart: Long,
    rangeEnd: Long,
    event: EventType?,
    isLiveRange: Boolean,
    placeholderKind: RangePlaceholderKind = RangePlaceholderKind.None,
    onCommit: (Long, Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val safeTotal = totalMillis.coerceAtLeast(1L)
    // Drag preview lives here so dragging only recomposes this section, not the whole sheet.
    var preview by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var dragging by remember { mutableStateOf<Int?>(null) }
    val latestRange by rememberUpdatedState(rangeStart to rangeEnd)
    val latestCommit by rememberUpdatedState(onCommit)
    LaunchedEffect(safeTotal) {
        preview = null
        dragging = null
    }
    val shownStart = preview?.first ?: rangeStart
    val shownEnd = preview?.second ?: rangeEnd

    // Section label doubles as the live duration readout while either handle is dragged.
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "时长(${formatDuration(shownEnd - shownStart)})",
            color = OneDayColors.Ink,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
    Spacer(Modifier.height(8.dp))

    fun beginDrag(handle: Int): Long {
        dragging = handle
        val current = latestRange
        preview = current
        return if (handle == 0) current.first else current.second
    }

    fun moveDrag(handle: Int, value: Long) {
        val (s0, e0) = latestRange
        preview = if (handle == 0) {
            value.coerceIn(0L, e0 - MIN_SEGMENT_DURATION_MS) to e0
        } else {
            s0 to value.coerceIn(s0 + MIN_SEGMENT_DURATION_MS, safeTotal)
        }
    }

    fun endDrag(handle: Int) {
        dragging = null
        // Release stops right where the finger left it (no minute snapping): drag exactly
        // 1:1, only clamped to the track bounds.
        val dragged = preview ?: return
        val (s0, e0) = latestRange
        val committed = if (handle == 0) {
            dragged.first.coerceIn(0L, e0 - MIN_SEGMENT_DURATION_MS) to e0
        } else {
            s0 to dragged.second.coerceIn(s0 + MIN_SEGMENT_DURATION_MS, safeTotal)
        }
        latestCommit(committed.first, committed.second)
        preview = null
    }

    fun cancelDrag(handle: Int) {
        dragging = null
        preview = null
    }

    RangeTrack(
        totalMillis = safeTotal,
        shownStart = shownStart,
        shownEnd = shownEnd,
        event = event,
        isLiveRange = isLiveRange,
        placeholderKind = placeholderKind,
        dragging = dragging,
        onDragStart = ::beginDrag,
        onDragMove = ::moveDrag,
        onDragEnd = ::endDrag,
        onDragCancel = ::cancelDrag,
    )
    Spacer(Modifier.height(4.dp))
    // Only the two set bounds are shown: they sit under the track ends and follow the handle
    // positions live while dragging. No original-range row.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth.coerceAtLeast(1.dp)
        val labelW = 56.dp
        val startX = width * (shownStart.toFloat() / safeTotal).coerceIn(0f, 1f)
        val endX = width * (shownEnd.toFloat() / safeTotal).coerceIn(0f, 1f)
        // Start label: right edge pinned to its handle, flipped inward near the left edge.
        Box(
            modifier = Modifier
                .offset(x = (startX - labelW).coerceAtLeast(0.dp))
                .width(labelW),
            contentAlignment = if (startX >= labelW) Alignment.TopEnd else Alignment.TopStart,
        ) {
            Text(
                text = formatHm(startMillis + shownStart, zone),
                color = if (preview != null) OneDayColors.PrimaryDark else OneDayColors.InkSoft,
                fontSize = 10.5.sp,
                fontWeight = if (preview != null) FontWeight.ExtraBold else FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
        // End label: left edge pinned to its handle, flipped inward near the right edge.
        Box(
            modifier = Modifier
                .offset(x = endX.coerceAtMost(width - labelW))
                .width(labelW),
            contentAlignment = if (endX <= width - labelW) Alignment.TopStart else Alignment.TopEnd,
        ) {
            Text(
                text = formatHm(startMillis + shownEnd, zone),
                color = if (preview != null) OneDayColors.PrimaryDark else OneDayColors.InkSoft,
                fontSize = 10.5.sp,
                fontWeight = if (preview != null) FontWeight.ExtraBold else FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

/**
 * The horizontal time bar: "待编辑" leftovers on both ends, the coloured chip in the middle and
 * a white grip handle at each of its ends. Dragging follows the finger 1:1; snapping happens
 * in the parent once the finger lifts.
 */
@Composable
private fun RangeTrack(
    totalMillis: Long,
    shownStart: Long,
    shownEnd: Long,
    event: EventType?,
    isLiveRange: Boolean,
    placeholderKind: RangePlaceholderKind = RangePlaceholderKind.None,
    dragging: Int?,
    onDragStart: (Int) -> Long,
    onDragMove: (Int, Long) -> Unit,
    onDragEnd: (Int) -> Unit,
    onDragCancel: (Int) -> Unit,
) {
    val safeTotal = totalMillis.coerceAtLeast(1L)
    val density = LocalDensity.current
    fun frac(v: Long): Float = (v.toFloat() / safeTotal).coerceIn(0f, 1f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(RANGE_TRACK_HEIGHT),
    ) {
        // The track and chip now span the full row width — no side insets for the handles.
        val barWidth = maxWidth.coerceAtLeast(1.dp)
        val barWidthPx = with(density) { barWidth.toPx() }
        val startX = barWidth * frac(shownStart)
        val curWidth = (barWidth * frac(shownEnd - shownStart)).coerceAtLeast(1.dp)
        val endX = barWidth * frac(shownEnd)

        // Track bed.
        Box(
            modifier = Modifier
                .width(barWidth)
                .height(RANGE_TRACK_HEIGHT)
                .clip(RoundedCornerShape(12.dp))
                .background(OneDayColors.Field),
        )

        // The one chip being edited. 待编辑 uses the same grey dashed look as the timeline.
        val curFill = when {
            event != null -> Color(event.colorArgb)
            isLiveRange -> OneDayColors.LiveFill
            placeholderKind == RangePlaceholderKind.Pending -> OneDayColors.UndefinedFill.copy(alpha = 0.38f)
            placeholderKind == RangePlaceholderKind.Empty -> OneDayColors.UndefinedFill.copy(alpha = 0.55f)
            else -> OneDayColors.UndefinedFill
        }
        val curInk = when {
            event != null -> OneDayColors.White
            isLiveRange -> OneDayColors.LiveText
            else -> OneDayColors.UndefinedText
        }
        val curLabel = when {
            event != null -> event.name
            isLiveRange -> "进行中"
            placeholderKind == RangePlaceholderKind.Pending -> "待编辑"
            placeholderKind == RangePlaceholderKind.Empty -> "（空）"
            else -> "未选分类"
        }
        val curOutline = when {
            event == null && isLiveRange -> OneDayColors.LiveBorder to (2.dp to (7.dp to 5.dp))
            event == null && placeholderKind == RangePlaceholderKind.Pending ->
                OneDayColors.UndefinedBorder to (1.1.dp to (6.dp to 5.dp))
            event == null && placeholderKind == RangePlaceholderKind.Empty ->
                OneDayColors.UndefinedBorder to (1.4.dp to (6.dp to 5.dp))
            else -> null
        }
        Box(
            modifier = Modifier
                .offset(x = startX)
                .width(curWidth)
                .height(RANGE_TRACK_HEIGHT)
                .clip(RoundedCornerShape(11.dp))
                .background(curFill),
            contentAlignment = Alignment.Center,
        ) {
            if (curOutline != null) {
                val (stroke, dashes) = curOutline.second
                DashedRoundedOutline(
                    shape = RoundedCornerShape(11.dp),
                    color = curOutline.first,
                    modifier = Modifier.matchParentSize(),
                    strokeWidth = stroke,
                    dashOn = dashes.first,
                    dashOff = dashes.second,
                )
            }
            if (curWidth >= 48.dp) {
                Text(
                    text = curLabel,
                    color = curInk,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }

        // Two grips: drag either one to move this chip's start or end.
        for (handle in 0..1) {
            val center = if (handle == 0) startX else endX
            val active = dragging == handle
            Box(
                modifier = Modifier
                    .offset(x = center - RANGE_HANDLE_HIT / 2)
                    .width(RANGE_HANDLE_HIT)
                    .height(RANGE_TRACK_HEIGHT)
                    .zIndex(1f)
                    .pointerInput(handle, safeTotal, barWidthPx) {
                        var base = 0L
                        var accumulated = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                accumulated = 0f
                                base = onDragStart(handle)
                            },
                            onHorizontalDrag = { _, dragAmount ->
                                accumulated += dragAmount
                                val deltaMs = (accumulated / barWidthPx * safeTotal).roundToLong()
                                onDragMove(handle, base + deltaMs)
                            },
                            onDragEnd = { onDragEnd(handle) },
                            onDragCancel = { onDragCancel(handle) },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(RANGE_HANDLE_WIDTH)
                        .height(RANGE_HANDLE_HEIGHT)
                        .shadow(if (active) 5.dp else 2.dp, RoundedCornerShape(7.dp))
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) OneDayColors.Primary else OneDayColors.White)
                        .border(2.dp, OneDayColors.Primary, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(2.dp)
                            .height(13.dp)
                            .background(
                                color = if (active) OneDayColors.White else OneDayColors.Primary,
                                shape = RoundedCornerShape(1.dp),
                            ),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Clip editor: identical form to the add sheet, pre-filled with the existing clip.
// ---------------------------------------------------------------------------

@Composable
fun ClipEditSheet(
    segment: TimeSegment,
    events: List<EventType>,
    zone: ZoneId,
    openedAt: Long,
    draftStartMillis: Long,
    draftEndMillis: Long,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (List<ClipSaveEntry>) -> Unit,
    onOpenCategoryManager: () -> Unit = {},
) {
    val live = segment.endMillis == null
    val effectiveEnd = if (live) openedAt else draftEndMillis
    // Blank slots (virtual gaps, cleared clips, "待补充" placeholders): no preselected category.
    val pendingPlaceholder = segment.eventId == PENDING_EVENT_ID
    val initialIds = if (pendingPlaceholder || segment.isPendingEdit()) emptyList() else listOfNotNull(segment.eventId)
    val initialNoteValue = if (pendingPlaceholder && segment.note.isBlank()) "" else segment.note
    ClipFormSheet(
        startMillis = draftStartMillis,
        endMillis = effectiveEnd,
        zone = zone,
        events = events,
        saving = saving,
        error = error,
        initialSelectedIds = initialIds,
        initialNote = initialNoteValue,
        resetKey = Pair(segment.id, openedAt),
        isLiveRange = live,
        onDismiss = onDismiss,
        onSave = onSave,
        onOpenCategoryManager = onOpenCategoryManager,
    )
}

// ---------------------------------------------------------------------------
// Flat tag editor: an independent tag owns its name and colour. No group concept.
// ---------------------------------------------------------------------------

private fun rgbToHsv(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == r -> ((g - b) / delta) % 6f
        max == g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    }.let { ((it * 60f) + 360f) % 360f }
    val saturation = if (max == 0f) 0f else delta / max
    return floatArrayOf(hue, saturation, max)
}

/** Formats a Compose Color as an uppercase #RRGGBB hex string. */
private fun formatColorHex(color: Color): String =
    "#%06X".format(color.toArgb() and 0xFFFFFF)

/** Parses a #RRGGBB (or bare RRGGBB) hex string; returns null unless all six digits are valid. */
private fun parseColorHex(input: String): Color? {
    val hex = input.trim().removePrefix("#")
    if (hex.length != 6 || !hex.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
    return Color((0xFF000000L or hex.toLong(16)).toInt())
}

/** Editable #RRGGBB field: shows the live hex code and commits as soon as six digits are valid. */
@Composable
private fun HexColorField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = { raw ->
            val clean = raw.filter { it == '#' || it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                .replace("#", "")
                .take(6)
            onValueChange("#$clean")
        },
        singleLine = true,
        textStyle = TextStyle(
            color = OneDayColors.Ink,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
        ),
        cursorBrush = SolidColor(OneDayColors.Primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        modifier = modifier,
        decorationBox = { inner ->
            if (value == "#") {
                Text("#RRGGBB", color = OneDayColors.Muted, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
            }
            inner()
        },
    )
}

/** Hue strip + saturation/value square. Pure Compose drawing — shared by Android and desktop. */
@Composable
private fun HsvColorPicker(current: Color, onPick: (Color) -> Unit) {
    val initial = remember(current) { rgbToHsv(current) }
    var hue by remember(current) { mutableStateOf(initial[0]) }
    var saturation by remember(current) { mutableStateOf(initial[1]) }
    var value by remember(current) { mutableStateOf(initial[2]) }

    fun commit(h: Float, s: Float, v: Float) {
        hue = h
        saturation = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        onPick(Color.hsv(h, saturation, value))
    }

    Column {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(20.dp)
                .clip(RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            commit((offset.x / size.width * 360f).coerceIn(0f, 359f), saturation, value)
                        },
                        onDrag = { change, _ ->
                            commit((change.position.x / size.width * 360f).coerceIn(0f, 359f), saturation, value)
                        },
                    )
                }
                .background(
                    Brush.horizontalGradient((0..12).map { Color.hsv(it * 30f, 1f, 1f) }),
                    RoundedCornerShape(10.dp),
                ),
        ) {
            Box(
                Modifier
                    .offset(x = maxWidth * (hue / 360f) - 10.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.5.dp, Color.Black.copy(alpha = 0.35f), CircleShape),
            )
        }
        Spacer(Modifier.height(9.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    fun pick(x: Float, y: Float) {
                        commit(hue, x / size.width, 1f - y / size.height)
                    }
                    detectDragGestures(
                        onDragStart = { pick(it.x, it.y) },
                        onDrag = { change, _ -> pick(change.position.x, change.position.y) },
                    )
                }
                .background(Color.hsv(hue, 1f, 1f))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White)))
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            )
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .offset(x = maxWidth * saturation - 10.dp, y = maxHeight * (1f - value) - 10.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.hsv(hue, saturation, value))
                        .border(2.dp, Color.White, CircleShape),
                )
            }
        }
    }
}

private data class BuiltinColorChange(
    val name: String,
    val fromArgb: Long,
    val toArgb: Long,
)

/** Full-screen standalone page for managing categories, entered from the "编辑" action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryManageScreen(
    events: List<EventType>,
    onDismiss: () -> Unit,
    onSaveCategory: (EventType) -> Unit,
    onDeleteCategory: (String) -> Unit,
    onReorderCategories: (List<String>) -> Unit = {},
    onResetDefaultColors: () -> Unit = {},
) {
    var ordered by remember { mutableStateOf(events.selectableEvents().sortedBy { it.sortOrder }) }
    var confirmResetColors by remember { mutableStateOf(false) }
    val defaultColors = remember { DEFAULT_EVENTS.associateBy { it.id } }
    val changedBuiltins = remember(events) {
        events.mapNotNull { event ->
            val def = defaultColors[event.id]
            if (def != null && def.id != PENDING_EVENT_ID && event.colorArgb != def.colorArgb) {
                BuiltinColorChange(event.name, event.colorArgb, def.colorArgb)
            } else null
        }
    }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragActive by remember { mutableStateOf(false) }
    LaunchedEffect(events) {
        if (!dragActive) ordered = events.selectableEvents().sortedBy { it.sortOrder }
    }
    val orderedState = rememberUpdatedState(ordered)
    val reorderState = rememberUpdatedState(onReorderCategories)
    var editingTag by remember { mutableStateOf<EventType?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<EventType?>(null) }
    var dragOffsetX by remember { mutableStateOf(0f) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var dragBaseXPx by remember { mutableStateOf(0f) }
    var dragBaseYPx by remember { mutableStateOf(0f) }
    var dragStartIndex by remember { mutableIntStateOf(-1) }
    // A long-press drag must never fall through into a click (which now opens the editor).
    var suppressClickUntil by remember { mutableLongStateOf(0L) }
    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Sheet)
            .statusBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        tint = OneDayColors.Ink,
                    )
                }
                Text(
                    text = "编辑分类",
                    color = OneDayColors.Ink,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "恢复默认配色",
                    color = OneDayColors.Primary,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clickable {
                            if (changedBuiltins.isEmpty()) onResetDefaultColors()
                            else confirmResetColors = true
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(OneDayColors.Border))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "长按拖动排序",
                    color = OneDayColors.Muted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 2.dp),
                )
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val chipGap = 5.dp
                    val rowGap = 7.dp
                    val cellWidth = (maxWidth - chipGap * 2) / 3
                    val stepX = cellWidth + chipGap
                    val stepY = BULK_CHIP_HEIGHT + rowGap
                    val stepXPx = with(density) { stepX.toPx() }
                    val stepYPx = with(density) { stepY.toPx() }
                    val gridCells: List<EventType> = ordered
                    // Last cell is the fixed "add" tile, so the grid has one extra cell.
                    val gridRows = (gridCells.size + 1 + 2) / 3
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(stepY * gridRows.toFloat() - rowGap),
                    ) {
                        gridCells.forEachIndexed { index, event ->
                            key(event.id) {
                                val col = index % 3
                                val row = index / 3
                                val targetXPx = with(density) { (stepX * col.toFloat()).toPx() }
                                val targetYPx = with(density) { (stepY * row.toFloat()).toPx() }
                                val isDragging = draggingId == event.id
                                Box(
                                    modifier = Modifier
                                        .width(cellWidth)
                                        .height(BULK_CHIP_HEIGHT)
                                        .zIndex(if (isDragging) 1f else 0f)
                                        .graphicsLayer {
                                            translationX = (if (isDragging) dragBaseXPx else targetXPx) +
                                                (if (isDragging) dragOffsetX else 0f)
                                            translationY = (if (isDragging) dragBaseYPx else targetYPx) +
                                                (if (isDragging) dragOffsetY else 0f)
                                            val s = if (isDragging) 1.04f else 1f
                                            scaleX = s
                                            scaleY = s
                                            shadowElevation = if (isDragging) 8.dp.toPx() else 0f
                                        }
                                        .clip(RoundedCornerShape(10.dp))
                                        .then(
                                            Modifier.pointerInput(event.id) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        draggingId = event.id
                                                        dragActive = true
                                                        suppressClickUntil = Long.MAX_VALUE
                                                        dragOffsetX = 0f
                                                        dragOffsetY = 0f
                                                        dragStartIndex = orderedState.value.indexOfFirst { it.id == event.id }
                                                        dragBaseXPx = (dragStartIndex % 3) * stepXPx
                                                        dragBaseYPx = (dragStartIndex / 3) * stepYPx
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragOffsetX += dragAmount.x
                                                        dragOffsetY += dragAmount.y
                                                    },
                                                    onDragEnd = {
                                                        val list = orderedState.value
                                                        if (dragStartIndex >= 0 && stepXPx > 0f && stepYPx > 0f) {
                                                            val startCol = dragStartIndex % 3
                                                            val startRow = dragStartIndex / 3
                                                            val col = (startCol + (dragOffsetX / stepXPx).roundToInt()).coerceIn(0, 2)
                                                            val row = (startRow + (dragOffsetY / stepYPx).roundToInt())
                                                                .coerceIn(0, list.lastIndex / 3)
                                                            val target = (row * 3 + col).coerceIn(0, list.lastIndex)
                                                            val current = list.indexOfFirst { it.id == event.id }
                                                            if (target != current && current >= 0) {
                                                                ordered = list.toMutableList().also { mutable ->
                                                                    mutable.add(target, mutable.removeAt(current))
                                                                }
                                                                reorderState.value(ordered.map { it.id })
                                                            }
                                                        }
                                                        draggingId = null
                                                        dragOffsetX = 0f
                                                        dragOffsetY = 0f
                                                        dragStartIndex = -1
                                                        dragActive = false
                                                        suppressClickUntil = System.currentTimeMillis() + 250
                                                    },
                                                    onDragCancel = {
                                                        draggingId = null
                                                        dragOffsetX = 0f
                                                        dragOffsetY = 0f
                                                        dragStartIndex = -1
                                                        dragActive = false
                                                        suppressClickUntil = System.currentTimeMillis() + 250
                                                    },
                                                )
                                            }
                                        )
                                ) {
                                    BulkCategoryChip(
                                        event = event,
                                        modifier = Modifier.fillMaxWidth(),
                                        selected = false,
                                        onClick = {
                                            if (System.currentTimeMillis() >= suppressClickUntil) {
                                                editingTag = event
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        // Fixed "添加" cell at the end of the grid — styled like a chip but never draggable.
                        val addCol = gridCells.size % 3
                        val addRow = gridCells.size / 3
                        Box(
                            modifier = Modifier
                                .width(cellWidth)
                                .height(BULK_CHIP_HEIGHT)
                                .offset(
                                    x = stepX * addCol,
                                    y = stepY * addRow,
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(OneDayColors.Sheet)
                                .border(1.dp, OneDayColors.Primary.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .clickable { adding = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = OneDayColors.Primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "添加",
                                    color = OneDayColors.Primary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (confirmResetColors) {
        AlertDialog(
            onDismissRequest = { confirmResetColors = false },
            containerColor = OneDayColors.Sheet,
            shape = RoundedCornerShape(10.dp),
            title = {
                Text(
                    text = "恢复默认配色",
                    color = OneDayColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Column {
                    Text(
                        text = "将把 ${changedBuiltins.size} 项内建分类的颜色恢复为默认配色，名称、排序与自定义分类不变；历史记录的颜色会同步更新。",
                        color = OneDayColors.InkSoft,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (change in changedBuiltins) {
                            val fromColor = Color(change.fromArgb.toInt())
                            val toColor = Color(change.toArgb.toInt())
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(OneDayColors.Field)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(fromColor)
                                        .border(1.dp, OneDayColors.InkSoft.copy(alpha = 0.25f), CircleShape),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = change.name,
                                    color = OneDayColors.Ink,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "${formatColorHex(fromColor)} → ${formatColorHex(toColor)}",
                                    color = OneDayColors.Muted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(toColor)
                                        .border(1.dp, OneDayColors.InkSoft.copy(alpha = 0.25f), CircleShape),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                AuxButton(
                    text = "恢复",
                    tone = AuxButtonTone.Primary,
                    onClick = {
                        confirmResetColors = false
                        onResetDefaultColors()
                    },
                    contentPadding = PaddingValues(horizontal = 18.dp),
                )
            },
            dismissButton = {
                AuxButton(
                    text = "取消",
                    tone = AuxButtonTone.Soft,
                    onClick = { confirmResetColors = false },
                    contentPadding = PaddingValues(horizontal = 18.dp),
                )
            },
        )
    }

    val pendingDelete = confirmDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = OneDayColors.Sheet,
            shape = RoundedCornerShape(10.dp),
            title = {
                Text(
                    text = "删除分类",
                    color = OneDayColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Text(
                    text = "将删除「${pendingDelete.name}」，使用该分类且无备注的记录会变成未记录。",
                    color = OneDayColors.InkSoft,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                AuxButton(
                    text = "删除",
                    tone = AuxButtonTone.Danger,
                    onClick = {
                        onDeleteCategory(pendingDelete.id)
                        confirmDelete = null
                    },
                    contentPadding = PaddingValues(horizontal = 18.dp),
                )
            },
            dismissButton = {
                AuxButton(
                    text = "取消",
                    tone = AuxButtonTone.Soft,
                    onClick = { confirmDelete = null },
                    contentPadding = PaddingValues(horizontal = 18.dp),
                )
            },
        )
    }

    if (adding) {
        CategoryDialog(
            initialTag = null,
            onDismiss = { adding = false },
            onSave = { updated ->
                onSaveCategory(updated)
                adding = false
            },
        )
    }
    if (editingTag != null) {
        CategoryDialog(
            initialTag = editingTag,
            onDismiss = { editingTag = null },
            onSave = { updated ->
                onSaveCategory(updated)
                editingTag = null
            },
            onDelete = { tag ->
                editingTag = null
                confirmDelete = tag
            },
        )
    }
}

/** Compact in-page dialog for adding or editing a category on the management page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    initialTag: EventType?,
    onDismiss: () -> Unit,
    onSave: (EventType) -> Unit,
    onDelete: ((EventType) -> Unit)? = null,
) {
    var name by remember(initialTag?.id) { mutableStateOf(initialTag?.name.orEmpty()) }
    var color by remember(initialTag?.id) {
        mutableStateOf(Color(initialTag?.colorArgb ?: FLAT_PALETTE_COLORS.first()))
    }
    var hexInput by remember(initialTag?.id) { mutableStateOf(formatColorHex(color)) }
    fun selectColor(next: Color) {
        color = next
        hexInput = formatColorHex(next)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 26.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(OneDayColors.Sheet)
                    .padding(horizontal = 22.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = if (initialTag == null) "添加分类" else "编辑分类",
                    color = OneDayColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(Modifier.height(14.dp))
                Text("名称", color = OneDayColors.InkSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(OneDayColors.Field, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { if (it.length <= 16) name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = OneDayColors.Ink, fontSize = 15.sp),
                        modifier = Modifier.fillMaxWidth(),
                        cursorBrush = SolidColor(OneDayColors.Primary),
                        decorationBox = { inner ->
                            if (name.isEmpty()) Text("例如：整理房间", color = OneDayColors.Muted, fontSize = 15.sp)
                            inner()
                        },
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text("颜色", color = OneDayColors.InkSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(OneDayColors.Field)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(1.dp, OneDayColors.InkSoft.copy(alpha = 0.25f), CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                    HexColorField(
                        value = hexInput,
                        onValueChange = { text ->
                            hexInput = text
                            parseColorHex(text)?.let { selectColor(it) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    for (row in FLAT_PALETTE_COLORS.chunked(6)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            for (argb in row) {
                                val selected = color.toArgb().toLong() and 0xFFFFFFFFL == argb
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .then(
                                            if (selected) Modifier.border(2.dp, OneDayColors.Ink, CircleShape) else Modifier
                                        )
                                        .clickable { selectColor(Color(argb)) },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HsvColorPicker(current = color, onPick = { selectColor(it) })
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (initialTag != null && onDelete != null) {
                        AuxButton(
                            text = "删除",
                            tone = AuxButtonTone.DangerSoft,
                            onClick = { onDelete(initialTag) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        )
                    }
                    AuxButton(
                        text = "取消",
                        tone = AuxButtonTone.Soft,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    )
                    AuxButton(
                        text = "保存",
                        tone = AuxButtonTone.Primary,
                        enabled = name.trim().isNotEmpty(),
                        onClick = {
                            val argb = color.toArgb().toLong() and 0xFFFFFFFFL
                            val base = initialTag ?: EventType(
                                id = "custom-${System.currentTimeMillis()}",
                                name = "",
                                colorArgb = argb,
                                iconKey = "label",
                                sortOrder = 999,
                                builtin = false,
                                groupId = "other",
                            )
                            onSave(base.copy(name = name.trim(), colorArgb = argb))
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

/** System Back interceptor for the full-screen category editor page (shared with desktop source). */
object CategoryEditorBack {
    var active: (() -> Unit)? = null
}

/** Full-screen standalone page for adding or editing a category: name + group + colour + delete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditorSheet(
    tag: EventType?,
    isNew: Boolean,
    existingTags: List<EventType>,
    onDismiss: () -> Unit,
    onSave: (EventType) -> Unit,
    onDelete: (EventType) -> Unit,
) {
    var name by remember(tag?.id, isNew) { mutableStateOf(if (isNew) "" else tag?.name.orEmpty()) }
    var color by remember(tag?.id, isNew) {
        mutableStateOf(Color(tag?.colorArgb ?: FLAT_PALETTE_COLORS.first()))
    }
    // Tags have no user-picked icon: new tags get the neutral "label" glyph, existing ones
    // keep whatever icon they already had so historical records still render as before.
    val iconKey = tag?.iconKey ?: "label"

    LaunchedEffect(Unit) {
        CategoryEditorBack.active = onDismiss
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            CategoryEditorBack.active = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Sheet)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AuxButton(
                    text = "返回",
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    tone = AuxButtonTone.Soft,
                    onClick = onDismiss,
                    height = 42.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (isNew) "添加分类" else "编辑分类",
                    color = OneDayColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                AuxButton(
                    text = "保存",
                    tone = AuxButtonTone.Primary,
                    enabled = name.trim().isNotEmpty(),
                    onClick = {
                        val argb = color.toArgb().toLong() and 0xFFFFFFFFL
                        val base = tag ?: EventType(
                            id = "custom-${System.currentTimeMillis()}",
                            name = "",
                            colorArgb = argb,
                            iconKey = iconKey,
                            sortOrder = 999,
                            builtin = false,
                        )
                        onSave(base.copy(name = name.trim(), colorArgb = argb, iconKey = iconKey, groupId = tag?.groupId ?: "other"))
                    },
                    height = 42.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                Text("名称", color = OneDayColors.InkSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(OneDayColors.Field, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { if (it.length <= 16) name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = OneDayColors.Ink, fontSize = 15.sp),
                        modifier = Modifier.fillMaxWidth(),
                        cursorBrush = SolidColor(OneDayColors.Primary),
                        decorationBox = { inner ->
                            if (name.isEmpty()) Text("例如：整理房间", color = OneDayColors.Muted, fontSize = 15.sp)
                            inner()
                        },
                    )
                }
                Spacer(Modifier.height(16.dp))
                Spacer(Modifier.height(16.dp))
                Text("颜色", color = OneDayColors.InkSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(9.dp))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    for (row in FLAT_PALETTE_COLORS.chunked(6)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            for (argb in row) {
                                val selected = color.toArgb().toLong() and 0xFFFFFFFFL == argb
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .then(
                                            if (selected) Modifier.border(2.dp, OneDayColors.Ink, CircleShape) else Modifier
                                        )
                                        .clickable { color = Color(argb) }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HsvColorPicker(current = color, onPick = { color = it })
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "选中该分类后，颜色会应用到时间段",
                    color = OneDayColors.Muted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(20.dp))
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(OneDayColors.Sheet)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                if (!isNew && tag != null) {
                    AuxButton(
                        text = "删除分类",
                        icon = Icons.Outlined.Delete,
                        tone = AuxButtonTone.DangerSoft,
                        onClick = { onDelete(tag) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Picks which selected clip's single category + note the merged clip should inherit. */
@Composable
fun MergeSourceDialog(
    candidates: List<TimeSegment>,
    events: List<EventType>,
    zone: ZoneId,
    saving: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val eventById = remember(events) { events.associateBy { it.id } }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = OneDayColors.Sheet,
        shape = RoundedCornerShape(10.dp),
        title = {
            Text(
                text = "合并后保留哪一段的数据？",
                color = OneDayColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "分类为单选，合并后只继承所选一段的分类与说明信息，中间被跨过的片段会被覆盖。",
                    color = OneDayColors.Muted,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
                candidates.sortedBy { it.startMillis }.forEach { seg ->
                    val segEnd = seg.endMillis ?: seg.startMillis
                    val primary = seg.displayEvent(eventById)
                    val color = if (primary != null) Color(primary.colorArgb) else OneDayColors.UndefinedFill
                    val category = primary?.name ?: "仅说明"
                    val noteText = seg.note.trim().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(OneDayColors.Field)
                            .clickable(enabled = !saving) { onSelect(seg.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(color),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${formatRange(seg.startMillis, segEnd, zone)} · ${formatDuration(segEnd - seg.startMillis)}",
                                color = OneDayColors.Ink,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                text = "$category$noteText",
                                color = OneDayColors.Muted,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = OneDayColors.Muted,
                        )
                    }
                }
            }
        },
        confirmButton = {
            AuxButton(
                text = "取消",
                tone = AuxButtonTone.Soft,
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 20.dp),
            )
        },
    )
}

