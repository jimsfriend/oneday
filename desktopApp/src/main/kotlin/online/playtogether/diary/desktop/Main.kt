package online.playtogether.diary.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import online.playtogether.diary.ui.AppRoot
import online.playtogether.diary.ui.theme.OneDayTheme
import online.playtogether.diary.ui.today.TodayViewModel
import java.awt.Robot
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import javax.imageio.ImageIO

/**
 * Preview clock: starts at 23:50 local time "today" and keeps ticking with real time.
 * It lets the mock day (00:00 → now) show a full, rich timeline at any hour of the real day,
 * while the live clip still grows second by second.
 *
 * The simulated time wraps back to 23:50 every 10 minutes so the preview day never crosses
 * midnight (crossing would roll the calendar and hide the seeded mock day).
 */
private fun demoClock(zone: ZoneId): () -> Long {
    val realStart = System.currentTimeMillis()
    val demoStart = Instant.ofEpochMilli(realStart)
        .atZone(zone)
        .toLocalDate()
        .atTime(23, 50)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
    val windowMillis = 10 * 60_000L - 1_000L
    return { demoStart + (System.currentTimeMillis() - realStart) % windowMillis }
}

/** Minimal image transferable for the system clipboard (no Swing dependency needed). */
private class ImageTransferable(private val image: java.awt.Image) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor
    override fun getTransferData(flavor: DataFlavor): Any {
        if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
        return image
    }
}

fun main() = application {
    val zone = remember { ZoneId.systemDefault() }
    val clock = remember { demoClock(zone) }
    val store = remember { InMemoryTimelineStore(zone, clock) }
    val viewModel = remember { TodayViewModel(store, zone, clock) }

    Window(
        onCloseRequest = ::exitApplication,
        title = "OneDay",
        state = rememberWindowState(
            position = WindowPosition.Aligned(Alignment.Center),
            width = 430.dp,
            height = 900.dp,
        ),
    ) {
        // Desktop export: grab the whole app window, save a PNG under artifacts/export and
        // put it on the system clipboard so it can be pasted/shared anywhere.
        val onExport: () -> Unit = {
            Thread {
                try {
                    val awtWindow = java.awt.Window.getWindows().firstOrNull {
                        it is java.awt.Frame && it.isShowing && it.title == "OneDay"
                    }
                    if (awtWindow == null) {
                        viewModel.showMessage("截图失败：找不到窗口")
                        return@Thread
                    }
                    awtWindow.toFront()
                    Thread.sleep(220)
                    val image = Robot().createScreenCapture(awtWindow.bounds)
                    // Gradle :desktopApp:run runs with desktopApp/ as the working dir; step up
                    // to the project root so exports land beside the other artifacts.
                    val cwd = File(System.getProperty("user.dir"))
                    val root = if (cwd.name == "desktopApp") cwd.parentFile ?: cwd else cwd
                    val dir = File(root, "artifacts/export").apply { mkdirs() }
                    val name = "OneDay-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".png"
                    val file = File(dir, name)
                    ImageIO.write(image, "png", file)
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(ImageTransferable(image), null)
                    viewModel.showMessage("截图已保存：${file.absolutePath}（已复制到剪贴板）")
                } catch (t: Throwable) {
                    viewModel.showMessage("截图失败：${t.message ?: "未知错误"}")
                }
            }.start()
        }
        OneDayTheme {
            AppRoot(viewModel, zone = zone, onExport = onExport)
        }
    }
}
