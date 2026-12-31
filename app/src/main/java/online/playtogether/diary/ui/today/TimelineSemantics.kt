package online.playtogether.diary.ui.today

import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver

/**
 * Test / accessibility hooks exposing the draw-phase timeline state.
 * They are read inside the semantics phase only, so updating them never triggers recomposition.
 */
val TimelineScaleLevel = SemanticsPropertyKey<Int>("TimelineScaleLevel")
val TimelinePxPerMinute = SemanticsPropertyKey<Float>("TimelinePxPerMinute")
val TimelineScrollY = SemanticsPropertyKey<Float>("TimelineScrollY")
val TimelineRedMinutes = SemanticsPropertyKey<Int>("TimelineRedMinutes")
val TimelineNowVisible = SemanticsPropertyKey<Boolean>("TimelineNowVisible")

var SemanticsPropertyReceiver.timelineScaleLevel by TimelineScaleLevel
var SemanticsPropertyReceiver.timelinePxPerMinute by TimelinePxPerMinute
var SemanticsPropertyReceiver.timelineScrollY by TimelineScrollY
var SemanticsPropertyReceiver.timelineRedMinutes by TimelineRedMinutes
var SemanticsPropertyReceiver.timelineNowVisible by TimelineNowVisible

const val TIMELINE_TEST_TAG = "today_timeline"
