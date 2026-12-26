package com.oneday.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Bright candy palette: warm off-white paper, deep ink, juicy saturated category fills. */
object OneDayColors {
    val Background = Color(0xFFFFFCF5)
    val Sheet = Color(0xFFFFFFFF)
    val Dock = Color(0xFFFFFFFF)
    val Ink = Color(0xFF241130)
    val InkSoft = Color(0xFF43335A)
    val Muted = Color(0xFF6B5A86)
    val AxisLine = Color(0xFFCDBFE0)
    val AxisText = Color(0xFF3A2A52)
    val AxisTick = Color(0xFFA794C4)
    val LiveFill = Color(0xFFFFD98A)
    val LiveFillHot = Color(0xFFFFC24D)
    val LiveBorder = Color(0xFFFF7A00)
    val LiveText = Color(0xFF7A3300)
    val LiveDot = Color(0xFF16A34A)
    // "（空）" is a neutral, no-data state — warm greys keep it distinct from the purple
    // theme and from every coloured category (and from 其他's cool blue-grey).
    val UndefinedFill = Color(0xFFEAE5DB)
    val UndefinedBorder = Color(0xFFB9AD99)
    val UndefinedText = Color(0xFF554A3A)
    // "待编辑" is the purple dashed state of a cleared clip or time dragged away in the edit
    // sheet: clearly distinct from both the grey "（空）" ghosts and any category colour.
    val PendingEditFill = Color(0xFFF3EAFF)
    val PendingEditBorder = Color(0xFF9B5CF6)
    val PendingEditText = Color(0xFF6B3FA0)
    val Primary = Color(0xFF7B2FF7)
    val PrimaryDark = Color(0xFF4B0FB0)
    val PrimaryContainer = Color(0xFFEBDDFF)
    val Selection = Color(0xFFFF2E88)
    val Red = Color(0xFFFF2D55)
    val RedSoft = Color(0xFFFFE0E8)
    val Amber = Color(0xFFFFAB00)
    val Sun = Color(0xFFFFE01A)
    val Mint = Color(0xFF00C9A7)
    val Sky = Color(0xFF00A8F3)
    val Pink = Color(0xFFFF3D9A)
    val Field = Color(0xFFF2ECFA)
    val FieldPressed = Color(0xFFE4D8F5)
    val Border = Color(0xFFD3C4E6)
    val Hairline = Color(0xFFE8DFF2)
    val Danger = Color(0xFFE10B3C)
    val DangerContainer = Color(0xFFFFE0E8)
    val White = Color(0xFFFFFFFF)
    val Scrim = Color(0x33000000)
}

private val OneDayColorScheme = lightColorScheme(
    primary = OneDayColors.Primary,
    onPrimary = OneDayColors.White,
    primaryContainer = OneDayColors.PrimaryContainer,
    onPrimaryContainer = OneDayColors.PrimaryDark,
    secondary = OneDayColors.Pink,
    onSecondary = OneDayColors.White,
    background = OneDayColors.Background,
    onBackground = OneDayColors.Ink,
    surface = OneDayColors.Sheet,
    onSurface = OneDayColors.Ink,
    surfaceVariant = OneDayColors.Field,
    onSurfaceVariant = OneDayColors.InkSoft,
    outline = OneDayColors.Border,
    error = OneDayColors.Danger,
    onError = OneDayColors.White,
)

@Composable
fun OneDayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OneDayColorScheme,
        typography = Typography(),
        content = content,
    )
}
