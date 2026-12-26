package com.oneday.app.ui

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.oneday.app.domain.dayStartMillis
import com.oneday.app.ui.calendar.CALENDAR_CENTER_INDEX
import com.oneday.app.ui.calendar.CalendarRoute
import com.oneday.app.ui.export.ExportSheet
import com.oneday.app.ui.export.PdfActions
import com.oneday.app.ui.export.PdfOutcome
import com.oneday.app.ui.export.PdfResultRoute
import com.oneday.app.ui.stats.StatsRoute
import com.oneday.app.ui.search.SearchRoute
import com.oneday.app.ui.settings.AboutRoute
import com.oneday.app.ui.settings.SettingsRoute
import com.oneday.app.ui.theme.OneDayColors
import com.oneday.app.ui.today.TimelineController
import com.oneday.app.ui.today.TodayRoute
import com.oneday.app.ui.today.TodayViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.delay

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
    pdfActions: PdfActions = PdfActions(),
    onOpenCategoryManager: () -> Unit = {},
    appVersion: String = "0.1.0",
) {
    val timeline by vm.timeline.collectAsState()
    val exporting by vm.exporting.collectAsState()
    val exportSheetOpen by vm.exportSheetOpen.collectAsState()
    var exportResult by remember { mutableStateOf<PdfOutcome?>(null) }
    // Range of the stats page, handed up so the app-level export sheet reuses it.
    var statsRange by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }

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
                    onOpenExport = {
                        exportResult = null
                        vm.setExportSheetOpen(true)
                    },
                    onRangeChange = { start, end -> statsRange = start to end },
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
                is AppDestination.PdfResult -> PdfResultRoute(
                    pdf = destination.pdf,
                    onBack = { nav.pop() },
                    onSave = { pdfActions.save(destination.pdf) },
                    onShare = { pdfActions.share(destination.pdf) },
                    onOpen = { pdfActions.open(destination.pdf) },
                )
            }
        }
        val range = statsRange
        if (exportSheetOpen && range != null) {
            ExportSheet(
                startDate = range.first,
                endDate = range.second,
                exporting = exporting,
                exported = exportResult,
                onDismiss = { vm.setExportSheetOpen(false) },
                onGenerate = {
                    vm.setExporting(true)
                    exportResult = null
                    pdfActions.generate(range.first, range.second) { pdf ->
                        vm.setExporting(false)
                        exportResult = pdf
                    }
                },
                onViewResult = { pdf ->
                    vm.setExportSheetOpen(false)
                    exportResult = null
                    nav.push(AppDestination.PdfResult(pdf))
                },
                onOpen = { pdf -> pdfActions.open(pdf) },
            )
        }
    }
}
