package com.oneday.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.oneday.app.domain.EventType
import com.oneday.app.domain.LunarCalendar
import com.oneday.app.domain.TimeSegment
import com.oneday.app.ui.theme.OneDayColors
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

private val WEEKDAYS = arrayOf("一", "二", "三", "四", "五", "六", "日")

/** Virtual infinite month range: ~8,333 years on each side of the current month. */
private const val CALENDAR_MONTH_COUNT = 100_000
const val CALENDAR_CENTER_INDEX = 50_000

/**
 * Continuous vertical calendar: months are stacked in one scrollable list, not paged.
 * Every day carries the colours of the events recorded that day; tapping a day opens the
 * existing Today timeline for that date.
 */
@Composable
fun CalendarRoute(
    segments: List<TimeSegment>,
    events: List<EventType>,
    zone: ZoneId,
    now: Long,
    onOpenToday: () -> Unit = {},
    onOpenDay: (LocalDate) -> Unit,
    listState: LazyListState,
    initialIndex: Int = 12,
    onScrollIndex: (Int) -> Unit = {},
) {
    val today = remember(now, zone) { Instant.ofEpochMilli(now).atZone(zone).toLocalDate() }
    val currentMonth = YearMonth.from(today)
    // Fixed for the lifetime of this composition so the index -> month mapping never shifts
    // when the clock ticks across a month boundary.
    val anchorMonth = remember { currentMonth }
    fun monthAt(index: Int): YearMonth =
        anchorMonth.plusMonths((index - CALENDAR_CENTER_INDEX).toLong())
    val frozenSnapshots = remember(segments) { segments.mapNotNull { it.eventSnapshot } }
    val palette = remember(events, frozenSnapshots) {
        (events.map { it.id to Color(it.colorArgb.toInt()) } +
            frozenSnapshots.filter { it.colorArgb != 0L }
                .map { it.id to Color(it.colorArgb.toInt()) }).toMap()
    }
    val markers = remember(segments, now, zone) { buildDayMarkers(segments, now, zone) }
    var visibleMonth by remember(anchorMonth, initialIndex) {
        mutableStateOf(monthAt(initialIndex))
    }
    val scope = rememberCoroutineScope()

    // Restore the remembered month on entry, then report the visible month while mounted.
    LaunchedEffect(listState) {
        listState.scrollToItem(initialIndex)
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { index ->
            visibleMonth = monthAt(index)
            onScrollIndex(index)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Background)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            CalendarTopBar(
                month = visibleMonth,
                onBackToToday = onOpenToday,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                items(count = CALENDAR_MONTH_COUNT, key = { it }) { index ->
                    MonthSection(
                        month = monthAt(index),
                        today = today,
                        currentMonth = currentMonth,
                        markers = markers,
                        palette = palette,
                        onOpenDay = onOpenDay,
                    )
                }
            }
        }
        // Floating "今" button: one tap glides back to the current month (the fixed centre index).
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 24.dp)
                .shadow(10.dp, CircleShape)
                .size(52.dp)
                .clip(CircleShape)
                .background(OneDayColors.Primary)
                .clickable {
                    scope.launch { listState.animateScrollToItem(CALENDAR_CENTER_INDEX) }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "今",
                color = OneDayColors.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun CalendarTopBar(month: YearMonth, onBackToToday: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(OneDayColors.Field)
                .clickable(onClick = onBackToToday),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回今天",
                modifier = Modifier.size(20.dp),
                tint = OneDayColors.Ink,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = "${month.year}年${month.monthValue}月",
            color = OneDayColors.Ink,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun WeekdayRow() {
    // No extra horizontal padding: MonthSection already applies it, so the seven
    // columns line up exactly with the date grid below.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        for (day in WEEKDAYS) {
            Text(
                text = day,
                color = OneDayColors.AxisText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MonthSection(
    month: YearMonth,
    today: LocalDate,
    currentMonth: YearMonth,
    markers: Map<LocalDate, List<String>>,
    palette: Map<String, Color>,
    onOpenDay: (LocalDate) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${month.year}年${month.monthValue}月",
                color = OneDayColors.Ink,
                fontSize = 15.sp,
                fontWeight = if (month == currentMonth) FontWeight.Bold else FontWeight.Medium,
            )
        }
        Spacer(Modifier.height(8.dp))
        WeekdayRow()

        val leading = month.atDay(1).dayOfWeek.value - 1
        val daysInMonth = month.lengthOfMonth()
        var day = 1
        var rowIndex = 0
        while (day <= daysInMonth) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (column in 0..6) {
                    // Only the very first row is indented to the weekday of the 1st.
                    val blank = (rowIndex == 0 && column < leading) || day > daysInMonth
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!blank) {
                            val date = month.atDay(day)
                            DayCell(
                                date = date,
                                isToday = date == today,
                                eventIds = markers[date].orEmpty(),
                                palette = palette,
                                onOpenDay = onOpenDay,
                            )
                            day++
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            rowIndex++
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(OneDayColors.Border),
        )
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    isToday: Boolean,
    eventIds: List<String>,
    palette: Map<String, Color>,
    onOpenDay: (LocalDate) -> Unit,
) {
    val lunar = remember(date) { LunarCalendar.labelFor(date) }
    Column(
        modifier = Modifier
            .size(width = 46.dp, height = 62.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onOpenDay(date) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (isToday) OneDayColors.Primary else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                color = if (isToday) OneDayColors.White else OneDayColors.Ink,
                fontSize = 13.sp,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
            )
        }
        Spacer(Modifier.height(2.dp))
        if (lunar.text.isNotEmpty()) {
            Text(
                text = lunar.text,
                color = if (lunar.highlight) OneDayColors.Primary else OneDayColors.Muted,
                fontSize = 9.sp,
                fontWeight = if (lunar.highlight) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        } else {
            Spacer(Modifier.height(11.dp))
        }
        Spacer(Modifier.height(2.dp))
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(5.dp),
        ) {
            for (id in eventIds.take(3)) {
                Box(
                    Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(palette[id] ?: OneDayColors.UndefinedBorder),
                )
                Spacer(Modifier.width(2.dp))
            }
        }
    }
}

/** Maps every date a segment touches to the event ids seen that day, so one clip can colour several days. */
private fun buildDayMarkers(
    segments: List<TimeSegment>,
    nowMillis: Long,
    zone: ZoneId,
): Map<LocalDate, List<String>> {
    val byDate = HashMap<LocalDate, LinkedHashSet<String>>()
    for (segment in segments) {
        val end = segment.endMillis ?: nowMillis
        if (end <= segment.startMillis) continue
        var date = Instant.ofEpochMilli(segment.startMillis).atZone(zone).toLocalDate()
        val lastDate = Instant.ofEpochMilli(end).atZone(zone).toLocalDate()
        var guard = 0
        while (!date.isAfter(lastDate) && guard++ < 400) {
            segment.eventId?.let { byDate.getOrPut(date) { LinkedHashSet() }.add(it) }
            date = date.plusDays(1)
        }
    }
    return byDate.mapValues { it.value.toList() }
}
