package com.oneday.app.ui.export

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneday.app.domain.ExportRow
import com.oneday.app.ui.components.AuxButton
import com.oneday.app.ui.components.AuxButtonTone
import com.oneday.app.ui.components.AuxIconButton
import com.oneday.app.ui.theme.OneDayColors
import java.time.LocalDate

/** Platform-neutral description of a generated spreadsheet. */
data class ExportOutcome(
    val path: String,
    val rangeLabel: String,
    val rows: List<ExportRow>,
)

/** Platform hooks for generating and acting on the exported spreadsheet. */
data class ExportActions(
    val generate: (LocalDate, LocalDate, (ExportOutcome?) -> Unit) -> Unit = { _, _, _ -> },
    val save: (ExportOutcome) -> Unit = {},
    val share: (ExportOutcome) -> Unit = {},
)

/** Result page shown after export: a compact table preview plus save / share actions. */
@Composable
fun ExportResultRoute(
    outcome: ExportOutcome,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    val columnWidths = listOf(96.dp, 108.dp, 76.dp, 104.dp, 220.dp)
    val totalWidth = columnWidths.reduce { acc, w -> acc + w }
    val headers = listOf("日期", "时间段", "时长", "分类", "说明")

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
                .height(60.dp)
                .padding(start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuxIconButton(
                icon = Icons.Outlined.ChevronLeft,
                contentDescription = "返回",
                onClick = onBack,
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = "表格已生成",
                    color = OneDayColors.Ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "${outcome.rangeLabel} · 共 ${outcome.rows.size} 条记录",
                    color = OneDayColors.Muted,
                    fontSize = 11.sp,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(OneDayColors.Sheet)
                .border(1.dp, OneDayColors.Border, RoundedCornerShape(14.dp)),
        ) {
            val hScroll = rememberScrollState()
            val vScroll = rememberScrollState()
            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                Column(modifier = Modifier.width(totalWidth)) {
                    Row(
                        modifier = Modifier
                            .width(totalWidth)
                            .background(OneDayColors.PrimaryContainer)
                            .height(36.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        headers.forEachIndexed { i, label ->
                            Text(
                                text = label,
                                color = OneDayColors.PrimaryDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                modifier = Modifier
                                    .width(columnWidths[i])
                                    .padding(horizontal = 8.dp),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .width(totalWidth)
                            .height(1.dp)
                            .background(OneDayColors.Border),
                    )
                    Column(modifier = Modifier.verticalScroll(vScroll)) {
                        if (outcome.rows.isEmpty()) {
                            Text(
                                text = "这段时间没有记录",
                                color = OneDayColors.Muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                        outcome.rows.forEachIndexed { index, row ->
                            val cells = listOf(
                                row.cells.getOrNull(0).orEmpty(),
                                listOfNotNull(row.cells.getOrNull(1), row.cells.getOrNull(2))
                                    .joinToString(" – "),
                                row.cells.getOrNull(3).orEmpty(),
                                row.cells.getOrNull(4).orEmpty(),
                                row.cells.getOrNull(5).orEmpty(),
                            )
                            val rowBg = if (index % 2 == 1) OneDayColors.Field else OneDayColors.Sheet
                            val catTint = row.colorArgb?.let { tint(it, 0.20f) }
                            Row(
                                modifier = Modifier
                                    .width(totalWidth)
                                    .background(rowBg)
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                cells.forEachIndexed { i, text ->
                                    val tinted = i == 3 && catTint != null
                                    Text(
                                        text = text,
                                        color = when {
                                            row.muted && i == 3 -> OneDayColors.Muted
                                            tinted -> OneDayColors.Ink
                                            else -> OneDayColors.InkSoft
                                        },
                                        fontSize = 11.5.sp,
                                        fontWeight = if (tinted) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .width(columnWidths[i])
                                            .background(if (tinted) catTint!! else Color.Transparent)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Box(
                                Modifier
                                    .width(totalWidth)
                                    .height(1.dp)
                                    .background(OneDayColors.Hairline),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(OneDayColors.Sheet)
                .border(1.dp, OneDayColors.Hairline)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AuxButton(
                text = "保存",
                icon = Icons.Outlined.SaveAlt,
                tone = AuxButtonTone.Soft,
                modifier = Modifier.weight(1f),
                onClick = onSave,
            )
            AuxButton(
                text = "分享",
                icon = Icons.Outlined.Share,
                tone = AuxButtonTone.Primary,
                modifier = Modifier.weight(1f),
                onClick = onShare,
            )
        }
    }
}

/** Matches the light category tint used by XlsxExporter so dark ink stays readable. */
private fun tint(argb: Int, ratio: Float): Color {
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    fun mix(v: Int) = (v + (255 - v) * (1f - ratio)).toInt().coerceIn(0, 255)
    return Color((0xFF shl 24) or (mix(r) shl 16) or (mix(g) shl 8) or mix(b))
}
