package online.playtogether.diary.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import online.playtogether.diary.ui.theme.OneDayColors

/**
 * Shared auxiliary-button spec for the whole app (the home TimerDock CTA is deliberately
 * excluded). One look everywhere: 48dp tall, 14dp corners, 14.5sp extra-bold label, 18dp icon,
 * and a subtle press-down shrink so every secondary action feels the same.
 */
object AuxButtonSpec {
    val Height: Dp = 48.dp
    val Corner = RoundedCornerShape(14.dp)
    val LabelSize = 14.5.sp
    val IconSize: Dp = 18.dp
    val IconGap: Dp = 6.dp
    val IconButtonSize: Dp = 44.dp
    val IconButtonGlyph: Dp = 21.dp
}

enum class AuxButtonTone { Primary, Soft, Tinted, Danger, DangerSoft }

private data class AuxToneColors(
    val container: Color,
    val content: Color,
    val disabledContainer: Color,
    val disabledContent: Color,
)

private fun toneColors(tone: AuxButtonTone): AuxToneColors = when (tone) {
    AuxButtonTone.Primary -> AuxToneColors(
        container = OneDayColors.Primary,
        content = OneDayColors.White,
        disabledContainer = OneDayColors.Primary.copy(alpha = 0.28f),
        disabledContent = OneDayColors.White.copy(alpha = 0.85f),
    )
    AuxButtonTone.Soft -> AuxToneColors(
        container = OneDayColors.Field,
        content = OneDayColors.Ink,
        disabledContainer = OneDayColors.Field.copy(alpha = 0.55f),
        disabledContent = OneDayColors.Muted,
    )
    AuxButtonTone.Tinted -> AuxToneColors(
        container = OneDayColors.PrimaryContainer,
        content = OneDayColors.PrimaryDark,
        disabledContainer = OneDayColors.Field,
        disabledContent = OneDayColors.Muted,
    )
    AuxButtonTone.Danger -> AuxToneColors(
        container = OneDayColors.Danger,
        content = OneDayColors.White,
        disabledContainer = OneDayColors.Danger.copy(alpha = 0.28f),
        disabledContent = OneDayColors.White.copy(alpha = 0.85f),
    )
    AuxButtonTone.DangerSoft -> AuxToneColors(
        container = OneDayColors.DangerContainer,
        content = OneDayColors.Danger,
        disabledContainer = OneDayColors.Field,
        disabledContent = OneDayColors.Muted,
    )
}

/** Standard labelled auxiliary button (text, optional leading icon). */
@Composable
fun AuxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: AuxButtonTone = AuxButtonTone.Soft,
    enabled: Boolean = true,
    height: Dp = AuxButtonSpec.Height,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp),
) {
    val colors = toneColors(tone)
    val container = if (enabled) colors.container else colors.disabledContainer
    val content = if (enabled) colors.content else colors.disabledContent
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "auxButtonPress",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(height)
            .clip(AuxButtonSpec.Corner)
            .background(container)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(AuxButtonSpec.IconSize),
                    tint = content,
                )
                Spacer(Modifier.width(AuxButtonSpec.IconGap))
            }
            Text(
                text = text,
                color = content,
                fontSize = AuxButtonSpec.LabelSize,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
        }
    }
}

/** Standard circular icon-only auxiliary button (header actions, back, step arrows, close). */
@Composable
fun AuxIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = AuxButtonSpec.IconButtonSize,
    iconSize: Dp = AuxButtonSpec.IconButtonGlyph,
    container: Color = OneDayColors.Field,
    disabledContainer: Color = OneDayColors.Field.copy(alpha = 0.55f),
    tint: Color = OneDayColors.Ink,
    disabledTint: Color = OneDayColors.Muted.copy(alpha = 0.55f),
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "auxIconPress",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) container else disabledContainer)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = if (enabled) tint else disabledTint,
        )
    }
}
