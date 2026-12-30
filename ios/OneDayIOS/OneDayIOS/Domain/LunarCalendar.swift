import Foundation

/// Self-contained Chinese lunar calendar + solar terms + holidays (1900-2099), no dependency.
enum LunarCalendar {
    struct Label {
        let text: String
        let highlight: Bool
    }

    private static let lunarInfo: [Int] = [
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
    ]

    private static let monthNames = ["", "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"]
    private static let dayNames = [
        "", "初一","初二","初三","初四","初五","初六","初七","初八","初九","初十",
        "十一","十二","十三","十四","十五","十六","十七","十八","十九","二十",
        "廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"
    ]
    private static let termNames = [
        "小寒","大寒","立春","雨水","惊蛰","春分","清明","谷雨","立夏","小满","芒种","夏至",
        "小暑","大暑","立秋","处暑","白露","秋分","寒露","霜降","立冬","小雪","大雪","冬至"
    ]
    private static let termC21: [Double] = [
        5.4055,20.12,3.87,18.73,5.63,20.646,4.81,20.1,5.52,20.94,5.678,21.37,
        7.108,22.83,7.5,22.73,7.666,22.64,8.62,23.027,7.247,22.187,7.18,21.94
    ]
    private static let termC20: [Double] = [
        6.11,20.04,4.05,19.04,6.05,21.05,5.05,21.05,6.05,21.05,6.05,22.05,
        7.05,23.05,8.05,23.05,8.05,23.05,9.05,24.05,8.05,23.05,7.05,22.05
    ]

    private static let solarHolidays: [Int: [Int: String]] = [
        1: [1: "元旦"], 2: [14: "情人节"], 3: [8: "妇女节", 12: "植树节"],
        4: [1: "愚人节"], 5: [1: "劳动节", 4: "青年节"], 6: [1: "儿童节"],
        7: [1: "建党节"], 8: [1: "建军节"], 9: [10: "教师节"],
        10: [1: "国庆节", 31: "万圣节"], 12: [24: "平安夜", 25: "圣诞节"],
    ]
    private static let lunarHolidays: [Int: [Int: String]] = [
        1: [1: "春节", 15: "元宵"], 2: [2: "龙抬头"], 5: [5: "端午"],
        7: [7: "七夕", 15: "中元"], 8: [15: "中秋"], 9: [9: "重阳"],
        12: [8: "腊八", 0: "除夕"],
    ]

    private static func leapMonth(_ year: Int) -> Int { lunarInfo[year - 1900] & 0xf }
    private static func monthDays(_ year: Int, _ month: Int) -> Int {
        (lunarInfo[year - 1900] & (0x10000 >> month)) != 0 ? 30 : 29
    }
    private static func leapDays(_ year: Int) -> Int {
        leapMonth(year) == 0 ? 0 : ((lunarInfo[year - 1900] & 0x10000) != 0 ? 30 : 29)
    }
    private static func yearDays(_ year: Int) -> Int {
        var sum = 348
        for m in 1...12 where monthDays(year, m) == 30 { sum += 1 }
        return sum + leapDays(year)
    }

    private struct Lunar { let year: Int; let month: Int; let day: Int }

    private static func lunarOf(_ date: ODDate) -> Lunar? {
        let utc = TimeZone(secondsFromGMT: 0)!
        let base = ODDate(year: 1900, month: 1, day: 31)
        var days = daysBetween(base, date)
        if days < 0 { return nil }
        var year = 1900
        while year < 2100 && days >= yearDays(year) {
            days -= yearDays(year)
            year += 1
        }
        if year >= 2100 { return nil }
        let leap = leapMonth(year)
        var m = 1
        while m <= 12 {
            let md = monthDays(year, m)
            if days < md { return Lunar(year: year, month: m, day: days + 1) }
            days -= md
            if m == leap {
                let ld = leapDays(year)
                if days < ld { return Lunar(year: year, month: -m, day: days + 1) }
                days -= ld
            }
            m += 1
        }
        return nil
    }

    static func labelFor(_ date: ODDate) -> Label {
        if !(1900...2099).contains(date.year) { return Label(text: "", highlight: false) }
        if let h = solarHolidays[date.month]?[date.day] { return Label(text: h, highlight: true) }
        guard let lunar = lunarOf(date) else { return Label(text: "", highlight: false) }
        let lm = abs(lunar.month)
        if let map = lunarHolidays[lm], let h = map[lunar.day] {
            return Label(text: h, highlight: true)
        }
        if lunar.day == monthDays(lunar.year, lm) && lm == 12 && lunar.month > 0 {
            return Label(text: "除夕", highlight: true)
        }
        if let term = solarTermOn(date) { return Label(text: term, highlight: false) }
        if lunar.day == 1 { return Label(text: monthNames[lm] + "月", highlight: false) }
        return Label(text: dayNames[lunar.day.clamped(0, 30)], highlight: false)
    }

    private static func solarTermOn(_ date: ODDate) -> String? {
        let y = date.year
        let c = y >= 2000 ? termC21 : termC20
        let yPart = Double(y % 100)
        let leapCount = Double(Int(yPart / 4))
        for i in 0..<c.count {
            let month = i / 2 + 1
            if date.month != month { continue }
            let day = Int(yPart * 0.2422 + c[i] - leapCount)
            if date.day == day { return termNames[i] }
        }
        return nil
    }
}
