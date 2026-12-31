package online.playtogether.diary.ui.export

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.TableView
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import online.playtogether.diary.ui.calendar.CalendarPickerSheet
import online.playtogether.diary.ui.components.AuxButton
import online.playtogether.diary.ui.components.AuxButtonSpec
import online.playtogether.diary.ui.components.AuxButtonTone
import online.playtogether.diary.ui.components.AuxIconButton
import online.playtogether.diary.ui.theme.OneDayColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Standalone spreadsheet export page, opened from the home "更多" menu. Owns its date range
 * (default: last month), independent of the statistics page.
 */
@Composable
fun ExportRoute(
    today: LocalDate,
    exporting: Boolean,
    onBack: () -> Unit,
    onGenerate: (LocalDate, LocalDate) -> Unit,
) {
    var startDate by remember(today) { mutableStateOf(today.minusMonths(1)) }
    var endDate by remember(today) { mutableStateOf(today) }
    var pickingDate by remember { mutableStateOf<Boolean?>(null) }
    val invalid = startDate.isAfter(endDate)
    val blocked = invalid || exporting
    val totalDays = if (invalid) 0L else ChronoUnit.DAYS.between(startDate, endDate) + 1L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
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
                text = "导出日志",
                color = OneDayColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Text(
                text = "选择起止日期生成 Excel 表格，跨天记录保持单行不拆分",
                color = OneDayColors.Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(18.dp))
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
                        .background(OneDayColors.Border),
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
            Spacer(Modifier.height(24.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (exporting) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(AuxButtonSpec.Height),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = OneDayColors.Primary,
                            strokeWidth = 2.5.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "正在生成表格…",
                            color = OneDayColors.InkSoft,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    AuxButton(
                        text = "导出表格",
                        icon = Icons.Outlined.TableView,
                        tone = AuxButtonTone.Primary,
                        modifier = Modifier.fillMaxWidth(),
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

@Composable
private fun RangeLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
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
