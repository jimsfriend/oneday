package com.oneday.app.ui.today

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneday.app.domain.dayStartMillis
import com.oneday.app.domain.formatDateHeader
import com.oneday.app.domain.isBlankSlot
import com.oneday.app.domain.isVirtualGap
import com.oneday.app.ui.components.AuxButton
import com.oneday.app.ui.components.AuxButtonTone
import com.oneday.app.ui.components.AuxIconButton
import com.oneday.app.ui.theme.OneDayColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun Color.argbLong(): Long = toArgb().toLong() and 0xFFFFFFFFL

@Composable
fun TodayRoute(
    vm: TodayViewModel,
    requestedDate: LocalDate? = null,
    injectedController: TimelineController? = null,
    pendingScrollDate: LocalDate? = null,
    onConsumePendingScrollDate: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenExport: () -> Unit = {},
    onExport: () -> Unit = {},
    onOpenCategoryManager: () -> Unit = {},
) {
    val timeline by vm.timeline.collectAsState()
    val editor by vm.editor.collectAsState()
    val editorSaving by vm.editorSaving.collectAsState()
    val editorError by vm.editorError.collectAsState()
    val addDraft by vm.addDraft.collectAsState()
    val addError by vm.addError.collectAsState()
    val flashStartMillis by vm.flashStartMillis.collectAsState()
    val timeEditMode by vm.timeEditMode.collectAsState()
    val mergeChoice by vm.mergeChoice.collectAsState()
    val deleteChoice by vm.deleteChoice.collectAsState()
    val timeEditing = timeEditMode != null
    val selection = timeEditMode?.selectedIds.orEmpty()
    val shareCapture by vm.shareCapture.collectAsState()

    val zone = remember { ZoneId.systemDefault() }
    fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    var today by remember { mutableStateOf(requestedDate ?: dateOf(vm.now())) }
    val todayState = rememberUpdatedState(today)

    val density = LocalDensity.current
    val initialNow = remember { vm.now() }
    // Fixed coordinate epoch for the whole session (the day 00:00 when the screen opened).
    val anchorMillis = remember(zone, initialNow) { dayStartMillis(dateOf(initialNow), zone) }
    val initialMinute = ((initialNow - anchorMillis) / 60_000L).toInt()
    val controller = injectedController ?: remember(density, anchorMillis) {
        TimelineController(
            density = density,
            initialRedMinute = initialMinute,
            initialNowMinute = initialMinute,
            initialAnchorMillis = anchorMillis,
        )
    }

    // Another page (rhythm) asked to show a specific day: frame its 00:00 at the top.
    LaunchedEffect(requestedDate) {
        if (requestedDate != null) {
            today = requestedDate
            controller.jumpToMillis(dayStartMillis(requestedDate, zone), viewportFraction = 0f)
        }
    }

    val scope = rememberCoroutineScope()

    // Bottom add button: don't move the viewport while drafting; glide back to "now" only
    // after the new clips have actually been saved.
    LaunchedEffect(vm, controller) {
        vm.addSavedScrollToNow.collect {
            while (!controller.isReady) delay(16L)
            controller.animateToMillis(vm.now(), viewportFraction = 0.68f, scope = scope)
        }
    }

    // Calendar picked a date: glide along the continuous timeline from wherever it currently is.
    // The animation runs on the screen-level scope, because consuming the intent changes this
    // effect's key and would otherwise cancel a coroutine launched on `this`.
    LaunchedEffect(pendingScrollDate) {
        val date = pendingScrollDate ?: return@LaunchedEffect
        while (!controller.isReady) delay(16L)
        onConsumePendingScrollDate()
        controller.animateToMillis(dayStartMillis(date, zone), viewportFraction = 0f, scope)
    }

    LaunchedEffect(today) { vm.setViewingDate(today) }

    // The header date follows the centre of the viewport, so scrolling across midnight
    // updates the date naturally without ever resetting the scroll position.
    LaunchedEffect(controller) {
        while (true) {
            val centerMillis = controller.millisForY(controller.viewportHeightPx / 2f)
            val centerDate = dateOf(centerMillis)
            if (centerDate != todayState.value) today = centerDate
            delay(250L)
        }
    }

    val haptic = LocalHapticFeedback.current
    var toastText by remember { mutableStateOf<String?>(null) }

    val frameNow = remember { mutableLongStateOf(initialNow) }
    // Any interaction with the playhead restarts this countdown: after 10 idle seconds the
    // Live ticker: grows the live clip and glides the viewport along "now" at 4 Hz
    // while in follow mode. Long-press multi-select freezes auto-follow so selections stay put.
    LaunchedEffect(controller) {
        while (true) {
            val now = vm.now()
            frameNow.longValue = now
            controller.autoFollow(now, timeEditMode?.frozenAt)
            delay(250L)
        }
    }

    LaunchedEffect(vm) {
        var toastJob: kotlinx.coroutines.Job? = null
        vm.messages.collect { message ->
            toastJob?.cancel()
            toastJob = launch {
                toastText = message
                delay(1500)
                toastText = null
            }
        }
    }

    val nowProvider: () -> Long = remember { { frameNow.longValue } }

    // Long-press enters multi-select mode for merging or deleting clips.
    fun enterTimeEditModeFromLongPress(segmentId: String) {
        if (!vm.enterTimeEditMode(segmentId)) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    // Blank slots open the unified edit sheet (same as clips); nothing is sealed until Save.

    val callbacks = TimelineCallbacks(
        onChipTap = { id ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val isLiveChip = timeline.segments.firstOrNull { it.isLive }?.id == id
            if (isLiveChip) {
                // Opens the add sheet on the live range; nothing is sealed until Save.
                if (!timeEditing) vm.openAddClip()
            } else if (timeEditing) {
                // Virtual blank slots share the "待编辑" state and are selectable like clips.
                vm.toggleTimeEditSelected(id)
            } else {
                // Blank slots and pending-edit clips both open the unified edit sheet.
                vm.openClipEditor(id)
            }
        },
        onChipLongPress = { id ->
            if (!timeEditing && timeline.segments.firstOrNull { it.isLive }?.id != id) {
                enterTimeEditModeFromLongPress(id)
            }
        },
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            if (timeEditing) {
                // Cover the normal navigation bar with a dedicated time-edit bar (exit lives here).
                TimeEditTopBar(
                    count = selection.size,
                    onDone = { vm.exitTimeEditMode() },
                )
            } else {
                TodayHeader(
                    date = today,
                    onOpenSearch = onOpenSearch,
                    onOpenStats = onOpenStats,
                    onOpenCalendar = onOpenCalendar,
                    onOpenSettings = onOpenSettings,
                    onOpenExport = onOpenExport,
                    onExport = onExport,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
            ) {
                TodayTimeline(
                    segments = timeline.segments,
                    events = timeline.events,
                    zone = zone,
                    isEditing = timeEditing,
                    selectedIds = selection,
                    frozenAt = null,
                    nowProvider = nowProvider,
                    controller = controller,
                    callbacks = callbacks,
                    flashStartMillis = flashStartMillis,
                    // The on-timeline NOW pill replaces the floating chip while "now" is on screen.
                    showNowMarker = !timeEditing && !shareCapture,
                    modifier = Modifier.fillMaxSize(),
                )

                if (!shareCapture && !timeEditing) {
                    BackToNowChip(
                        controller = controller,
                        onClick = { controller.goToNow(scope) },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 12.dp, bottom = 20.dp),
                    )
                    // The stopwatch mirrors a tap on the live chip: opens the add sheet on
                    // live start → now, and scrolls back to "now" only after a successful save.
                    TimerDock(
                        liveStartMillis = timeline.segments.firstOrNull { it.isLive }?.startMillis,
                        nowProvider = nowProvider,
                        saving = editorSaving,
                        onAdd = { vm.openAddClip(scrollToNowOnSave = true) },
                        // Center within the timeline area to the right of the 92dp hour rail.
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 92.dp, bottom = 20.dp),
                    )
                }

                if (!shareCapture && timeEditing) {
                    // Multi-select bottom bar: merge adjacent clips or delete the selection.
                    TimeEditDock(
                        count = selection.size,
                        canDelete = timeline.segments.any { it.id in selection && it.endMillis != null },
                        saving = editorSaving,
                        onMerge = { vm.openMergeChoice() },
                        onDelete = { vm.openDeleteChoice() },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        val shownToast = toastText
        if (!shareCapture && shownToast != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 94.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OneDayColors.Ink.copy(alpha = 0.92f),
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = shownToast,
                        color = OneDayColors.Sheet,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    val pendingMerge = mergeChoice
    if (pendingMerge != null && !shareCapture) {
        MergeSourceDialog(
            candidates = timeline.segments.filter { !it.isBlankSlot() && it.id in pendingMerge },
            events = timeline.events,
            zone = zone,
            saving = editorSaving,
            onSelect = { vm.confirmMerge(it) },
            onDismiss = { vm.cancelMergeChoice() },
        )
    }

    if (deleteChoice && !shareCapture) {
        // In-page overlay (not a Dialog window): Back is handled exclusively by MainActivity's
        // BackHandler so dismissing this confirmation never also exits time-edit mode.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { vm.cancelDeleteChoice() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(OneDayColors.Sheet)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(horizontal = 24.dp, vertical = 22.dp),
            ) {
                Text(
                    text = "清空选中的 ${selection.size} 段？",
                    color = OneDayColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "将清空这些时间段的分类与说明信息，原时间恢复为空白，可再次补录。",
                    color = OneDayColors.InkSoft,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AuxButton(
                        text = "取消",
                        tone = AuxButtonTone.Soft,
                        onClick = { vm.cancelDeleteChoice() },
                        modifier = Modifier.weight(1f),
                    )
                    AuxButton(
                        text = if (editorSaving) "清空中…" else "确认清空",
                        tone = AuxButtonTone.Danger,
                        enabled = !editorSaving,
                        onClick = { vm.confirmDeleteSelected() },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    val activeEditor = editor
    val editorSegment = remember(activeEditor?.segmentId, timeline.segments) {
        val state = activeEditor ?: return@remember null
        state.synthetic ?: timeline.segments.firstOrNull { it.id == state.segmentId }
    }
    if (activeEditor != null && editorSegment != null) {
        val draftStart = activeEditor.draftStartMillis ?: editorSegment.startMillis
        val draftEnd = activeEditor.draftEndMillis ?: (editorSegment.endMillis ?: activeEditor.openedAt)
        ClipEditSheet(
            segment = editorSegment,
            events = timeline.events,
            zone = zone,
            openedAt = activeEditor.openedAt,
            draftStartMillis = draftStart,
            draftEndMillis = draftEnd,
            saving = editorSaving,
            error = editorError,
            onDismiss = { vm.closeClipEditor() },
            onSave = { entries -> vm.saveEditedClips(entries) },
            onOpenCategoryManager = onOpenCategoryManager,
        )
    }

    val pendingAdd = addDraft
    if (pendingAdd != null && !shareCapture) {
        AddClipSheet(
            draft = pendingAdd,
            events = timeline.events,
            zone = zone,
            saving = editorSaving,
            error = addError,
            onDismiss = { vm.cancelAddClip() },
            onSave = { entries -> vm.saveBulkClips(entries) },
            onOpenCategoryManager = onOpenCategoryManager,
        )
    }
}

@Composable
private fun TodayHeader(
    date: LocalDate,
    onOpenSearch: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenExport: () -> Unit,
    onExport: () -> Unit,
) {
    var moreExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(start = 16.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenCalendar)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .background(
                        Brush.linearGradient(listOf(OneDayColors.Red, OneDayColors.Primary)),
                        CircleShape,
                    )
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = formatDateHeader(date),
                color = OneDayColors.Ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            Spacer(Modifier.width(5.dp))
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = OneDayColors.InkSoft,
            )
        }
        HeaderIconButton(
            icon = Icons.Outlined.Search,
            description = "搜索",
            onClick = onOpenSearch,
        )
        Spacer(Modifier.width(4.dp))
        HeaderIconButton(
            icon = Icons.Outlined.Insights,
            description = "统计",
            onClick = onOpenStats,
        )
        Spacer(Modifier.width(4.dp))
        Box {
            HeaderIconButton(
                icon = Icons.Outlined.MoreHoriz,
                description = "更多",
                onClick = { moreExpanded = true },
            )
            DropdownMenu(
                expanded = moreExpanded,
                onDismissRequest = { moreExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("设置") },
                    leadingIcon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    onClick = { moreExpanded = false; onOpenSettings() },
                )
                DropdownMenuItem(
                    text = { Text("导出 PDF") },
                    leadingIcon = { Icon(Icons.Outlined.FileDownload, contentDescription = null) },
                    onClick = { moreExpanded = false; onOpenExport() },
                )
                DropdownMenuItem(
                    text = { Text("分享") },
                    leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                    onClick = { moreExpanded = false; onExport() },
                )
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    AuxIconButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
    )
}

@Composable
private fun BackToNowChip(
    controller: TimelineController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!controller.nowVisible) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            color = OneDayColors.Sun,
            border = BorderStroke(1.dp, OneDayColors.Ink.copy(alpha = 0.08f)),
            shadowElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .background(OneDayColors.Ink, CircleShape)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "NOW",
                    color = OneDayColors.Ink,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun TimeEditTopBar(
    count: Int,
    onDone: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        AuxButton(
            text = "退出",
            icon = Icons.Outlined.Close,
            tone = AuxButtonTone.Soft,
            onClick = onDone,
            height = 44.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Text(
            text = "编辑片段",
            color = OneDayColors.Ink,
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(
            text = "已选 $count 段",
            color = OneDayColors.InkSoft,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun TimeEditDock(
    count: Int,
    canDelete: Boolean,
    saving: Boolean,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .shadow(12.dp, shape, clip = false)
                .clip(shape)
                .background(OneDayColors.Sheet)
                .border(1.dp, OneDayColors.Border, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (count >= 2) "已选 $count 段 · 可合并或清空" else "可跨选合并（覆盖中间）· 可清空",
                color = OneDayColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.padding(start = 4.dp),
            )
            val mergeEnabled = count >= 2 && !saving
            val deleteEnabled = canDelete && !saving
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AuxButton(
                    text = if (saving) "合并中…" else "合并",
                    icon = Icons.AutoMirrored.Outlined.MergeType,
                    tone = AuxButtonTone.Tinted,
                    enabled = mergeEnabled,
                    onClick = onMerge,
                    modifier = Modifier.weight(1f),
                )
                AuxButton(
                    text = "清空",
                    icon = Icons.Outlined.DeleteSweep,
                    tone = AuxButtonTone.DangerSoft,
                    enabled = deleteEnabled,
                    onClick = onDelete,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Stopwatch-style elapsed time, e.g. 00:12:34 or 12:34. */
private fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    val seconds = totalSec % 60
    return if (hours > 0) {
        "%02d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

@Composable
private fun TimerDock(
    liveStartMillis: Long?,
    nowProvider: () -> Long,
    saving: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Tick once per second so the stopwatch text advances without recomposing the whole screen.
    var elapsedSec by remember { mutableIntStateOf(0) }
    LaunchedEffect(liveStartMillis) {
        while (true) {
            elapsedSec = if (liveStartMillis != null) {
                ((nowProvider() - liveStartMillis) / 1000L).coerceAtLeast(0L).toInt()
            } else 0
            delay(1_000L)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 110),
        label = "timerPress",
    )
    // Slow breathing ring: the timer never stops, so the halo pulses continuously.
    val breath = rememberInfiniteTransition(label = "timerBreath")
    val ringScale by breath.animateFloat(
        initialValue = 1f,
        targetValue = 1.13f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "timerRingScale",
    )
    val ringAlpha by breath.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "timerRingAlpha",
    )
    val shape = RoundedCornerShape(30.dp)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Breathing halo behind the button.
        Box(
            Modifier
                .size(width = 188.dp, height = 62.dp)
                .graphicsLayer {
                    scaleX = ringScale
                    scaleY = ringScale
                    alpha = ringAlpha
                }
                .background(OneDayColors.Primary, shape)
        )
        Box(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .shadow(14.dp, shape, clip = false)
                .size(width = 188.dp, height = 62.dp)
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(OneDayColors.Primary, OneDayColors.Pink, OneDayColors.Red)
                    )
                )
                .border(1.5.dp, Color.White.copy(alpha = 0.75f), shape)
                .clickable(
                    enabled = !saving,
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onAdd,
                )
                .semantics { contentDescription = "添加即时记录" },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    modifier = Modifier.size(21.dp),
                    tint = Color.White,
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = formatElapsed(elapsedSec.toLong() * 1000L),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .shadow(3.dp, RoundedCornerShape(9.dp))
                        .clip(RoundedCornerShape(9.dp))
                        .background(OneDayColors.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = OneDayColors.Primary,
                    )
                }
            }
        }
    }
}
