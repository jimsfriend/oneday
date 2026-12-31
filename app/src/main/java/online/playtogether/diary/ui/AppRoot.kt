package online.playtogether.diary.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import online.playtogether.diary.domain.dayStartMillis
import online.playtogether.diary.ui.calendar.CALENDAR_CENTER_INDEX
import online.playtogether.diary.ui.calendar.CalendarRoute
import online.playtogether.diary.ui.export.ExportActions
import online.playtogether.diary.ui.export.ExportResultRoute
import online.playtogether.diary.ui.export.ExportRoute
import online.playtogether.diary.ui.stats.StatsRoute
import online.playtogether.diary.ui.search.SearchRoute
import online.playtogether.diary.ui.settings.AboutRoute
import online.playtogether.diary.ui.settings.SettingsRoute
import online.playtogether.diary.ui.theme.OneDayColors
import online.playtogether.diary.ui.today.TimelineController
import online.playtogether.diary.ui.today.TodayRoute
import online.playtogether.diary.ui.today.TodayViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * App-level shell with a real back stack. Pages push/pop through [nav]; Back returns along the
 * path the user came by, and "回到今天" collapses the stack to a single Today root. The calendar
 * keeps its scroll offset across visits via a remembered index in this shell.
 */
@Composable
fun AppRoot(
    vm: TodayViewModel,
    nav: AppNav = remember { AppNav() },
    zone: ZoneId = ZoneId.systemDefault(),
    onExport: () -> Unit = {},
    exportActions: ExportActions = ExportActions(),
    onOpenCategoryManager: () -> Unit = {},
    appVersion: String = "0.1.0",
) {
    val timeline by vm.timeline.collectAsState()
    val exporting by vm.exporting.collectAsState()

    // Slow tick for pages that only need second-level freshness (stats, calendar, today's date).
    var now by remember { mutableLongStateOf(vm.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = vm.now()
            delay(1_000L)
        }
    }

    var calendarIndex by remember { mutableIntStateOf(CALENDAR_CENTER_INDEX) }
    val calendarListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Shared across navigation so returning from Calendar keeps the exact timeline position
    // and zoom, and the calendar's date pick can glide along that same controller.
    val density = LocalDensity.current
    val initialNow = remember { vm.now() }
    val anchorMillis = remember(zone, initialNow) {
        dayStartMillis(Instant.ofEpochMilli(initialNow).atZone(zone).toLocalDate(), zone)
    }
    val initialMinute = ((initialNow - anchorMillis) / 60_000L).toInt()
    val timelineController = remember(density, anchorMillis) {
        TimelineController(
            density = density,
            initialRedMinute = initialMinute,
            initialNowMinute = initialMinute,
            initialAnchorMillis = anchorMillis,
        )
    }
    var pendingScrollDate by remember { mutableStateOf<LocalDate?>(null) }
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    Box(modifier = Modifier.fillMaxSize().background(OneDayColors.Background)) {
        AnimatedContent(
            targetState = nav.current,
            label = "app-navigation",
            transitionSpec = {
                if (nav.forward) {
                    slideInHorizontally(tween(260)) { it } + fadeIn(tween(260)) togetherWith
                        slideOutHorizontally(tween(260)) { -it / 4 } + fadeOut(tween(260))
                } else {
                    slideInHorizontally(tween(260)) { -it } + fadeIn(tween(260)) togetherWith
                        slideOutHorizontally(tween(260)) { it / 4 } + fadeOut(tween(260))
                }
            },
        ) { destination ->
            when (destination) {
                is AppDestination.Today -> TodayRoute(
                    vm = vm,
                    requestedDate = destination.date,
                    injectedController = timelineController,
                    pendingScrollDate = pendingScrollDate,
                    onConsumePendingScrollDate = { pendingScrollDate = null },
                    onOpenSearch = { nav.push(AppDestination.Search) },
                    onOpenStats = { nav.push(AppDestination.Stats) },
                    onOpenCalendar = { nav.push(AppDestination.Calendar) },
                    onOpenSettings = { nav.push(AppDestination.Settings) },
                    onResetScale = {
                        timelineController.resetToDefaultScale(scope)
                        vm.showMessage("已恢复默认比例")
                    },
                    onOpenExport = { nav.push(AppDestination.Export) },
                    onExport = onExport,
                    onOpenCategoryManager = onOpenCategoryManager,
                )
                AppDestination.Search -> SearchRoute(
                    vm = vm,
                    zone = zone,
                    onBack = { nav.pop() },
                    onOpenCategoryManager = onOpenCategoryManager,
                )
                AppDestination.Stats -> StatsRoute(
                    segments = timeline.segments,
                    events = timeline.events,
                    zone = zone,
                    now = now,
                    onBack = { nav.pop() },
                )
                AppDestination.Export -> ExportRoute(
                    today = today,
                    exporting = exporting,
                    onBack = { nav.pop() },
                    onGenerate = { start, end ->
                        vm.setExporting(true)
                        exportActions.generate(start, end) { outcome ->
                            vm.setExporting(false)
                            if (outcome != null) nav.push(AppDestination.ExportResult(outcome))
                        }
                    },
                )
                AppDestination.Calendar -> CalendarRoute(
                    segments = timeline.segments,
                    events = timeline.events,
                    zone = zone,
                    now = now,
                    listState = calendarListState,
                    initialIndex = calendarIndex,
                    onScrollIndex = { calendarIndex = it },
                    onOpenToday = { nav.replaceRoot(AppDestination.Today(null)) },
                    onOpenDay = { date ->
                        pendingScrollDate = date
                        nav.pop()
                    },
                )
                AppDestination.Settings -> SettingsRoute(
                    onBack = { nav.pop() },
                    versionName = appVersion,
                    onOpenAbout = { nav.push(AppDestination.About) },
                )
                AppDestination.About -> AboutRoute(
                    versionName = appVersion,
                    onBack = { nav.pop() },
                )
                is AppDestination.ExportResult -> ExportResultRoute(
                    outcome = destination.outcome,
                    onBack = { nav.pop() },
                    onViewFolder = exportActions.viewFolder,
                    onShare = { exportActions.share(destination.outcome) },
                )
            }
        }

        // App-level toast: collector lives here so messages from any page (e.g. xlsx export on the
        // result page) are visible, not just while the home timeline is composed.
        val shareCapture by vm.shareCapture.collectAsState()
        var toastText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(vm) {
            var toastJob: kotlinx.coroutines.Job? = null
            vm.messages.collect { message ->
                toastJob?.cancel()
                toastJob = launch {
                    toastText = message
                    delay(1_500L)
                    toastText = null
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
                androidx.compose.material3.Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                    color = OneDayColors.Ink.copy(alpha = 0.92f),
                    shadowElevation = 0.dp,
                ) {
                    androidx.compose.material3.Text(
                        text = shownToast,
                        color = OneDayColors.Sheet,
                        fontSize = 12.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
