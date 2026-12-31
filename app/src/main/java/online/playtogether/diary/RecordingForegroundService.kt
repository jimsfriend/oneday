package online.playtogether.diary

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.toArgb
import online.playtogether.diary.ui.theme.OneDayColors
import online.playtogether.diary.domain.TimelineData
import online.playtogether.diary.domain.isPendingEdit
import online.playtogether.diary.domain.isPendingPlaceholder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hosts the persistent music-player-style notification. The notification never owns the
 * recording: it only reflects the live tail in Room, and tapping the right-side button seals
 * that tail and starts a new live clip tagged "待补充" so the user can fill in the category later.
 */
class RecordingForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repository get() = (application as OneDayApplication).repository
    private val manager get() = getSystemService(NotificationManager::class.java)
    private var lastStripKey: String? = null
    private var lastStripBitmap: android.graphics.Bitmap? = null
    @Volatile
    private var flashUntil = 0L

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification("进行中", OneDayColors.LiveDot.toArgb()),
        )
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                runCatching { refreshNotification() }
                delay(1_000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RESTART) {
            scope.launch(Dispatchers.IO) {
                flashUntil = System.currentTimeMillis() + FLASH_MS
                runCatching { vibrateTick() }
                runCatching { repository.restartTimer(System.currentTimeMillis()) }
                runCatching { refreshNotification() }
                delay(FLASH_MS + 80L)
                runCatching { refreshNotification() }
            }
        } else if (intent?.action == ACTION_START) {
            scope.launch(Dispatchers.IO) {
                runCatching { refreshNotification() }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        lastStripBitmap = null
        lastStripKey = null
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "正在记录",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "常驻显示当前记录与时长，点击右侧按钮完成当前记录"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private suspend fun refreshNotification() {
        val data = repository.timeline.first()
        val live = data.segments.firstOrNull { it.isLive } ?: return
        val elapsed = max(0L, System.currentTimeMillis() - live.startMillis)
        // Keep the wording and colour identical to the home timeline's live chip.
        val title = "进行中  ·  ${formatStopwatch(elapsed)}"
        val flash = System.currentTimeMillis() < flashUntil
        manager.notify(NOTIFICATION_ID, buildNotification(title, OneDayColors.LiveDot.toArgb(), data, flash))
    }

    private fun buildNotification(
        title: String,
        colorArgb: Int,
        data: TimelineData? = null,
        flash: Boolean = false,
    ): android.app.Notification {
        val tap = tapPendingIntent()
        val openApp = contentPendingIntent()
        val density = resources.displayMetrics.density
        val stripWidth = (resources.displayMetrics.widthPixels - (20f * density).toInt()).coerceAtLeast(120)
        val stripHeight = (26f * density).roundToInt().coerceAtLeast(20)
        val chips = data?.let { stripChips(it, System.currentTimeMillis()) }.orEmpty()
        val stripBitmap = if (chips.isEmpty()) {
            blankStripBitmap(stripWidth, stripHeight)
        } else {
            val key = "$stripWidth x $stripHeight | " +
                chips.joinToString(";") {
                    "${it.start / 60_000L},${it.end / 60_000L},${it.colorArgb},${it.isLive},${it.pendingEdit}"
                }
            if (key != lastStripKey || lastStripBitmap == null) {
                lastStripKey = key
                lastStripBitmap = buildStripBitmap(chips, stripWidth, stripHeight)
            }
            lastStripBitmap!!
        }
        val subText = if (flash) "已重新开始计时" else ""
        val doneColor = 0xFF7B2FF7.toInt()
        val views = android.widget.RemoteViews(packageName, R.layout.notification_recording).apply {
            setImageViewBitmap(R.id.notify_strip, stripBitmap)
            setInt(R.id.notify_dot, "setColorFilter", colorArgb)
            setTextViewText(R.id.notify_title, title)
            setViewVisibility(R.id.notify_sub, if (flash) android.view.View.VISIBLE else android.view.View.GONE)
            setTextViewText(R.id.notify_sub, subText)
            // After tapping 完成, show a bordered "已完成" state for a few seconds, then revert.
            setViewVisibility(R.id.notify_action_bg, if (flash) android.view.View.GONE else android.view.View.VISIBLE)
            setViewVisibility(R.id.notify_action_bg_done, if (flash) android.view.View.VISIBLE else android.view.View.GONE)
            setImageViewResource(
                R.id.notify_action,
                if (flash) R.drawable.ic_notify_done_outline else R.drawable.ic_notify_done,
            )
            setTextViewText(R.id.notify_action_label, if (flash) "已完成" else "完成")
            setTextColor(R.id.notify_action_label, if (flash) doneColor else 0xFFFFFFFF.toInt())
            setOnClickPendingIntent(R.id.notify_action_area, tap)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(subText)
            .setContentIntent(openApp)
            .setCustomContentView(views)
            .setCustomBigContentView(views)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    /** Mirrors the home timeline's real segments across today's 24 hours, rotated sideways. */
    private fun stripChips(data: TimelineData, nowMillis: Long): List<StripChip> {
        val zone = ZoneId.systemDefault()
        val dayStart = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = dayStart + DAY_MS
        val eventsById = data.events.associateBy { it.id }
        val chips = ArrayList<StripChip>()
        var cursor = dayStart
        for (segment in data.segments.sortedBy { it.startMillis }) {
            val s = segment.startMillis.coerceIn(dayStart, dayEnd)
            val e = segment.endOr(nowMillis).coerceIn(dayStart, dayEnd)
            if (e <= s) continue
            if (s > cursor) {
                // Future untouched time stays blank; only past unrecorded gaps get a 待编辑 chip.
                val gapEnd = min(s, nowMillis.coerceIn(dayStart, dayEnd))
                if (gapEnd > cursor) chips.add(StripChip(cursor, gapEnd, PENDING_FILL.toInt(), false, pendingEdit = true))
            }
            val isPending = !segment.isLive && (
                segment.isPendingPlaceholder() || segment.isPendingEdit() ||
                    (segment.eventId == null && segment.note.isBlank())
                )
            val color = when {
                segment.isLive -> LIVE_FILL.toInt()
                isPending -> PENDING_FILL.toInt()
                else -> segment.displayEvent(eventsById)?.colorArgb?.toInt()
                    ?: UNRECORDED_COLOR.toInt()
            }
            chips.add(StripChip(s, e, color, segment.isLive, pendingEdit = isPending))
            cursor = max(cursor, e)
        }
        return chips
    }

    /** Draws one round-cornered chip per real segment, with the home chip's separator gap. */
    private fun buildStripBitmap(chips: List<StripChip>, width: Int, height: Int): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val density = resources.displayMetrics.density
        val gap = 0.8f * density
        val maxRadius = min(4f * density, height / 2f)
        val minLiveWidth = 14f * density
        val dayStart = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val liveOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            color = LIVE_BORDER or 0xE6000000.toInt()
            pathEffect = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f)
        }
        val pendingOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
            color = PENDING_BORDER.toInt()
            pathEffect = DashPathEffect(floatArrayOf(5f * density, 4f * density), 0f)
        }
        // Paint the live chip last so its minimum display width can extend over the gap
        // without being covered by the following unrecorded block.
        for (chip in chips.sortedBy { it.isLive }) {
            val left = ((chip.start - dayStart).toFloat() / DAY_MS * width) + gap
            var right = ((chip.end - dayStart).toFloat() / DAY_MS * width) - gap
            if (chip.isLive) {
                right = max(right, left + minLiveWidth).coerceAtMost(width - gap)
            }
            val chipWidth = right - left
            if (chipWidth <= 0.5f) continue
            val radius = min(maxRadius, chipWidth / 2f)
            val rect = RectF(left, 0f, right, height.toFloat())
            canvas.drawRoundRect(
                rect,
                radius,
                radius,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chip.colorArgb },
            )
            if (chip.isLive && chipWidth >= 6f * density) {
                val inset = 1.1f * density
                canvas.drawRoundRect(
                    RectF(left + inset, inset, right - inset, height - inset),
                    max(0f, radius - inset),
                    max(0f, radius - inset),
                    liveOutline,
                )
            }
            if (chip.pendingEdit && chipWidth >= 4f * density) {
                val inset = 1.0f * density
                canvas.drawRoundRect(
                    RectF(left + inset, inset, right - inset, height - inset),
                    max(0f, radius - inset),
                    max(0f, radius - inset),
                    pendingOutline,
                )
            }
        }
        return bitmap
    }

    private fun blankStripBitmap(width: Int, height: Int): android.graphics.Bitmap =
        android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)

    private fun vibrateTick() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(20L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(20L)
        }
    }

    private fun tapPendingIntent(): PendingIntent {
        val intent = Intent(this, RecordingForegroundService::class.java).setAction(ACTION_RESTART)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, 1, intent, flags)
    }

    /** Tapping anywhere on the notification body (outside the restart button) opens the app. */
    private fun contentPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(this, 2, intent, flags)
    }

    private data class StripChip(
        val start: Long,
        val end: Long,
        val colorArgb: Int,
        val isLive: Boolean,
        val pendingEdit: Boolean = false,
    )

    companion object {
        const val CHANNEL_ID = "oneday_live"
        const val NOTIFICATION_ID = 20261224
        const val ACTION_START = "online.playtogether.diary.action.START_RECORDING_NOTIFICATION"
        const val ACTION_RESTART = "online.playtogether.diary.action.RESTART_TIMER"
        private const val DAY_MS = 24L * 60L * 60L * 1_000L
        private const val FLASH_MS = 2_500L
        // Single source of truth: the same theme colours the home timeline draws with.
        private val UNRECORDED_COLOR = OneDayColors.UndefinedFill.toArgb()
        private val PENDING_FILL = OneDayColors.UndefinedFill.toArgb()
        private val PENDING_BORDER = OneDayColors.UndefinedBorder.toArgb()
        private val LIVE_FILL = OneDayColors.LiveFill.toArgb()
        private val LIVE_BORDER = OneDayColors.LiveBorder.toArgb()

        fun start(context: Context) {
            val intent = Intent(context, RecordingForegroundService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}

private fun formatStopwatch(durationMillis: Long): String {
    val total = durationMillis / 1000L
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val seconds = total % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
