package com.oneday.app.ui.export

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneday.app.ui.components.AuxButton
import com.oneday.app.ui.components.AuxButtonTone
import com.oneday.app.ui.components.AuxIconButton
import com.oneday.app.ui.theme.OneDayColors
import java.time.LocalDate

/**
 * Platform-neutral description of a generated PDF. [preview] is the first page rendered by the
 * platform (Android uses PdfRenderer); it is null when the platform cannot render a preview.
 */
data class PdfOutcome(
    val path: String,
    val rangeLabel: String,
    val pageCount: Int,
    val preview: ImageBitmap? = null,
)

/** Platform hooks for generating and acting on a PDF. Defaults keep Desktop compiling cleanly. */
data class PdfActions(
    val generate: (LocalDate, LocalDate, (PdfOutcome?) -> Unit) -> Unit = { _, _, _ -> },
    val save: (PdfOutcome) -> Unit = {},
    val share: (PdfOutcome) -> Unit = {},
    val open: (PdfOutcome) -> Unit = {},
)

/** Result page shown after export: a PDF preview plus save / share / open actions. */
@Composable
fun PdfResultRoute(
    pdf: PdfOutcome,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
) {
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
                    text = "PDF 已生成",
                    color = OneDayColors.Ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "${pdf.rangeLabel} · 共 ${pdf.pageCount} 页",
                    color = OneDayColors.Muted,
                    fontSize = 11.sp,
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 24.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(14.dp)
            val maxW = maxWidth
            val maxH = maxHeight
            // A4 ratio 1 : 1.414, fit inside the available area.
            val cardW = minOf(maxW, maxH / 1.414f)
            val cardH = cardW * 1.414f
            Box(
                modifier = Modifier
                    .size(cardW, cardH)
                    .shadow(12.dp, shape)
                    .clip(shape)
                    .background(OneDayColors.Sheet)
                    .border(1.dp, OneDayColors.Border, shape),
                contentAlignment = Alignment.Center,
            ) {
                val preview = pdf.preview
                if (preview != null) {
                    Image(
                        bitmap = preview,
                        contentDescription = "PDF 第一页预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = OneDayColors.Primary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "OneDay 日志",
                            color = OneDayColors.Ink,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${pdf.rangeLabel} · ${pdf.pageCount} 页",
                            color = OneDayColors.Muted,
                            fontSize = 12.sp,
                        )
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
            ResultAction(
                label = "保存",
                icon = Icons.Outlined.SaveAlt,
                modifier = Modifier.weight(1f),
                primary = false,
                onClick = onSave,
            )
            ResultAction(
                label = "分享",
                icon = Icons.Outlined.Share,
                modifier = Modifier.weight(1f),
                primary = true,
                onClick = onShare,
            )
            ResultAction(
                label = "查看",
                icon = Icons.Outlined.OpenInNew,
                modifier = Modifier.weight(1f),
                primary = false,
                onClick = onOpen,
            )
        }
    }
}

@Composable
private fun ResultAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    primary: Boolean,
    onClick: () -> Unit,
) {
    AuxButton(
        text = label,
        icon = icon,
        tone = if (primary) AuxButtonTone.Primary else AuxButtonTone.Soft,
        onClick = onClick,
        modifier = modifier,
    )
}
