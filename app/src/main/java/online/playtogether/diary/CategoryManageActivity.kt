package online.playtogether.diary

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import online.playtogether.diary.domain.TimelineData
import online.playtogether.diary.ui.theme.OneDayTheme
import online.playtogether.diary.ui.today.CategoryEditorBack
import online.playtogether.diary.ui.today.CategoryManageScreen
import kotlinx.coroutines.launch

/** Standalone Activity for the category management page, with a real Activity slide transition. */
class CategoryManageActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
        val store = (application as OneDayApplication).repository
        setContent {
            OneDayTheme {
                val timeline by store.timeline.collectAsState(TimelineData())
                BackHandler {
                    val editorBack = CategoryEditorBack.active
                    if (editorBack != null) editorBack() else finishWithTransition()
                }
                CategoryManageScreen(
                    events = timeline.events,
                    onDismiss = { finishWithTransition() },
                    onSaveCategory = { event ->
                        lifecycleScope.launch { store.upsertEventType(event) }
                    },
                    onDeleteCategory = { id ->
                        lifecycleScope.launch { store.hideEventType(id) }
                    },
                    onReorderCategories = { ids ->
                        lifecycleScope.launch { store.reorderEventTypes(ids) }
                    },
                    onResetDefaultColors = {
                        lifecycleScope.launch {
                            val changed = store.resetDefaultEventColors()
                            Toast.makeText(
                                this@CategoryManageActivity,
                                if (changed > 0) "已恢复 $changed 项默认配色" else "已是默认配色",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
        }
    }

    private fun finishWithTransition() {
        finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, CategoryManageActivity::class.java))
        }
    }
}
