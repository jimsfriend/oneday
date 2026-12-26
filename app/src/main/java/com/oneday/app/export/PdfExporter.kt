package com.oneday.app.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.oneday.app.domain.ExportReport
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes an [ExportReport] as a paginated A4 PDF using the platform's PdfDocument API, so no
 * third-party dependency is needed. Text is drawn with the system typeface, which Android
 * extends with its CJK fallback font for Chinese notes and category names.
 */
object PdfExporter {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 42
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN

    private val Ink = Color.rgb(0x24, 0x11, 0x30)
    private val InkSoft = Color.rgb(0x43, 0x33, 0x5A)
    private val Muted = Color.rgb(0x6B, 0x5A, 0x86)
    private val Red = Color.rgb(0xFF, 0x2D, 0x55)
    private val Hairline = Color.rgb(0xE8, 0xDF, 0xF2)

    private fun textPaint(size: Float, color: Int, bold: Boolean = false): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private val titlePaint = textPaint(23f, Ink, bold = true)
    private val subtitlePaint = textPaint(11f, Muted)
    private val smallPaint = textPaint(9.5f, Muted)
    private val dayPaint = textPaint(15f, Ink, bold = true)
    private val timePaint = textPaint(12f, InkSoft, bold = true)
    private val durationPaint = textPaint(10f, Muted)
    private val categoryPaint = textPaint(10.5f, InkSoft)
    private val notePaint = textPaint(11f, InkSoft)
    private val undefinedPaint = textPaint(10.5f, Muted)
    private val footerPaint = textPaint(9f, Muted)

    /** Writes the report into the app cache and returns the generated file. */
    fun write(context: Context, report: ExportReport): File {
        val document = PdfDocument()
        var pageNumber = 1
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun startPage() {
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            page = document.startPage(info)
            canvas = page!!.canvas
            y = MARGIN.toFloat()
            drawFooter(canvas!!, pageNumber)
        }

        fun ensure(space: Float) {
            if (y + space <= PAGE_HEIGHT - MARGIN - 18f) return
            document.finishPage(page!!)
            pageNumber++
            startPage()
        }

        startPage()

        // Cover block -----------------------------------------------------------------
        ensure(96f)
        canvas!!.drawText("OneDay 日志", MARGIN.toFloat(), y + 18f, titlePaint)
        y += 42f
        canvas!!.drawText(report.rangeLabel, MARGIN.toFloat(), y, subtitlePaint)
        y += 18f
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
        canvas!!.drawText(
            "共 ${report.days.size} 天 · ${report.entryCount} 条记录 · 生成于 $stamp",
            MARGIN.toFloat(),
            y,
            smallPaint,
        )
        y += 14f
        canvas!!.drawLine(
            MARGIN.toFloat(), y, (PAGE_WIDTH - MARGIN).toFloat(), y,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Hairline; strokeWidth = 1f },
        )
        y += 26f

        if (report.days.isEmpty()) {
            ensure(40f)
            canvas!!.drawText("这段时间没有记录", MARGIN.toFloat(), y, subtitlePaint)
            y += 24f
        }

        for (day in report.days) {
            ensure(52f)
            // Red accent bar + day header.
            canvas!!.drawRect(
                MARGIN.toFloat(), y - 12f, (MARGIN + 4).toFloat(), y + 6f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Red },
            )
            canvas!!.drawText(day.label, (MARGIN + 14).toFloat(), y, dayPaint)
            y += 24f

            for (entry in day.entries) {
                ensure(38f)
                canvas!!.drawText(entry.timeRange, (MARGIN + 6).toFloat(), y, timePaint)
                val durationWidth = durationPaint.measureText(entry.duration)
                canvas!!.drawText(
                    entry.duration,
                    (PAGE_WIDTH - MARGIN).toFloat() - durationWidth,
                    y,
                    durationPaint,
                )
                y += 17f

                if (entry.categories.isNotEmpty()) {
                    ensure(18f)
                    var x = (MARGIN + 10).toFloat()
                    for (category in entry.categories) {
                        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = category.colorArgb.toInt()
                        }
                        canvas!!.drawCircle(x + 3f, y - 4f, 3.6f, dot)
                        x += 11f
                        canvas!!.drawText(category.name, x, y, categoryPaint)
                        x += categoryPaint.measureText(category.name) + 14f
                        if (x > PAGE_WIDTH - MARGIN - 70f) break
                    }
                    y += 17f
                } else if (entry.undefined) {
                    ensure(18f)
                    canvas!!.drawText("未记录", (MARGIN + 10).toFloat(), y, undefinedPaint)
                    y += 17f
                }

                if (entry.note.isNotEmpty()) {
                    for (line in wrapText(entry.note, notePaint, CONTENT_WIDTH - 10f)) {
                        ensure(15f)
                        canvas!!.drawText(line, (MARGIN + 10).toFloat(), y, notePaint)
                        y += 15f
                    }
                }
                y += 7f
            }
            y += 12f
        }

        document.finishPage(page!!)
        val file = File(context.cacheDir, "oneday-report-${System.currentTimeMillis()}.pdf")
        FileOutputStream(file).use { document.writeTo(it) }
        document.close()
        return file
    }

    private fun drawFooter(canvas: Canvas, pageNumber: Int) {
        canvas.drawText("OneDay · 记录每一天", MARGIN.toFloat(), (PAGE_HEIGHT - 22).toFloat(), footerPaint)
        val label = "第 $pageNumber 页"
        canvas.drawText(
            label,
            (PAGE_WIDTH - MARGIN).toFloat() - footerPaint.measureText(label),
            (PAGE_HEIGHT - 22).toFloat(),
            footerPaint,
        )
    }

    /** Wraps by measured width, breaking between characters so Chinese text never overflows. */
    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val lines = ArrayList<String>()
        var current = StringBuilder()
        for (ch in text) {
            if (ch == '\n') {
                lines.add(current.toString())
                current.clear()
                continue
            }
            val candidate = current.toString() + ch
            if (paint.measureText(candidate) > maxWidth && current.isNotEmpty()) {
                lines.add(current.toString())
                current.clear()
                current.append(ch)
            } else {
                current.append(ch)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }
}
