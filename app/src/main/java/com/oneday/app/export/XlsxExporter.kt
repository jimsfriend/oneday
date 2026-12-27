package com.oneday.app.export

import android.content.Context
import com.oneday.app.domain.ExportReport
import com.oneday.app.domain.ExportRow
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes an [ExportReport] as a real .xlsx spreadsheet using only the JDK's zip/XML APIs, so no
 * third-party dependency is needed. One worksheet, one row per recorded interval, with a frozen
 * styled header, auto-filter, column widths and a light tint of the category colour on the 分类
 * column.
 */
object XlsxExporter {
    private val HEADER = listOf("日期", "开始", "结束", "时长", "分类", "说明")
    private val COL_WIDTHS = listOf(15, 9, 9, 12, 22, 52)
    private const val HEADER_FILL = "7B2FF7"
    private const val ZEBRA_FILL = "F8F5FC"
    private const val BORDER_COLOR = "E8DFF2"
    private const val INK = "241130"
    private const val MUTED = "6B5A86"

    fun rows(report: ExportReport): List<ExportRow> {
        val result = ArrayList<ExportRow>()
        for (day in report.days) {
            for (entry in day.entries) {
                val bounds = entry.timeRange.split(" – ", limit = 2)
                val start = bounds.getOrNull(0).orEmpty()
                val end = bounds.getOrNull(1).orEmpty()
                val categories = if (entry.undefined) "未记录" else entry.categories.joinToString("、") { it.name }
                val color = entry.categories.firstOrNull()?.colorArgb?.toInt()
                result.add(
                    ExportRow(
                        cells = listOf(day.date.toString(), start, end, entry.duration, categories, entry.note),
                        colorArgb = if (entry.undefined) null else color,
                        muted = entry.undefined,
                    ),
                )
            }
        }
        return result
    }

    /** Writes the report into the app cache and returns the generated .xlsx file. */
    fun write(context: Context, report: ExportReport): File {
        val rows = rows(report)
        val colors = LinkedHashSet<Int>().apply {
            rows.forEach { it.colorArgb?.let(::add) }
        }
        val colorList = colors.toList()
        // Style indices: 0 header, 1 body, 2 zebra, 3 muted (未记录), 4+ tinted category cells.
        fun styleIndex(rowIndex: Int, row: ExportRow): Int = when {
            row.muted -> 3
            row.colorArgb != null -> 4 + colorList.indexOf(row.colorArgb)
            rowIndex % 2 == 1 -> 2
            else -> 1
        }

        val file = File(context.cacheDir, "oneday-report-${System.currentTimeMillis()}.xlsx")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.put("xl/styles.xml", stylesXml(colorList))
            zip.put("xl/worksheets/sheet1.xml", sheetXml(rows, ::styleIndex))
            zip.put("xl/workbook.xml", WORKBOOK_XML)
            zip.put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
            zip.put("_rels/.rels", ROOT_RELS_XML)
            zip.put("[Content_Types].xml", CONTENT_TYPES_XML)
        }
        return file
    }

    private fun ZipOutputStream.put(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun stylesXml(colors: List<Int>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("""<fonts count="4">""")
        append("""<font><sz val="11"/><color rgb="FF$INK"/><name val="等线"/></font>""")
        append("""<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="等线"/></font>""")
        append("""<font><sz val="11"/><color rgb="FF$MUTED"/><name val="等线"/></font>""")
        append("""<font><b/><sz val="11"/><color rgb="FF$INK"/><name val="等线"/></font>""")
        append("</fonts>")
        append("""<fills count="${3 + colors.size}">""")
        append("""<fill><patternFill patternType="none"/></fill>""")
        append("""<fill><patternFill patternType="gray125"/></fill>""")
        append("""<fill><patternFill patternType="solid"><fgColor rgb="FF$HEADER_FILL"/><bgColor indexed="64"/></patternFill></fill>""")
        append("""<fill><patternFill patternType="solid"><fgColor rgb="FF$ZEBRA_FILL"/><bgColor indexed="64"/></patternFill></fill>""")
        for (argb in colors) {
            val tint = tint(argb, 0.20f)
            append("""<fill><patternFill patternType="solid"><fgColor rgb="FF$tint"/><bgColor indexed="64"/></patternFill></fill>""")
        }
        append("</fills>")
        append("""<borders count="1"><border><left style="thin"><color rgb="FF$BORDER_COLOR"/></left>""")
        append("""<right style="thin"><color rgb="FF$BORDER_COLOR"/></right>""")
        append("""<top style="thin"><color rgb="FF$BORDER_COLOR"/></top>""")
        append("""<bottom style="thin"><color rgb="FF$BORDER_COLOR"/></bottom>""")
        append("""<diagonal/></border></borders>""")
        append("""<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""")
        append("""<cellXfs count="${4 + colors.size}">""")
        // 0: header
        append("""<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>""")
        // 1: body
        append("""<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>""")
        // 2: zebra
        append("""<xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>""")
        // 3: muted (未记录)
        append("""<xf numFmtId="0" fontId="2" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>""")
        colors.indices.forEach { i ->
            append("""<xf numFmtId="0" fontId="3" fillId="${4 + i}" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>""")
        }
        append("</cellXfs>")
        append("""<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""")
        append("</styleSheet>")
    }

    private fun sheetXml(
        rows: List<ExportRow>,
        styleIndex: (rowIndex: Int, row: ExportRow) -> Int,
    ): String = buildString {
        val lastRow = rows.size + 1
        val lastCol = 'A' + HEADER.size - 1
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("""<dimension ref="A1:$lastCol$lastRow"/>""")
        append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        append("""<sheetFormatPr defaultRowHeight="21"/>""")
        append("<cols>")
        COL_WIDTHS.forEachIndexed { index, width ->
            append("""<col min="${index + 1}" max="${index + 1}" width="$width" customWidth="1"/>""")
        }
        append("</cols><sheetData>")
        append("<row r=\"1\" ht=\"26\" customHeight=\"1\">")
        HEADER.forEachIndexed { c, text ->
            val col = 'A' + c
            append("""<c r="${col}1" s="0" t="inlineStr"><is><t>$text</t></is></c>""")
        }
        append("</row>")
        rows.forEachIndexed { i, row ->
            val r = i + 2
            val style = styleIndex(i, row)
            append("<row r=\"$r\">")
            row.cells.forEachIndexed { c, text ->
                if (text.isEmpty()) return@forEachIndexed
                val col = 'A' + c
                val cellStyle = if (c == 4 && style >= 4) style else if (style == 3 && c == 4) 3 else if (style == 2) 2 else 1
                append("""<c r="$col$r" s="$cellStyle" t="inlineStr"><is><t xml:space="preserve">${escape(text)}</t></is></c>""")
            }
            append("</row>")
        }
        append("</sheetData>")
        if (rows.isNotEmpty()) append("""<autoFilter ref="A1:$lastCol$lastRow"/>""")
        append("</worksheet>")
    }

    /** Blends an ARGB colour towards white so tinted cells keep dark text legible. */
    private fun tint(argb: Int, ratio: Float): String {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        fun mix(v: Int) = (v + (255 - v) * (1f - ratio)).toInt().coerceIn(0, 255)
        return "%02X%02X%02X".format(mix(r), mix(g), mix(b))
    }

    private fun escape(text: String): String = buildString {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '\n', '\r', '\t' -> append(ch)
                else -> if (ch.code >= 0x20 && !(ch.code in 0xD800..0xDFFF)) append(ch)
            }
        }
    }

    private const val WORKBOOK_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
        """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
        """<sheets><sheet name="OneDay 日志" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val WORKBOOK_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
        """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""" +
        """</Relationships>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
        """</Relationships>"""

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
        """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
        """<Default Extension="xml" ContentType="application/xml"/>""" +
        """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
        """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
        """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
        """</Types>"""
}
