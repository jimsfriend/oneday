import Foundation

private struct MockBlock {
    let startMinute: Int
    let endMinute: Int
    let eventId: String
    let note: String
}

private let MOCK_DAY: [MockBlock] = [
    MockBlock(startMinute: -46, endMinute: 426, eventId: "sleep", note: "睡到自然醒，补了会儿觉"),
    MockBlock(startMinute: 426, endMinute: 466, eventId: "exercise", note: "晨跑 5 公里，回来拉伸"),
    MockBlock(startMinute: 466, endMinute: 496, eventId: "eat", note: "燕麦拿铁、鸡蛋和香蕉"),
    MockBlock(startMinute: 496, endMinute: 580, eventId: "study", note: "读《深度工作》两章，做了笔记"),
    MockBlock(startMinute: 580, endMinute: 730, eventId: "work", note: "梳理 OneDay 时间轴交互稿"),
    MockBlock(startMinute: 730, endMinute: 770, eventId: "eat", note: "番茄牛腩饭，加了一颗溏心蛋"),
    MockBlock(startMinute: 770, endMinute: 810, eventId: "sleep", note: "午休 20 分钟"),
    MockBlock(startMinute: 810, endMinute: 990, eventId: "work", note: "需求评审会，顺手改了两处流程"),
    MockBlock(startMinute: 990, endMinute: 1020, eventId: "entertainment", note: "下楼买冰美式，晒了会儿太阳"),
    MockBlock(startMinute: 1020, endMinute: 1110, eventId: "work", note: "专注写代码：自定义时间轴画布"),
    MockBlock(startMinute: 1110, endMinute: 1150, eventId: "exercise", note: "健身房力量训练"),
    MockBlock(startMinute: 1150, endMinute: 1185, eventId: "eat", note: "鸡胸肉沙拉"),
    MockBlock(startMinute: 1185, endMinute: 1300, eventId: "entertainment", note: "看了一集纪录片"),
    MockBlock(startMinute: 1300, endMinute: 1360, eventId: "study", note: "整理 SwiftUI 笔记"),
    MockBlock(startMinute: 1360, endMinute: 1380, eventId: "chores", note: "泡脚、听播客"),
    MockBlock(startMinute: 1380, endMinute: 1440, eventId: "work", note: "复盘今天，列明天的三件要事"),
]

private let MOCK_SATURDAY: [MockBlock] = [
    MockBlock(startMinute: 0, endMinute: 480, eventId: "sleep", note: "周末补觉"),
    MockBlock(startMinute: 480, endMinute: 510, eventId: "eat", note: "豆浆油条"),
    MockBlock(startMinute: 510, endMinute: 560, eventId: "chores", note: "大扫除、洗床单"),
    MockBlock(startMinute: 560, endMinute: 610, eventId: "commute", note: "坐地铁去图书馆"),
    MockBlock(startMinute: 610, endMinute: 720, eventId: "study", note: "读完一本短篇集"),
    MockBlock(startMinute: 720, endMinute: 760, eventId: "eat", note: "牛肉面"),
    MockBlock(startMinute: 760, endMinute: 900, eventId: "entertainment", note: "看了一场电影"),
    MockBlock(startMinute: 900, endMinute: 960, eventId: "exercise", note: "游泳 1 公里"),
    MockBlock(startMinute: 960, endMinute: 1010, eventId: "commute", note: "骑车回家"),
    MockBlock(startMinute: 1010, endMinute: 1050, eventId: "eat", note: "清炒时蔬配米饭"),
    MockBlock(startMinute: 1050, endMinute: 1140, eventId: "entertainment", note: "和室友打了两局桌游"),
    MockBlock(startMinute: 1140, endMinute: 1200, eventId: "work", note: "整理下周待办"),
    MockBlock(startMinute: 1200, endMinute: 1260, eventId: "study", note: "背 50 个单词"),
    MockBlock(startMinute: 1260, endMinute: 1320, eventId: "entertainment", note: "刷了会儿纪录片"),
    MockBlock(startMinute: 1320, endMinute: 1440, eventId: "sleep", note: "关灯睡觉"),
]

private let MOCK_SUNDAY: [MockBlock] = [
    MockBlock(startMinute: 0, endMinute: 430, eventId: "sleep", note: "睡到九点"),
    MockBlock(startMinute: 430, endMinute: 470, eventId: "chores", note: "洗衣服、晒被子"),
    MockBlock(startMinute: 470, endMinute: 520, eventId: "eat", note: "周末早午餐"),
    MockBlock(startMinute: 520, endMinute: 600, eventId: "commute", note: "逛菜市场"),
    MockBlock(startMinute: 600, endMinute: 660, eventId: "chores", note: "准备一周的备菜"),
    MockBlock(startMinute: 660, endMinute: 720, eventId: "eat", note: "家里做的番茄炒蛋"),
    MockBlock(startMinute: 720, endMinute: 840, eventId: "entertainment", note: "追了两集剧"),
    MockBlock(startMinute: 840, endMinute: 900, eventId: "exercise", note: "公园慢跑"),
    MockBlock(startMinute: 900, endMinute: 960, eventId: "study", note: "规划下个学期"),
    MockBlock(startMinute: 960, endMinute: 1010, eventId: "eat", note: "沙拉和杂粮饭"),
    MockBlock(startMinute: 1010, endMinute: 1120, eventId: "work", note: "提前处理一下周报"),
    MockBlock(startMinute: 1120, endMinute: 1180, eventId: "chores", note: "收拾桌面"),
    MockBlock(startMinute: 1180, endMinute: 1260, eventId: "entertainment", note: "听播客、泡脚"),
    MockBlock(startMinute: 1260, endMinute: 1440, eventId: "sleep", note: "早早休息"),
]

func buildMockSegments(nowMillis: Int64, zone: TimeZone) -> [TimeSegment] {
    let today = dateComponents(nowMillis, zone)
    let dayStart = dayStartMillis(today, zone)
    var result: [TimeSegment] = []
    var index = 0
    func add(_ startMs: Int64, _ endMs: Int64?, _ eventId: String, _ note: String) {
        index += 1
        result.append(TimeSegment(id: "mock-\(index)", startMillis: startMs, endMillis: endMs,
                                  eventId: eventId, note: note, createdAt: startMs, updatedAt: nowMillis))
    }
    for block in MOCK_DAY {
        let startMs = dayStart + Int64(block.startMinute) * MINUTE_MS
        if startMs >= nowMillis { break }
        let plannedEnd = dayStart + Int64(block.endMinute) * MINUTE_MS
        if plannedEnd >= nowMillis {
            if nowMillis - startMs >= MIN_SEGMENT_DURATION_MS { add(startMs, nil, block.eventId, block.note) }
            break
        }
        add(startMs, plannedEnd, block.eventId, block.note)
    }
    if !result.isEmpty && result[result.count - 1].endMillis != nil {
        result[result.count - 1].endMillis = nil
    }
    if result.isEmpty { add(min(dayStart, nowMillis), nil, "other", "") }
    return result
}

func buildMockWeek(nowMillis: Int64, zone: TimeZone, weeks: Int = 2) -> [TimeSegment] {
    let today = dateComponents(nowMillis, zone)
    let mondayOffset = today.isoWeekday - 1
    let thisMonday = today.addingDays(-mondayOffset)
    let firstDate = thisMonday.addingDays(-max(0, weeks - 1) * 7)
    let yesterday = today.addingDays(-1)
    var result: [TimeSegment] = []
    var date = firstDate
    var safety = 0
    while date <= today && safety < 60 {
        safety += 1
        let dayStart = dayStartMillis(date, zone)
        let isToday = date == today
        let isYesterday = date == yesterday
        let prefix = "mock-\(date.year)\(date.month)\(date.day)"
        let blocks: [MockBlock]
        switch date.isoWeekday {
        case 6: blocks = isToday ? MOCK_DAY : MOCK_SATURDAY
        case 7: blocks = isToday ? MOCK_DAY : MOCK_SUNDAY
        default: blocks = MOCK_DAY
        }
        for (blockIndex, block) in blocks.enumerated() {
            let startMinute = (!isToday && blockIndex == 0) ? 0 : block.startMinute
            let startMs = dayStart + Int64(startMinute) * MINUTE_MS
            if isToday && startMs >= nowMillis { break }
            let plannedEndMinute: Int
            if !isToday && blockIndex == blocks.count - 1 {
                plannedEndMinute = isYesterday ? 23 * 60 + 14 : DAY_MINUTES
            } else {
                plannedEndMinute = block.endMinute
            }
            let plannedEnd = dayStart + Int64(plannedEndMinute) * MINUTE_MS
            if isToday && plannedEnd >= nowMillis {
                if nowMillis - startMs >= MIN_SEGMENT_DURATION_MS {
                    result.append(mockSegment(prefix, blockIndex + 1, startMs, nil, block, nowMillis))
                    break
                }
            }
            result.append(mockSegment(prefix, blockIndex + 1, startMs, plannedEnd, block, nowMillis))
        }
        if isToday, let last = result.last, last.endMillis != nil, last.id.hasPrefix(prefix) {
            result[result.count - 1].endMillis = nil
        }
        date = date.addingDays(1)
    }
    if result.isEmpty {
        result.append(TimeSegment(id: "mock-empty", startMillis: min(dayStartMillis(today, zone), nowMillis),
                                  endMillis: nil, eventId: "other", note: "",
                                  createdAt: nowMillis, updatedAt: nowMillis))
    }
    return result
}

private func mockSegment(_ prefix: String, _ index: Int, _ startMs: Int64, _ endMs: Int64?,
                         _ block: MockBlock, _ nowMillis: Int64) -> TimeSegment {
    TimeSegment(id: "\(prefix)-\(index)", startMillis: startMs, endMillis: endMs,
                eventId: block.eventId, note: block.note, createdAt: startMs, updatedAt: nowMillis)
}
