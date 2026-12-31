package online.playtogether.diary.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import online.playtogether.diary.domain.SearchHit
import online.playtogether.diary.domain.dayStartMillis
import online.playtogether.diary.domain.formatRange
import online.playtogether.diary.domain.searchTimeline
import online.playtogether.diary.domain.searchTokens
import online.playtogether.diary.ui.components.AuxIconButton
import online.playtogether.diary.ui.theme.OneDayColors
import online.playtogether.diary.ui.today.ClipEditSheet
import online.playtogether.diary.ui.today.TimelineCallbacks
import online.playtogether.diary.ui.today.TimelineController
import online.playtogether.diary.ui.today.TimelineSearchState
import online.playtogether.diary.ui.today.TodayTimeline
import online.playtogether.diary.ui.today.TodayViewModel
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

/**
 * Dedicated search page: the home timeline canvas (read-only, frozen "now") with matched clips
 * kept in colour, everything else dimmed. The search field, result status and the prev/next
 * stepper sit in a fixed top header so the keyboard can never cover them.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchRoute(
    vm: TodayViewModel,
    zone: ZoneId,
    onBack: () -> Unit,
    onOpenCategoryManager: () -> Unit = {},
) {
    val timeline by vm.timeline.collectAsState()
    val editor by vm.editor.collectAsState()
    val editorSaving by vm.editorSaving.collectAsState()
    val editorError by vm.editorError.collectAsState()

    val openedNow = remember { vm.now() }
    val todayDate = remember(openedNow, zone) {
        Instant.ofEpochMilli(openedNow).atZone(zone).toLocalDate()
    }
    val density = LocalDensity.current
    val anchorMillis = remember(zone, openedNow) { dayStartMillis(todayDate, zone) }
    val openedMinute = ((openedNow - anchorMillis) / 60_000L).toInt()
    val controller = remember(density, anchorMillis) {
        TimelineController(
            density = density,
            initialRedMinute = openedMinute,
            initialNowMinute = openedMinute,
            initialAnchorMillis = anchorMillis,
        )
    }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }

    var query by remember { mutableStateOf("") }
    // Only what has been explicitly submitted is searched; typing alone shows nothing new.
    var submittedQuery by remember { mutableStateOf("") }
    val searched = submittedQuery.isNotBlank()
    // The field holds text that has not been submitted yet (or was edited after a search).
    val pendingInput = query.trim() != submittedQuery
    val actionLabel = if (searched && !pendingInput) "取消" else "搜索"
    val actionEnabled = if (actionLabel == "取消") true else query.isNotBlank()

    val hits = remember(timeline.segments, timeline.events, submittedQuery, openedNow) {
        searchTimeline(timeline.segments, timeline.events, submittedQuery, openedNow)
    }
    val tokens = remember(submittedQuery) { searchTokens(submittedQuery) }
    val hitIds = remember(hits) { hits.mapTo(HashSet()) { it.segmentId } }
    var activeId by remember { mutableStateOf<String?>(null) }

    val currentIndex = if (hits.isEmpty()) -1 else {
        val index = hits.indexOfFirst { it.segmentId == activeId }
        if (index >= 0) index else hits.lastIndex
    }
    val activeHit: SearchHit? = if (currentIndex >= 0) hits[currentIndex] else null

    // Whenever the hit set changes (new query, edited clip), keep a valid active hit.
    // A fresh query always lands on the newest hit, which sits at the bottom of the timeline.
    LaunchedEffect(hits, submittedQuery) {
        if (submittedQuery.isBlank() || hits.isEmpty()) {
            activeId = null
            return@LaunchedEffect
        }
        if (hits.none { it.segmentId == activeId }) {
            activeId = hits.last().segmentId
        }
    }

    // Focus the active hit: zoom so it reads comfortably and center it in the visible canvas.
    // The search field lives in the top header and imePadding lifts the canvas above the keyboard.
    LaunchedEffect(activeId) {
        val hit = activeId?.let { id -> hits.firstOrNull { it.segmentId == id } } ?: return@LaunchedEffect
        while (!controller.isReady) delay(16L)
        controller.focusRange(
            startMillis = hit.startMillis,
            endMillis = hit.endMillis,
            scope = scope,
            viewportFraction = 0.5f,
        )
    }

    // Open the search page with the field ready and the keyboard up.
    LaunchedEffect(Unit) {
        delay(320L)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    val eventById = remember(timeline.events) { timeline.events.associateBy { it.id } }
    val activeSegment = activeHit?.let { hit -> timeline.segments.firstOrNull { it.id == hit.segmentId } }
    val statusText = when {
        !searched -> ""
        hits.isEmpty() -> "没有找到包含「$submittedQuery」的记录"
        activeHit != null -> {
            val day = Instant.ofEpochMilli(activeHit.startMillis).atZone(zone)
            val name = activeSegment?.displayEvent(eventById)?.name.orEmpty()
            val range = formatRange(activeHit.startMillis, activeHit.endMillis, zone)
            val prefix = "${day.monthValue}月${day.dayOfMonth}日 $range"
            if (name.isEmpty()) prefix else "$prefix · $name"
        }
        else -> ""
    }

    val callbacks = TimelineCallbacks(
        onChipTap = { id ->
            if (id in hitIds) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.openClipEditor(id)
            }
        },
        onChipLongPress = { id ->
            if (id in hitIds) vm.openClipEditor(id)
        },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Background)
            .statusBarsPadding()
            .imePadding()
    ) {
        fun submitSearch() {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return
            submittedQuery = trimmed
            focusManager.clearFocus()
            keyboard?.hide()
        }

        fun cancelSearch() {
            query = ""
            submittedQuery = ""
            activeId = null
        }

        SearchHeader(
            query = query,
            onQueryChange = { query = it },
            searched = searched,
            statusText = statusText,
            counter = if (hits.isEmpty()) "0/0" else "${currentIndex + 1}/${hits.size}",
            canPrev = currentIndex > 0,
            canNext = currentIndex in 0 until hits.lastIndex,
            onPrev = { if (currentIndex > 0) activeId = hits[currentIndex - 1].segmentId },
            onNext = { if (currentIndex in 0 until hits.lastIndex) activeId = hits[currentIndex + 1].segmentId },
            focusRequester = focusRequester,
            onClear = {
                query = ""
                submittedQuery = ""
                activeId = null
            },
            onSearchAction = { submitSearch() },
            actionLabel = actionLabel,
            actionEnabled = actionEnabled,
            onAction = { if (actionLabel == "取消") cancelSearch() else submitSearch() },
            onBack = onBack,
        )
        when {
            !searched -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "输入关键词后点击搜索",
                    color = OneDayColors.Muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 96.dp),
                )
            }
            hits.isEmpty() -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.padding(bottom = 96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "没有找到相关记录",
                        color = OneDayColors.Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "试试其他关键词，或按分类名称搜索",
                        color = OneDayColors.Muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            else -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
            ) {
                TodayTimeline(
                    segments = timeline.segments,
                    events = timeline.events,
                    zone = zone,
                    isEditing = false,
                    selectedIds = emptySet(),
                    frozenAt = openedNow,
                    nowProvider = { openedNow },
                    controller = controller,
                    callbacks = callbacks,
                    showNowMarker = false,
                    hideLiveChip = true,
                    flashStartMillis = null,
                    search = TimelineSearchState(
                        hitIds = hitIds,
                        activeHitId = activeId,
                        tokens = tokens,
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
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
}

@Composable
private fun SearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    searched: Boolean,
    statusText: String,
    counter: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    focusRequester: FocusRequester,
    onClear: () -> Unit,
    onSearchAction: () -> Unit,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(OneDayColors.Background)
            .padding(top = 8.dp, bottom = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(46.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(OneDayColors.Field)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回上一页",
                    modifier = Modifier.size(20.dp),
                    tint = OneDayColors.Ink,
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(OneDayColors.Field)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = OneDayColors.Muted,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "搜索备注或分类",
                            color = OneDayColors.Muted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 14.sp,
                            color = OneDayColors.Ink,
                            fontWeight = FontWeight.Medium,
                        ),
                        cursorBrush = SolidColor(OneDayColors.Primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClear),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清空搜索",
                            modifier = Modifier.size(16.dp),
                            tint = OneDayColors.Muted,
                        )
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .height(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = actionEnabled, onClick = onAction)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    color = if (actionEnabled) OneDayColors.PrimaryDark else OneDayColors.Muted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = statusText,
                color = OneDayColors.Muted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (searched) {
                StepButton(
                    icon = Icons.Outlined.KeyboardArrowUp,
                    description = "更早一条",
                    enabled = canPrev,
                    onClick = onPrev,
                )
                Text(
                    text = counter,
                    color = OneDayColors.Ink,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                StepButton(
                    icon = Icons.Outlined.KeyboardArrowDown,
                    description = "更晚一条",
                    enabled = canNext,
                    onClick = onNext,
                )
            }
        }
    }
}

@Composable
private fun StepButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    AuxIconButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
        enabled = enabled,
        container = OneDayColors.PrimaryContainer,
        tint = OneDayColors.PrimaryDark,
    )
}
