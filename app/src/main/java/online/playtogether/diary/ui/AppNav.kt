package online.playtogether.diary.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import online.playtogether.diary.ui.export.ExportOutcome
import java.time.LocalDate

/** One screen in the app's back stack. Dates travel with the entry so Back restores the right day. */
sealed interface AppDestination {
    data class Today(val date: LocalDate?) : AppDestination
    data object Search : AppDestination
    data object Stats : AppDestination
    data object Export : AppDestination
    data object Calendar : AppDestination
    data object Settings : AppDestination
    data object About : AppDestination
    data class ExportResult(val outcome: ExportOutcome) : AppDestination
}

/**
 * Minimal navigation stack shared by Android and desktop (no platform navigator dependency).
 * [forward] records the last operation's direction so page transitions can slide the right way.
 */
class AppNav(initial: AppDestination = AppDestination.Today(null)) {
    private var entries by mutableStateOf(listOf(initial))

    var forward by mutableStateOf(true)
        private set

    val current: AppDestination get() = entries.last()
    val canPop: Boolean get() = entries.size > 1

    fun push(destination: AppDestination) {
        if (destination == current) return
        forward = true
        entries = entries + destination
    }

    fun pop() {
        if (!canPop) return
        forward = false
        entries = entries.dropLast(1)
    }

    /** Leaves a single root entry — used by "回到今天" so Back never returns to a stale calendar. */
    fun replaceRoot(destination: AppDestination) {
        forward = false
        entries = listOf(destination)
    }
}
