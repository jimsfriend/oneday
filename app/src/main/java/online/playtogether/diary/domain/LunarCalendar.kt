package online.playtogether.diary.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Self-contained Chinese lunar calendar + solar terms + holidays for calendar day labels.
 * Data table covers 1900-2099, generated from the widely used lunarInfo bit-encoding.
 * Kept in pure Kotlin (shared by Android + desktop) so no third-party dependency is needed.
 */
object LunarCalendar {

    data class Label(val text: String, val highlight: Boolean)

    private val baseDate = LocalDate.of(1900, 1, 31) // lunar 1900-01-01

    // Each year: low 4 bits = leap month (0 = none); bits 4..15 = month sizes (1 = 30 days);
    // bit 16 = leap month size (1 = 30 days).
    private val lunarInfo = intArrayOf(
        0x4bd8,0x4ae0,0xa570,0x54d5,0xd260,0xd950,0x16554,0x56a0,0x9ad0,0x55d2,
        0x4ae0,0xa5b6,0xa4d0,0xd250,0x1d255,0xb540,0xd6a0,0xada2,0x95b0,0x14977,
        0x4970,0xa4b0,0xb4b5,0x6a50,0x6d40,0x1ab54,0x2b60,0x9570,0x52f2,0x4970,
        0x6566,0xd4a0,0xea50,0x16a95,0x5ad0,0x2b60,0x186e3,0x92e0,0x1c8d7,0xc950,
        0xd4a0,0x1d8a6,0xb550,0x56a0,0x1a5b4,0x25d0,0x92d0,0xd2b2,0xa950,0xb557,
        0x6ca0,0xb550,0x15355,0x4da0,0xa5b0,0x14573,0x52b0,0xa9a8,0xe950,0x6aa0,
        0xaea6,0xab50,0x4b60,0xaae4,0xa570,0x5260,0xf263,0xd950,0x5b57,0x56a0,
        0x96d0,0x4dd5,0x4ad0,0xa4d0,0xd4d4,0xd250,0xd558,0xb540,0xb6a0,0x195a6,
        0x95b0,0x49b0,0xa974,0xa4b0,0xb27a,0x6a50,0x6d40,0xaf46,0xab60,0x9570,
        0x4af5,0x4970,0x64b0,0x74a3,0xea50,0x6b58,0x5ac0,0xab60,0x96d5,0x92e0,
        0xc960,0xd954,0xd4a0,0xda50,0x7552,0x56a0,0xabb7,0x25d0,0x92d0,0xcab5,
        0xa950,0xb4a0,0xbaa4,0xad50,0x55d9,0x4ba0,0xa5b0,0x15176,0x52b0,0xa930,
        0x7954,0x6aa0,0xad50,0x5b52,0x4b60,0xa6e6,0xa4e0,0xd260,0xea65,0xd530,
        0x5aa0,0x76a3,0x96d0,0x4afb,0x4ad0,0xa4d0,0x1d0b6,0xd250,0xd520,0xdd45,
        0xb5a0,0x56d0,0x55b2,0x49b0,0xa577,0xa4b0,0xaa50,0x1b255,0x6d20,0xada0,
        0x14b63,0x9370,0x49f8,0x4970,0x64b0,0x168a6,0xea50,0x6aa0,0x1a6c4,0xaae0,
        0x92e0,0xd2e3,0xc960,0xd557,0xd4a0,0xda50,0x5d55,0x56a0,0xa6d0,0x55d4,
        0x52d0,0xa9b8,0xa950,0xb4a0,0xb6a6,0xad50,0x55a0,0xaba4,0xa5b0,0x52b0,
        0xb273,0x6930,0x7337,0x6aa0,0xad50,0x14b55,0x4b60,0xa570,0x54e4,0xd160,
        0xe968,0xd520,0xdaa0,0x16aa6,0x56d0,0x4ae0,0xa9d4,0xa2d0,0xd150,0xf242,
    )

    private val monthNames = arrayOf(
        "", "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"
    )
    private val dayNames = arrayOf(
        "", "初一","初二","初三","初四","初五","初六","初七","初八","初九","初十",
        "十一","十二","十三","十四","十五","十六","十七","十八","十九","二十",
        "廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"
    )

    // Solar-term approximate day offsets (day within month) for 21st century; min(20xx).
    // Order: 小寒..冬至 (24). Used with the classic 1900-based mean solar-term formula.
    private val termNames = arrayOf(
        "小寒","大寒","立春","雨水","惊蛰","春分","清明","谷雨","立夏","小满","芒种","夏至",
        "小暑","大暑","立秋","处暑","白露","秋分","寒露","霜降","立冬","小雪","大雪","冬至"
    )
    private val termC21 = doubleArrayOf(
        5.4055,20.12,3.87,18.73,5.63,20.646,4.81,20.1,5.52,20.94,5.678,21.37,
        7.108,22.83,7.5,22.73,7.666,22.64,8.62,23.027,7.247,22.187,7.18,21.94
    )
    private val termC20 = doubleArrayOf(
        6.11,20.04,4.05,19.04,6.05,21.05,5.05,21.05,6.05,21.05,6.05,22.05,
        7.05,23.05,8.05,23.05,8.05,23.05,9.05,24.05,8.05,23.05,7.05,22.05
    )

    // Fixed (Gregorian) holidays: month/day -> short label.
    private val solarHolidays = mapOf(
        1 to mapOf(1 to "元旦"),
        2 to mapOf(14 to "情人节"),
        3 to mapOf(8 to "妇女节", 12 to "植树节"),
        4 to mapOf(1 to "愚人节"),
        5 to mapOf(1 to "劳动节", 4 to "青年节"),
        6 to mapOf(1 to "儿童节"),
        7 to mapOf(1 to "建党节"),
        8 to mapOf(1 to "建军节"),
        9 to mapOf(10 to "教师节"),
        10 to mapOf(1 to "国庆节", 31 to "万圣节"),
        12 to mapOf(24 to "平安夜", 25 to "圣诞节"),
    )
    // Lunar holidays: month/day (0 = last day of that month) -> label.
    private val lunarHolidays = mapOf(
        1 to mapOf(1 to "春节", 15 to "元宵"),
        2 to mapOf(2 to "龙抬头"),
        5 to mapOf(5 to "端午"),
        7 to mapOf(7 to "七夕", 15 to "中元"),
        8 to mapOf(15 to "中秋"),
        9 to mapOf(9 to "重阳"),
        12 to mapOf(8 to "腊八", 0 to "除夕"),
    )

    private fun leapMonth(year: Int): Int = lunarInfo[year - 1900] and 0xf
    private fun monthDays(year: Int, month: Int): Int =
        if (lunarInfo[year - 1900] and (0x10000 shr month) != 0) 30 else 29
    private fun leapDays(year: Int): Int =
        if (leapMonth(year) == 0) 0 else if (lunarInfo[year - 1900] and 0x10000 != 0) 30 else 29
    private fun yearDays(year: Int): Int {
        var sum = 348 // 29 * 12
        for (m in 1..12) if (monthDays(year, m) == 30) sum += 1
        return sum + leapDays(year)
    }

    private data class Lunar(val year: Int, val month: Int, val day: Int)

    private fun lunarOf(date: LocalDate): Lunar? {
        val offset = ChronoUnit.DAYS.between(baseDate, date).toInt()
        if (offset < 0) return null
        var days = offset
        var year = 1900
        while (year < 2100 && days >= yearDays(year)) {
            days -= yearDays(year)
            year++
        }
        if (year >= 2100) return null
        val leap = leapMonth(year)
        var m = 1
        // Months before the leap month, then the leap month, then the rest.
        while (m <= 12) {
            val md = monthDays(year, m)
            if (days < md) return Lunar(year, m, days + 1)
            days -= md
            if (m == leap) {
                val ld = leapDays(year)
                // Leap month shares the previous month number; mark by negative month.
                if (days < ld) return Lunar(year, -m, days + 1)
                days -= ld
            }
            m++
        }
        return null
    }

    /** Returns the short label shown under a calendar date, preferring holidays then terms then lunar day. */
    fun labelFor(date: LocalDate): Label {
        if (date.year !in 1900..2099) return Label("", false)
        solarHolidays[date.monthValue]?.get(date.dayOfMonth)?.let { return Label(it, true) }

        val lunar = lunarOf(date) ?: return Label("", false)
        val lm = kotlin.math.abs(lunar.month)
        lunarHolidays[lm]?.let { map ->
            map[lunar.day]?.let { return Label(it, true) }
            if (lunar.day == monthDays(lunar.year, lm) && lm == 12 && lunar.month > 0) {
                return Label("除夕", true)
            }
        }

        solarTermOn(date)?.let { return Label(it, false) }
        if (lunar.day == 1) return Label(monthNames[lm] + "月", false)
        return Label(dayNames[lunar.day], false)
    }

    /** Classic mean solar-term approximation; accurate to the day for 1900-2100 in practice. */
    private fun solarTermOn(date: LocalDate): String? {
        val y = date.year
        val c = if (y >= 2000) termC21 else termC20
        val yPart = (y % 100).toDouble()
        // Classic mean solar-term formula: the leap correction uses the same 2-digit year,
        // not years elapsed since 1900 (which would shift every term by decades).
        val leapCount = (yPart / 4).toInt().toDouble()
        for (i in c.indices) {
            val month = i / 2 + 1
            if (date.monthValue != month) continue
            val day = (yPart * 0.2422 + c[i] - leapCount).toInt()
            if (date.dayOfMonth == day) return termNames[i]
        }
        return null
    }
}
