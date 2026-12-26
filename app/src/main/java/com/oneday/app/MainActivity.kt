package com.oneday.app

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oneday.app.domain.buildExportReport
import com.oneday.app.export.PdfExporter
import com.oneday.app.ui.AppNav
import com.oneday.app.ui.AppRoot
import com.oneday.app.ui.export.PdfActions
import com.oneday.app.ui.export.PdfOutcome
import com.oneday.app.ui.theme.OneDayColors
import com.oneday.app.ui.theme.OneDayTheme
import com.oneday.app.ui.today.TodayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { RecordingForegroundService.start(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val repository = (application as OneDayApplication).repository
        RecordingForegroundService.start(this)
        requestNotificationPermissionIfNeeded()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TodayViewModel(repository) as T
        }
        setContent {
            OneDayTheme {
                val vm: TodayViewModel = viewModel(factory = factory)
                val nav = remember { AppNav() }
                val pendingCut by vm.pendingCut.collectAsState()
                val openEditor by vm.editor.collectAsState()
                val addDraft by vm.addDraft.collectAsState()
                val timeEditing by vm.timeEditMode.collectAsState()
                val mergeChoice by vm.mergeChoice.collectAsState()
                val deleteChoice by vm.deleteChoice.collectAsState()
                val exportSheetOpen by vm.exportSheetOpen.collectAsState()
                val exporting by vm.exporting.collectAsState()
                val preview by sharePreview.collectAsState()
                // Highest priority: while the share preview is up, Back only dismisses it.
                BackHandler(enabled = preview != null) {
                    sharePreview.value = null
                }
                // Back closes the merge data-source picker without leaving time-edit mode.
                BackHandler(enabled = mergeChoice != null) {
                    vm.cancelMergeChoice()
                }
                // Back closes the delete confirmation without leaving time-edit mode.
                BackHandler(enabled = deleteChoice) {
                    vm.cancelDeleteChoice()
                }
                // Hardware/system Back pops the app's own stack; at the Today root it exits.
                // While an edit/archive sheet or time-edit mode is open, Back only closes that.
                BackHandler(
                    enabled = preview == null && mergeChoice == null &&
                        !deleteChoice && !exportSheetOpen &&
                        nav.canPop && pendingCut == null && openEditor == null && addDraft == null &&
                        timeEditing == null,
                ) {
                    nav.pop()
                }
                // While an edit / add / archive sheet or time-edit mode is open, Back closes it only.
                BackHandler(
                    enabled = preview == null && mergeChoice == null &&
                        !deleteChoice && !exportSheetOpen &&
                        (pendingCut != null || openEditor != null || addDraft != null || timeEditing != null),
                ) {
                    vm.cancelCut()
                    vm.closeClipEditor()
                    vm.cancelAddClip()
                    vm.exitTimeEditMode()
                }
                // Back closes the home-screen export sheet (unless generation is in flight).
                BackHandler(enabled = exportSheetOpen && !exporting) {
                    vm.setExportSheetOpen(false)
                }
                Box(Modifier.fillMaxSize()) {
                    AppRoot(
                        vm,
                        nav = nav,
                        onExport = { shareToday(vm) },
                        onOpenCategoryManager = { CategoryManageActivity.start(this@MainActivity) },
                        appVersion = runCatching {
                            packageManager.getPackageInfo(packageName, 0).versionName
                        }.getOrNull().orEmpty().ifBlank { "0.1.0" },
                        pdfActions = PdfActions(
                            generate = { start, end, done -> exportPdf(vm, start, end, done) },
                            save = { pdf -> savePdf(pdf, vm) },
                            share = { pdf -> sharePdf(File(pdf.path), vm) },
                            open = { pdf -> openPdf(pdf, vm) },
                        ),
                    )
                    preview?.let { bitmap ->
                        ShareCaptureOverlay(
                            bitmap = bitmap,
                            onShare = { persistAndShare(bitmap, vm) },
                            onDismiss = { sharePreview.value = null },
                        )
                    }
                }
            }
        }
    }

    private val sharePreview = MutableStateFlow<Bitmap?>(null)

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * Snapshots the chosen range on a background thread, writes a PDF and renders its first
     * page, then hands the result back so the app can navigate to the result page.
     */
    private fun exportPdf(
        vm: TodayViewModel,
        start: LocalDate,
        end: LocalDate,
        done: (PdfOutcome?) -> Unit,
    ) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val zone = ZoneId.systemDefault()
                    val report = buildExportReport(vm.timeline.value, start, end, vm.now(), zone)
                    val file = PdfExporter.write(this@MainActivity, report)
                    PdfOutcome(
                        path = file.absolutePath,
                        rangeLabel = report.rangeLabel,
                        pageCount = pdfPageCount(file),
                        preview = renderPdfPreview(file),
                    )
                }
            }
            result.fold(
                onSuccess = { done(it) },
                onFailure = { error ->
                    vm.showMessage("PDF 生成失败：${error.message ?: "未知错误"}")
                    done(null)
                },
            )
        }
    }

    /** Counts PDF pages without keeping the renderer open. */
    private fun pdfPageCount(file: File): Int = try {
        val renderer = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
        val count = renderer.pageCount
        renderer.close()
        count.coerceAtLeast(1)
    } catch (t: Throwable) {
        1
    }

    /** Renders page 1 of the generated PDF into a bitmap for the result page preview. */
    private fun renderPdfPreview(file: File): ImageBitmap? = try {
        val renderer = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
        val page = renderer.openPage(0)
        val scale = 2f
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        page.close()
        renderer.close()
        bitmap.asImageBitmap()
    } catch (t: Throwable) {
        null
    }

    /** Copies the generated PDF into the public Downloads folder so it persists beyond cache. */
    private fun savePdf(pdf: PdfOutcome, vm: TodayViewModel) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val source = File(pdf.path)
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())
                    val name = "OneDay-日志-$stamp.pdf"
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OneDay")
                        }
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("无法创建下载文件")
                    contentResolver.openOutputStream(uri)?.use { out ->
                        source.inputStream().use { it.copyTo(out) }
                    } ?: error("无法写入下载文件")
                    name
                }
            }
            result.fold(
                onSuccess = { name -> vm.showMessage("已保存到下载目录：$name") },
                onFailure = { error -> vm.showMessage("保存失败：${error.message ?: "未知错误"}") },
            )
        }
    }

    /** Opens the generated PDF in any installed viewer via ACTION_VIEW. */
    private fun openPdf(pdf: PdfOutcome, vm: TodayViewModel) {
        val uri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", File(pdf.path))
        } catch (e: Exception) {
            vm.showMessage("打开失败：无法读取文件")
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            vm.showMessage("没有可用的 PDF 查看器")
        }
    }

    /** Grants a temporary content URI and launches ACTION_SEND for the generated file. */
    private fun sharePdf(file: File, vm: TodayViewModel) {
        val uri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } catch (e: Exception) {
            vm.showMessage("分享失败：无法读取文件")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "OneDay 日志")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "分享日志 PDF"))
        } catch (e: Exception) {
            vm.showMessage("没有可用的分享应用")
        }
    }

    /**
     * Captures the visible timeline as a clean PNG (docks and red playhead hidden), stamps it,
     * then shows a persistent preview. Saving + the share sheet only happen on explicit tap.
     */
    private fun shareToday(vm: TodayViewModel) {
        if (sharePreview.value != null) return
        val root = findViewById<View>(android.R.id.content) ?: return
        vm.setShareCapture(true)
        // Give Compose time to recompose and draw a frame without the docks/chip/playhead
        // before capturing the view into a bitmap.
        root.postDelayed({
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            root.draw(canvas)
            val dateLabel = vm.viewingDate.value?.toString()
                ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            drawStamp(canvas, bitmap.width, bitmap.height, dateLabel)
            vm.setShareCapture(false)
            sharePreview.value = bitmap
        }, 120L)
    }

    /** Saves the stamped capture to MediaStore and opens the system share sheet. */
    private fun persistAndShare(bitmap: Bitmap, vm: TodayViewModel) {
        val name = "OneDay-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/OneDay")
            }
        }
        val uri: Uri? = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            vm.showMessage("截图保存失败")
            return
        }
        contentResolver.openOutputStream(uri)?.use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(share, "分享这一天"))
    }

    /** Draws a tilted red circular seal with the OneDay brand and the viewed date. */
    private fun drawStamp(canvas: Canvas, width: Int, height: Int, dateLabel: String) {
        val density = resources.displayMetrics.density
        val radius = 46f * density
        val cx = width - radius - 22f * density
        val cy = height - radius - 22f * density
        val red = Color.rgb(0xFF, 0x4D, 0x6D)

        canvas.save()
        canvas.rotate(-12f, cx, cy)

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = red
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * density
            alpha = 205
        }
        canvas.drawCircle(cx, cy, radius, ring)
        canvas.drawCircle(cx, cy, radius - 6f * density, ring)

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = red
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            alpha = 215
        }
        text.textSize = 15f * density
        canvas.drawText("ONE DAY", cx, cy - 9f * density, text)
        text.textSize = 10.5f * density
        canvas.drawText(dateLabel, cx, cy + 10f * density, text)
        canvas.drawText("记录每一天", cx, cy + 25f * density, text)

        canvas.restore()
    }
}

/**
 * Camera-style share preview: a brief shutter flash, then the stamped capture pops up LARGE in
 * the centre of the screen and STAYS there. The bottom-left 取消 (and system Back) dismiss
 * without sharing; the bottom-right 分享 button is the only action that opens the system share sheet.
 */
@Composable
private fun ShareCaptureOverlay(
    bitmap: Bitmap,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var phase by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(90)
        phase = 1
    }

    val flashAlpha by animateFloatAsState(
        targetValue = if (phase == 0) 1f else 0f,
        animationSpec = tween(240),
        label = "shutterFlash",
    )
    val backdropAlpha by animateFloatAsState(
        targetValue = if (phase == 0) 0f else 0.66f,
        animationSpec = tween(240),
        label = "backdrop",
    )
    val cardScale by animateFloatAsState(
        targetValue = if (phase == 0) 0.78f else 1f,
        animationSpec = tween(300),
        label = "cardScale",
    )
    val cardAlpha by animateFloatAsState(
        targetValue = if (phase == 0) 0f else 1f,
        animationSpec = tween(260),
        label = "cardAlpha",
    )
    val controlsAlpha by animateFloatAsState(
        targetValue = if (phase == 0) 0f else 1f,
        animationSpec = tween(320),
        label = "controlsAlpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ComposeColor.Black.copy(alpha = backdropAlpha)),
    ) {
        // Large image centred in the space above the bottom action row,
        // so the button never covers the bottom of the picture.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 60.dp, bottom = 96.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxW = maxWidth * 0.96f
            val maxH = maxHeight * 0.94f
            val ratio = minOf(maxW.value / bitmap.width, maxH.value / bitmap.height)
            val w = (bitmap.width * ratio).dp
            val h = (bitmap.height * ratio).dp
            val shape = RoundedCornerShape(16.dp)
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "分享预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(w, h)
                    .graphicsLayer {
                        scaleX = cardScale
                        scaleY = cardScale
                        alpha = cardAlpha
                    }
                    .shadow(20.dp, shape)
                    .clip(shape),
            )
        }

        // Bottom actions: 取消 on the left dismisses, 分享 on the right opens the system share sheet.
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 26.dp, start = 24.dp, end = 24.dp)
                .fillMaxWidth()
                .graphicsLayer { alpha = controlsAlpha },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(ComposeColor.Black.copy(alpha = 0.34f))
                    .border(1.dp, ComposeColor.White.copy(alpha = 0.55f), RoundedCornerShape(26.dp))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消",
                    color = ComposeColor.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(OneDayColors.Primary)
                    .clickable(onClick = onShare),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = ComposeColor.White,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "分享",
                        color = ComposeColor.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }

        // Shutter flash sits on top and fades out first.
        Box(
            Modifier
                .fillMaxSize()
                .background(ComposeColor.White.copy(alpha = flashAlpha)),
        )
    }
}
