package online.playtogether.diary.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.LocalPharmacy
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Weekend
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import online.playtogether.diary.domain.EventType

/**
 * Deep ink derived from the item's own fill. Since every sub-item inherits its group colour,
 * items in the same group automatically share the same ink.
 */
fun eventInk(event: EventType): Color = lerp(Color(event.colorArgb), Color(0xFF241C2E), 0.72f)

/** Adaptive ink for coloured blocks: deep ink on very light fills, white on saturated ones. */
fun chipInk(fill: Color): Color {
    val luminance = 0.299f * fill.red + 0.587f * fill.green + 0.114f * fill.blue
    return if (luminance > 0.72f) OneDayColors.Ink else OneDayColors.White
}

fun eventIconFor(iconKey: String): ImageVector = when (iconKey) {
    "work" -> Icons.Outlined.WorkOutline
    "study", "menubook" -> Icons.AutoMirrored.Outlined.MenuBook
    "food", "restaurant" -> Icons.Outlined.Restaurant
    "exercise", "fitness" -> Icons.Outlined.FitnessCenter
    "sleep" -> Icons.Outlined.Bedtime
    "bedtime" -> Icons.Outlined.Bedtime
    "rest", "weekend" -> Icons.Outlined.Weekend
    "entertainment", "movie" -> Icons.Outlined.Movie
    "life", "home" -> Icons.Outlined.Home
    "social", "groups" -> Icons.Outlined.Groups
    "date" -> Icons.Outlined.FavoriteBorder
    "phonecall" -> Icons.Outlined.Call
    "travel", "bus" -> Icons.Outlined.DirectionsBus
    "health" -> Icons.Outlined.FitnessCenter
    "alarm" -> Icons.Outlined.Alarm
    "clean" -> Icons.Outlined.CleaningServices
    "label" -> Icons.AutoMirrored.Outlined.Label
    "school" -> Icons.Outlined.School
    "assignment" -> Icons.AutoMirrored.Outlined.Assignment
    "laptop" -> Icons.Outlined.Laptop
    "pharmacy" -> Icons.Outlined.LocalPharmacy
    "walk" -> Icons.AutoMirrored.Outlined.DirectionsWalk
    "selfimprove" -> Icons.Outlined.SelfImprovement
    "music" -> Icons.Outlined.MusicNote
    else -> Icons.AutoMirrored.Outlined.Label
}
