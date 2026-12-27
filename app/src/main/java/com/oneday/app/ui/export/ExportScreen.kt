package com.oneday.app.ui.export

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneday.app.ui.calendar.CalendarPickerSheet
import com.oneday.app.ui.components.AuxButton
import com.oneday.app.ui.components.AuxButtonTone
import com.oneday.app.ui.theme.OneDayColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Export sheet opened from the home "更多" menu. Owns its date range (default: last month),
 * independent of the statistics page, so exporting never looks like a stats-range action.
 */
@Composable
fun ExportSheet(
    today: LocalDate,
    exporting: Boolean,
    exported: PdfOutcome?,
    onDismiss: () -> Unit,
    onGenerate: (LocalDate, LocalDate) -> Unit,
    onViewResult: (PdfOutcome) -> Unit,
    onOpen: (PdfOutcome) -> Unit,
) {
    var startDate by remember(today) { mutableStateOf(today.minusMonths(1)) }
    var endDate by remember(today) { mutableStateOf(today) }
    var pickingDate by remember { mutableStateOf<Boolean?>(null) }
    val invalid = startDate.isAfter(endDate)
    val blocked = invalid || exporting

    // Floating card anchored just above the bottom edge (not edge-to-edge like a normal sheet).
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    FloatingCardOverlay(
        onDismiss = { if (!exporting) onDismiss() },
        visibleState = visibleState,
    ) {
        val pdf = exported
        when {
            pdf != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(OneDayColors.PrimaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = OneDayColors.PrimaryDark,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "PDF 已生成",
                            color = OneDayColors.Ink,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "${pdf.rangeLabel} · 共 ${pdf.pageCount} 页",
                            color = OneDayColors.Muted,
                            fontSize = 11.5.sp,
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SheetActionButton(
                        label = "查看",
                        icon = Icons.Outlined.Description,
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = { onViewResult(pdf) },
                    )
                    SheetActionButton(
                        label = "打开",
                        icon = Icons.Outlined.OpenInNew,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(pdf) },
                    )
                }
                Spacer(Modifier.height(2.dp))
            }

            exporting -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(34.dp),
                        color = OneDayColors.Primary,
                        strokeWidth = 3.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "正在导出 PDF…",
                        color = OneDayColors.InkSoft,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${fmtDate(startDate)} 至 ${fmtDate(endDate)}",
                        color = OneDayColors.Muted,
                        fontSize = 11.5.sp,
                        style = TnumStyle,
                    )
                }
            }

            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "导出日志",
                            color = OneDayColors.Ink,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "选择起止日期生成这段时间日志的 PDF",
                            color = OneDayColors.Muted,
                            fontSize = 11.sp,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                val totalDays = if (invalid) 0L else ChronoUnit.DAYS.between(startDate, endDate) + 1L
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(OneDayColors.Field)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    RangeLine(
                        label = "开始时间",
                        value = fmtDate(startDate),
                        onClick = { pickingDate = true },
                    )
                    Spacer(Modifier.height(9.dp))
                    RangeLine(
                        label = "结束时间",
                        value = fmtDate(endDate),
                        onClick = { pickingDate = false },
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(OneDayColors.Border)
                    )
                    Spacer(Modifier.height(10.dp))
                    RangeLine(label = "总天数", value = if (invalid) "—" else "$totalDays 天")
                }
                if (invalid) {
                    Text(
                        text = "开始日期不能晚于结束日期",
                        color = OneDayColors.Danger,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 8.dp, start = 2.dp),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SheetActionButton(
                        label = "取消",
                        icon = null,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss,
                    )
                    SheetActionButton(
                        label = "导出 PDF",
                        icon = Icons.Outlined.Description,
                        primary = true,
                        modifier = Modifier.weight(1f),
                        enabled = !blocked,
                        onClick = { onGenerate(startDate, endDate) },
                    )
                }
            }
        }
    }
    val picker = pickingDate
    if (picker != null) {
        CalendarPickerSheet(
            title = if (picker) "选择开始日期" else "选择结束日期",
            initial = if (picker) startDate else endDate,
            today = today,
            onDismiss = { pickingDate = null },
            onPick = { date ->
                if (picker) startDate = date else endDate = date
                pickingDate = null
            },
        )
    }
}

/**
 * Scrim + bottom-anchored floating card (inset from every edge, rounded on all corners).
 * Mirrors the sheet look but never touches the screen edges.
 */
@Composable
private fun FloatingCardOverlay(
    onDismiss: () -> Unit,
    visibleState: MutableTransitionState<Boolean>,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(OneDayColors.Scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        AnimatedVisibility(
            visibleState = visibleState,
            enter = slideInVertically(animationSpec = tween(240)) { height -> height } +
                fadeIn(animationSpec = tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(OneDayColors.Sheet)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
                content = { content() },
            )
        }
    }
}

@Composable
private fun RangeLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = OneDayColors.Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            color = OneDayColors.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = TnumStyle,
        )
        if (onClick != null) {
            Spacer(Modifier.width(7.dp))
            Icon(
                imageVector = Icons.Outlined.DateRange,
                contentDescription = "选择${label}",
                modifier = Modifier.size(16.dp),
                tint = OneDayColors.Muted,
            )
        }
    }
}

private val TnumStyle = TextStyle(fontFeatureSettings = "tnum")

private fun fmtDate(date: LocalDate): String =
    "%d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth)

@Composable
private fun SheetActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    AuxButton(
        text = label,
        icon = icon,
        tone = if (primary) AuxButtonTone.Primary else AuxButtonTone.Soft,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
    )
}
