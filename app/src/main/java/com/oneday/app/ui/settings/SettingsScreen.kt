package com.oneday.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oneday.app.ui.components.AuxIconButton
import com.oneday.app.ui.theme.OneDayColors

/**
 * Settings page: general app utilities (category management, about). The colour-scheme picker
 * has been retired — categories now keep their own fixed colours.
 */
@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    versionName: String = "0.1.0",
    onOpenAbout: () -> Unit = {},
    onResetScale: () -> Unit = {},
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
                text = "设置",
                color = OneDayColors.Ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }

        SectionLabel("显示", top = 18.dp)
        SettingsCard {
            SettingsRow(
                icon = Icons.Outlined.AspectRatio,
                title = "恢复默认比例",
                subtitle = "时间轴缩放恢复一屏一天",
                onClick = onResetScale,
                showChevron = false,
            )
        }

        SectionLabel("关于", top = 22.dp)
        SettingsCard {
            SettingsRow(
                icon = Icons.Outlined.Info,
                title = "关于 OneDay",
                subtitle = "版本 $versionName",
                onClick = onOpenAbout,
            )
        }

        Text(
            text = "OneDay · 记录每一天",
            color = OneDayColors.Muted,
            fontSize = 11.5.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 28.dp),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SectionLabel(text: String, top: Dp) {
    Text(
        text = text,
        color = OneDayColors.InkSoft,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = top, start = 2.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(OneDayColors.Sheet)
            .border(1.dp, OneDayColors.Hairline, shape),
        content = { content() },
    )
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    showChevron: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(OneDayColors.Field),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = OneDayColors.PrimaryDark,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = OneDayColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                color = OneDayColors.Muted,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = OneDayColors.Muted,
            )
        }
    }
}
