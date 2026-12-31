package online.playtogether.diary.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import online.playtogether.diary.ui.components.AuxIconButton
import online.playtogether.diary.ui.theme.OneDayColors

/** About page pushed from Settings: app identity, version, and privacy note. */
@Composable
fun AboutRoute(
    versionName: String,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OneDayColors.Background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 32.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuxIconButton(
                icon = Icons.Outlined.ChevronLeft,
                contentDescription = "返回",
                onClick = onBack,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "关于 OneDay",
                color = OneDayColors.Ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(74.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(OneDayColors.PrimaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Timeline,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = OneDayColors.PrimaryDark,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "OneDay",
                color = OneDayColors.Ink,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "版本 $versionName",
                color = OneDayColors.Muted,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = "记录每一天，看清时间花在哪。",
                color = OneDayColors.InkSoft,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 14.dp),
            )
        }

        AboutBlock(
            title = "关于应用",
            body = "OneDay 用一条连续的时间轴记录你的每一天，支持分类标记、日历回顾、区间统计与表格导出。",
            top = 26.dp,
        )
        AboutBlock(
            title = "数据与隐私",
            body = "所有记录只保存在本机，不会上传到服务器，也无需联网。",
            top = 10.dp,
        )
    }
}

@Composable
private fun AboutBlock(title: String, body: String, top: Dp) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = top)
            .clip(shape)
            .background(OneDayColors.Sheet)
            .border(1.dp, OneDayColors.Hairline, shape)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            color = OneDayColors.InkSoft,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = body,
            color = OneDayColors.Muted,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
        )
    }
}
