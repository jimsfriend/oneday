package com.oneday.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneday.app.domain.EventType
import com.oneday.app.domain.MINUTE_MS
import com.oneday.app.domain.StatsCategory
import com.oneday.app.domain.StatsPeriod
import com.oneday.app.domain.StatsResult
import com.oneday.app.domain.TimeSegment
import com.oneday.app.domain.computeStats
import com.oneday.app.domain.formatCompactDuration
import com.oneday.app.domain.statsPeriod
import com.oneday.app.ui.components.AuxIconButton
import com.oneday.app.ui.theme.OneDayColors
import com.oneday.app.ui.calendar.CalendarPickerSheet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Statistics page over an arbitrary date range (default: today back to one year ago).
 *
 * The start/end dates sit inline under the header; tapping either opens [CalendarPickerSheet].
 * Everything on this page is a **daily average**: the chart plots the average per day inside each
 * bucket (each month for long ranges, each day for short ones; elapsed days only) and the
 * ranking divides each category's total in the range by the elapsed days of the range. Only
 * currently visible categories are counted. The chart is read-only.
 */
@Composable
fun StatsRoute(
    segments: List<TimeSegment>,
    events: List<EventType>,
    zone: ZoneId,
    now: Long,
    onBack: () -> Unit = {},
    onOpenExport: () -> Unit = {},
    onRangeChange: (LocalDate, LocalDate) -> Unit = { _, _ -> },
) {
    val today = remember(now, zone) { Instant.ofEpochMilli(now).atZone(zone).toLocalDate() }
    val defaultStart = remember(today) { today.minusYears(1) }
    var startDate by remember { mutableStateOf(defaultStart) }
    var endDate by remember { mutableStateOf(today) }
    // null = no picker, true = picking the start date, false = picking the end date.
    var pickingDate by remember { mutableStateOf<Boolean?>(null) }

    // The export sheet lives at app level and reuses this exact range.
    LaunchedEffect(startDate, endDate) { onRangeChange(startDate, endDate) }

    val period = remember(startDate, endDate, today, zone) {
        statsPeriod(startDate, endDate, today, zone)
    }
    val stats = remember(segments, events, period, now, zone) {
        computeStats(segments, events, period, now, zone)
    }

    val totalsByCat = remember(stats) {
        val out = HashMap<String, Long>()
        for (b in stats.buckets) for ((id, ms) in b.totals) out[id] = (out[id] ?: 0L) + ms
        out
    }
    // Bottom → top: biggest category first so the stack sits on a stable base.
    val layers = remember(stats, totalsByCat) {
        stats.categories
            .filter { (totalsByCat[it.id] ?: 0L) > 0L }
            .sortedWith(
                compareByDescending<StatsCategory> { totalsByCat[it.id] ?: 0L }
                    .thenBy { it.sortOrder }
                    .thenBy { it.name },
            )
    }
    // Elapsed days per bucket and the daily average each bucket represents.
    val bucketDays = remember(stats, today, zone) {
        IntArray(stats.buckets.size) { i ->
            val span = stats.buckets[i].span
            val endDate = Instant.ofEpochMilli(span.endMillis).atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(span.date, minOf(endDate, today.plusDays(1)))
            days.coerceAtLeast(0L).toInt()
        }
    }
    val bucketAverages = remember(stats, bucketDays) {
        LongArray(stats.buckets.size) { i ->
            val days = bucketDays[i]
            if (days > 0) stats.buckets[i].totalMillis / days else 0L
        }
    }
    // Ranking values are daily averages over the elapsed days of the selected range.
    val elapsedDays = remember(period) { period.elapsedDays.coerceAtLeast(1) }
    val avgByCat = remember(totalsByCat, elapsedDays) {
        totalsByCat.mapValues { (_, ms) -> ms / elapsedDays }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        StatsHeader(
            title = "统计",
            onBack = onBack,
            onExport = onOpenExport,
        )
        StatsDateRangeRow(
            start = startDate,
            end = endDate,
            onPickStart = { pickingDate = true },
            onPickEnd = { pickingDate = false },
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp),
        )
        if (stats.totalMillis <= 0L) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "这段时间还没有记录",
                        color = OneDayColors.Muted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "在首页时间轴记录后，这里会出现时长统计",
                        color = OneDayColors.Muted,
                        fontSize = 12.sp,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "共 ${stats.recordedDays} 天",
                    color = OneDayColors.Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
                )
                StatsAreaChart(
                    period = period,
                    stats = stats,
                    layers = layers,
                    bucketAverages = bucketAverages,
                    bucketDays = bucketDays,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(240.dp),
                )
                RankingList(
                    ranks = layers,
                    totalsByCat = avgByCat,
                    total = avgByCat.values.sum(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    pickingDate?.let { isStart ->
        CalendarPickerSheet(
            title = if (isStart) "选择开始日期" else "选择结束日期",
            initial = if (isStart) startDate else endDate,
            today = today,
            onDismiss = { pickingDate = null },
            onPick = { picked ->
                if (isStart) startDate = picked else endDate = picked
                pickingDate = null
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Header: back + page title
// ---------------------------------------------------------------------------

@Composable
private fun StatsHeader(
    title: String,
    onBack: () -> Unit,
    onExport: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AuxIconButton(
            icon = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "返回上一页",
            onClick = onBack,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = OneDayColors.Ink,
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        AuxIconButton(
            icon = Icons.Outlined.FileDownload,
            contentDescription = "导出日志",
            onClick = onExport,
        )
    }
}

// ---------------------------------------------------------------------------
// Inline date range row: tap either field to open the calendar sheet
// ---------------------------------------------------------------------------

@Composable
private fun StatsDateRangeRow(
    start: LocalDate,
    end: LocalDate,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DateField(
            label = "开始",
            date = start,
            modifier = Modifier.weight(1f),
            onClick = onPickStart,
        )
        DateField(
            label = "结束",
            date = end,
            modifier = Modifier.weight(1f),
            onClick = onPickEnd,
        )
    }
}

@Composable
private fun DateField(
    label: String,
    date: LocalDate,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(OneDayColors.Field)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = OneDayColors.Muted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "%d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth),
            color = OneDayColors.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = TnumStyle,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Outlined.DateRange,
            contentDescription = "选择${label}日期",
            modifier = Modifier.size(16.dp),
            tint = OneDayColors.Muted,
        )
    }
}

// ---------------------------------------------------------------------------
// Stacked gradient area chart (static, 12 months on the x axis)
// ---------------------------------------------------------------------------

@Composable
private fun StatsAreaChart(
    period: StatsPeriod,
    stats: StatsResult,
    layers: List<StatsCategory>,
    bucketAverages: LongArray,
    bucketDays: IntArray,
    modifier: Modifier = Modifier,
) {
    val n = stats.buckets.size
    if (layers.isEmpty() || bucketAverages.none { it > 0L } || n <= 0) return
    val measurer = rememberTextMeasurer(cacheSize = 64)
    // Keep at most ~12 x labels; thin evenly and never lose the last bucket.
    val shownLabels = remember(n) {
        if (n <= 12) (0 until n).toSet()
        else {
            val step = (n + 11) / 12
            val set = (0 until n step step).toMutableSet()
            val last = set.max()
            if (last != n - 1) {
                if (n - 1 - last >= step) {
                    set.add(n - 1)
                } else {
                    set.remove(last)
                    set.add(n - 1)
                }
            }
            set
        }
    }

    Canvas(modifier = modifier) {
        val d = density
        fun dp(value: Float): Float = value * d
        val railW = dp(38f)
        val rightPad = dp(10f)
        val topPad = dp(12f)
        val bottomPad = dp(22f)
        val plotLeft = railW
        val plotRight = size.width - rightPad
        val plotTop = topPad
        val plotBottom = size.height - bottomPad
        val plotW = plotRight - plotLeft
        val plotH = plotBottom - plotTop
        if (plotW <= 0f || plotH <= 0f) return@Canvas

        // Points sit on the plot edges (not bucket centres) so the band fills the full width.
        val dx = if (n > 1) plotW / (n - 1) else plotW
        val xs = if (n > 1) {
            FloatArray(n) { plotLeft + it * dx }
        } else {
            floatArrayOf(plotLeft + plotW / 2f)
        }

        val maxMs = bucketAverages.maxOrNull() ?: 0L
        val step = niceStepMs(maxMs)
        val tickCount = maxOf(1L, (maxMs + step - 1L) / step)
        val yMaxMs = step * tickCount
        fun yOfMillis(v: Long): Float = plotBottom - plotH * (v.toFloat() / yMaxMs.toFloat())

        // Horizontal grid + y labels (left rail).
        for (k in 1..tickCount) {
            val gy = yOfMillis(step * k)
            if (gy >= plotTop - 0.5f) {
                drawLine(
                    color = OneDayColors.AxisLine.copy(alpha = 0.55f),
                    start = Offset(plotLeft, gy),
                    end = Offset(plotRight, gy),
                    strokeWidth = dp(0.8f),
                )
            }
        }
        for (k in 0..tickCount) {
            val layout = measurer.measure(text = formatTick(step * k), style = TickStyle)
            drawText(
                textLayoutResult = layout,
                color = OneDayColors.Muted,
                topLeft = Offset(
                    plotLeft - dp(6f) - layout.size.width,
                    yOfMillis(step * k) - layout.size.height / 2f,
                ),
            )
        }
        drawLine(
            color = OneDayColors.AxisLine,
            start = Offset(plotLeft, plotBottom),
            end = Offset(plotRight, plotBottom),
            strokeWidth = dp(1.1f),
        )

        // X labels (all buckets when few, evenly thinned when many).
        for (i in 0 until n) {
            if (i !in shownLabels) continue
            val layout = measurer.measure(text = stats.buckets[i].span.axisLabel, style = XLabelStyle)
            drawText(
                textLayoutResult = layout,
                color = OneDayColors.Muted,
                topLeft = Offset(
                    (xs[i] - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width),
                    plotBottom + dp(6f),
                ),
            )
        }

        // Cumulative stack boundaries, in daily-average millis per bucket.
        val boundsVal = Array(layers.size + 1) { FloatArray(n) }
        for (c in layers.indices) {
            val id = layers[c].id
            for (i in 0 until n) {
                val days = bucketDays[i]
                val v = if (days > 0) ((stats.buckets[i].totals[id] ?: 0L) / days).toFloat() else 0f
                boundsVal[c + 1][i] = boundsVal[c][i] + v
            }
        }
        val boundsY = Array(layers.size + 1) { k ->
            FloatArray(n) { i -> plotBottom - plotH * (boundsVal[k][i] / yMaxMs.toFloat()) }
        }

        // Bands, bottom layer first: each fades from its pure colour at the top edge toward the
        // warm paper colour at the bottom edge, so stacked layers read as separate ribbons.
        for (c in layers.indices) {
            val topYs = boundsY[c + 1]
            val botYs = boundsY[c]
            val color = Color(layers[c].colorArgb)
            val path = buildBandPath(xs, topYs, botYs, dx)
            val gTop = topYs.minOrNull() ?: 0f
            val gBottom = maxOf(botYs.maxOrNull() ?: 0f, gTop + 1f)
            drawPath(
                path = path,
                brush = Brush.verticalGradient(
                    colors = listOf(color, lerp(color, OneDayColors.Background, 0.46f)),
                    startY = gTop,
                    endY = gBottom,
                ),
            )
        }
        // Thin paper-coloured gaps between layers, then a defined silhouette on the top edge.
        for (c in 1 until layers.size) {
            drawPath(
                path = buildLinePath(xs, boundsY[c], dx),
                color = OneDayColors.Background.copy(alpha = 0.9f),
                style = Stroke(width = dp(1.1f)),
            )
        }
        drawPath(
            path = buildLinePath(xs, boundsY[layers.size], dx),
            color = OneDayColors.Ink.copy(alpha = 0.55f),
            style = Stroke(width = dp(1.5f)),
        )
    }
}

// ---------------------------------------------------------------------------
// Ranked categories with proportion bars
// ---------------------------------------------------------------------------

@Composable
private fun RankingList(
    ranks: List<StatsCategory>,
    totalsByCat: Map<String, Long>,
    total: Long,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            text = "分类日均",
            color = OneDayColors.Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        )
        for (cat in ranks) {
            val v = totalsByCat[cat.id] ?: 0L
            val color = Color(cat.colorArgb)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 7.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(color)
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = cat.name,
                        color = OneDayColors.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatStatDuration(v),
                        color = OneDayColors.Ink,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = TnumStyle,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = percentLabel(v, total),
                        color = OneDayColors.Muted,
                        fontSize = 12.sp,
                        style = TnumStyle,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(40.dp),
                    )
                }
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(OneDayColors.Field)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(percentFraction(v, total))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(color)
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Pure helpers
// ---------------------------------------------------------------------------

private val TnumStyle = TextStyle(fontFeatureSettings = "tnum")

private val TickStyle = TextStyle(
    fontSize = 10.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
)

private val XLabelStyle = TextStyle(
    fontSize = 10.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)

/** "0m" instead of "<1m" for an exact zero total. */
private fun formatStatDuration(ms: Long): String = if (ms <= 0L) "0m" else formatCompactDuration(ms)

/** "42h18m" style total; zero → "0". */
private fun formatTick(ms: Long): String {
    if (ms <= 0L) return "0"
    val totalMinutes = ms / MINUTE_MS
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes == 0L -> "${hours}h"
        hours > 0 -> "${hours}h${minutes}m"
        else -> "${minutes}m"
    }
}

/** Smallest nice axis step so that max/step yields at most 4 gridlines. */
private fun niceStepMs(maxMs: Long): Long {
    if (maxMs <= 0L) return 30 * MINUTE_MS
    // 5m … 24h then 2d / 3d / 5d / 10d / 20d / 30d: multiples of 12h read cleanly in hours.
    val steps = longArrayOf(
        5, 10, 15, 30,
        60, 120, 180, 240, 360, 480, 720, 960, 1440,
        2880, 4320, 7200, 14400, 28800, 43200, 86400,
    )
    for (m in steps) {
        val s = m * MINUTE_MS
        if (maxMs <= s * 4L) return s
    }
    val day = 1440 * MINUTE_MS
    return maxOf(1L, (maxMs + 4L * day - 1L) / (4L * day)) * day
}

private fun percentLabel(value: Long, total: Long): String {
    if (total <= 0L || value <= 0L) return "0%"
    val pct = value * 100.0 / total
    return if (pct < 1.0) "<1%" else "${pct.roundToInt()}%"
}

/** Fraction of the bar to fill; tiny slices still get a visible sliver. */
private fun percentFraction(value: Long, total: Long): Float {
    if (total <= 0L || value <= 0L) return 0f
    return (value.toFloat() / total).coerceIn(0.02f, 1f)
}

/**
 * Per-point dy/dx tangents on a uniform grid using Fritsch–Carlson harmonic means:
 * C1-smooth cubic through every point and guaranteed not to overshoot between neighbours.
 */
private fun hermiteSlopes(ys: FloatArray, dx: Float): FloatArray {
    val n = ys.size
    if (n < 2) return FloatArray(n)
    val s = FloatArray(n - 1) { (ys[it + 1] - ys[it]) / dx }
    val m = FloatArray(n)
    m[0] = s[0]
    m[n - 1] = s[n - 2]
    for (i in 1 until n - 1) {
        m[i] = if (s[i - 1] * s[i] <= 0f) 0f else 2f * s[i - 1] * s[i] / (s[i - 1] + s[i])
    }
    return m
}

/** Closed band between two smooth curves over the same x positions. */
private fun buildBandPath(xs: FloatArray, topYs: FloatArray, botYs: FloatArray, dx: Float): Path {
    val n = xs.size
    val path = Path()
    val mt = hermiteSlopes(topYs, dx)
    val mb = hermiteSlopes(botYs, dx)
    path.moveTo(xs[0], topYs[0])
    for (i in 0 until n - 1) {
        path.cubicTo(
            xs[i] + dx / 3f, topYs[i] + mt[i] * dx / 3f,
            xs[i + 1] - dx / 3f, topYs[i + 1] - mt[i + 1] * dx / 3f,
            xs[i + 1], topYs[i + 1],
        )
    }
    path.lineTo(xs[n - 1], botYs[n - 1])
    for (i in n - 2 downTo 0) {
        path.cubicTo(
            xs[i + 1] - dx / 3f, botYs[i + 1] - mb[i + 1] * dx / 3f,
            xs[i] + dx / 3f, botYs[i] + mb[i] * dx / 3f,
            xs[i], botYs[i],
        )
    }
    path.close()
    return path
}

/** Open smooth curve through every point — used for layer separators and the silhouette. */
private fun buildLinePath(xs: FloatArray, ys: FloatArray, dx: Float): Path {
    val n = xs.size
    val path = Path()
    val m = hermiteSlopes(ys, dx)
    path.moveTo(xs[0], ys[0])
    for (i in 0 until n - 1) {
        path.cubicTo(
            xs[i] + dx / 3f, ys[i] + m[i] * dx / 3f,
            xs[i + 1] - dx / 3f, ys[i + 1] - m[i + 1] * dx / 3f,
            xs[i + 1], ys[i + 1],
        )
    }
    return path
}
