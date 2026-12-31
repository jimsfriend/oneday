package online.playtogether.diary.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import online.playtogether.diary.domain.LunarCalendar
import online.playtogether.diary.ui.components.AuxIconButton
import online.playtogether.diary.ui.theme.OneDayColors
import online.playtogether.diary.ui.today.OneDaySheet
import java.time.LocalDate
import java.time.YearMonth

private val PICKER_WEEKDAYS = arrayOf("一", "二", "三", "四", "五", "六", "日")

/**
 * Standalone single-date calendar control, shown in a bottom sheet.
 *
 * Styled after the calendar page ([CalendarRoute]): one month per view with weekday header,
 * day numbers in circles and the lunar label underneath; the currently selected day is filled
 * with the primary colour, today gets a tinted circle. Tapping a day picks it and closes.
 */
@Composable
fun CalendarPickerSheet(
    title: String,
    initial: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    var month by remember(initial) { mutableStateOf(YearMonth.from(initial)) }

    OneDaySheet(
        onDismissRequest = onDismiss,
        maxHeightFraction = 0.92f,
    ) {
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            color = OneDayColors.Ink,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonthStepButton(Icons.Outlined.ChevronLeft, "上个月") { month = month.minusMonths(1) }
            Text(
                text = "${month.year}年${month.monthValue}月",
                color = OneDayColors.Ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            MonthStepButton(Icons.Outlined.ChevronRight, "下个月") { month = month.plusMonths(1) }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
        ) {
            for (day in PICKER_WEEKDAYS) {
                Text(
                    text = day,
                    color = OneDayColors.AxisText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Always six rows of seven cells so the sheet keeps one fixed height for every month
        // (a 4-week month would otherwise make the sheet shorter than a 5-week one).
        val leading = month.atDay(1).dayOfWeek.value - 1
        val daysInMonth = month.lengthOfMonth()
        for (rowIndex in 0 until 6) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (column in 0..6) {
                    val offset = rowIndex * 7 + column - leading
                    val dayNum = offset + 1
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (offset >= 0 && dayNum <= daysInMonth) {
                            val date = month.atDay(dayNum)
                            PickerDayCell(
                                date = date,
                                selected = date == initial,
                                isToday = date == today,
                                onClick = { onPick(date) },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun MonthStepButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    AuxIconButton(
        icon = icon,
        contentDescription = description,
        onClick = onClick,
    )
}

@Composable
private fun PickerDayCell(
    date: LocalDate,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
) {
    val lunar = remember(date) { LunarCalendar.labelFor(date) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    when {
                        selected -> OneDayColors.Primary
                        isToday -> OneDayColors.PrimaryContainer
                        else -> Color.Transparent
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                color = when {
                    selected -> OneDayColors.White
                    isToday -> OneDayColors.PrimaryDark
                    else -> OneDayColors.Ink
                },
                fontSize = 14.sp,
                fontWeight = if (selected || isToday) FontWeight.Bold else FontWeight.Medium,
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
        }
    }
}
