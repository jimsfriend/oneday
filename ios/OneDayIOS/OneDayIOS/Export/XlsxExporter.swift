import Foundation

/// Writes a genuine .xlsx file with hand-built OOXML + ZIP (store method, zero dependencies).
enum XlsxExporter {
    private static let HEADER = ["开始日期时间", "结束日期时间", "分类", "说明", "时长"]
    private static let COL_WIDTHS = [20, 20, 22, 52, 12]
    private static let HEADER_FILL = "7B2FF7"
    private static let ZEBRA_FILL = "F8F5FC"
    private static let BORDER_COLOR = "E8DFF2"
    private static let INK = "241130"
    private static let MUTED = "6B5A86"

    static func rows(_ report: ExportReport) -> [ExportRow] {
        report.entries.map { entry in
            let category = entry.undefined ? "未记录" : (entry.category?.name ?? "")
            return ExportRow(
                cells: [entry.startTime, entry.endTime, category, entry.note, entry.duration],
                colorArgb: entry.undefined ? nil : entry.category?.colorArgb,
                muted: entry.undefined)
        }
    }

    static func write(_ report: ExportReport) -> URL {
        let rows = rows(report)
        var colors: [UInt64] = []
        var seen = Set<UInt64>()
        for r in rows {
            if let c = r.colorArgb, !seen.contains(c) { seen.insert(c); colors.append(c) }
        }
        func styleIndex(_ rowIndex: Int, _ row: ExportRow) -> Int {
            if row.muted { return 3 }
            if let c = row.colorArgb, let i = colors.firstIndex(of: c) { return 4 + i }
            return rowIndex % 2 == 1 ? 2 : 1
        }

        let parts: [(String, String)] = [
            ("xl/styles.xml", stylesXml(colors)),
            ("xl/worksheets/sheet1.xml", sheetXml(rows, styleIndex: styleIndex)),
            ("xl/workbook.xml", WORKBOOK_XML),
            ("xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML),
            ("_rels/.rels", ROOT_RELS_XML),
            ("[Content_Types].xml", CONTENT_TYPES_XML),
        ]
        let stamp = Int(Date().timeIntervalSince1970 * 1000)
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("OneDay-日志-\(stamp).xlsx")
        try? writeZip(parts, to: url)
        return url
    }

    private static func stylesXml(_ colors: [UInt64]) -> String {
        var s = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        s += "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
        s += "<fonts count=\"4\">"
        s += "<font><sz val=\"11\"/><color rgb=\"FF\(INK)\"/><name val=\"等线\"/></font>"
        s += "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"等线\"/></font>"
        s += "<font><sz val=\"11\"/><color rgb=\"FF\(MUTED)\"/><name val=\"等线\"/></font>"
        s += "<font><b/><sz val=\"11\"/><color rgb=\"FF\(INK)\"/><name val=\"等线\"/></font>"
        s += "</fonts>"
        s += "<fills count=\"\(4 + colors.count)\">"
        s += "<fill><patternFill patternType=\"none\"/></fill>"
        s += "<fill><patternFill patternType=\"gray125\"/></fill>"
        s += "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF\(HEADER_FILL)\"/><bgColor indexed=\"64\"/></patternFill></fill>"
        s += "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF\(ZEBRA_FILL)\"/><bgColor indexed=\"64\"/></patternFill></fill>"
        for argb in colors {
            s += "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF\(tint(argb, 0.20))\"/><bgColor indexed=\"64\"/></patternFill></fill>"
        }
        s += "</fills>"
        s += "<borders count=\"1\"><border><left style=\"thin\"><color rgb=\"FF\(BORDER_COLOR)\"/></left>"
        s += "<right style=\"thin\"><color rgb=\"FF\(BORDER_COLOR)\"/></right>"
        s += "<top style=\"thin\"><color rgb=\"FF\(BORDER_COLOR)\"/></top>"
        s += "<bottom style=\"thin\"><color rgb=\"FF\(BORDER_COLOR)\"/></bottom><diagonal/></border></borders>"
        s += "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
        s += "<cellXfs count=\"\(4 + colors.count)\">"
        s += "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>"
        s += "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>"
        s += "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"3\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>"
        s += "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>"
        for i in colors.indices {
            s += "<xf numFmtId=\"0\" fontId=\"3\" fillId=\"\(4 + i)\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>"
        }
        s += "</cellXfs>"
        s += "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
        s += "</styleSheet>"
        return s
    }

    private static func sheetXml(_ rows: [ExportRow],
                                 styleIndex: (Int, ExportRow) -> Int) -> String {
        let lastRow = rows.count + 1
        let lastCol = "E"
        var s = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        s += "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
        s += "<dimension ref=\"A1:\(lastCol)\(lastRow)\"/>"
        s += "<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>"
        s += "<sheetFormatPr defaultRowHeight=\"21\"/><cols>"
        for (i, w) in COL_WIDTHS.enumerated() {
            s += "<col min=\"\(i + 1)\" max=\"\(i + 1)\" width=\"\(w)\" customWidth=\"1\"/>"
        }
        s += "</cols><sheetData><row r=\"1\" ht=\"26\" customHeight=\"1\">"
        for (c, text) in HEADER.enumerated() {
            s += "<c r=\"\(colLetter(c))1\" s=\"0\" t=\"inlineStr\"><is><t>\(escape(text))</t></is></c>"
        }
        s += "</row>"
        for (i, row) in rows.enumerated() {
            let r = i + 2
            let style = styleIndex(i, row)
            s += "<row r=\"\(r)\">"
            for (c, text) in row.cells.enumerated() where !text.isEmpty {
                let cellStyle: Int
                if c == 2 && style >= 4 { cellStyle = style }
                else if style == 3 && c == 2 { cellStyle = 3 }
                else if style == 2 { cellStyle = 2 }
                else { cellStyle = 1 }
                s += "<c r=\"\(colLetter(c))\(r)\" s=\"\(cellStyle)\" t=\"inlineStr\"><is><t xml:space=\"preserve\">\(escape(text))</t></is></c>"
            }
            s += "</row>"
        }
        s += "</sheetData>"
        if !rows.isEmpty { s += "<autoFilter ref=\"A1:\(lastCol)\(lastRow)\"/>" }
        s += "</worksheet>"
        return s
    }

    private static func colLetter(_ index: Int) -> String {
        String(UnicodeScalar(65 + index)!)
    }

    private static func tint(_ argb: UInt64, _ ratio: Double) -> String {
        let r = (argb >> 16) & 0xFF
        let g = (argb >> 8) & 0xFF
        let b = argb & 0xFF
        func mix(_ v: UInt64) -> Int {
            let m = Int(Double(v) + (255.0 - Double(v)) * (1.0 - ratio))
            return min(255, max(0, m))
        }
        return String(format: "%02X%02X%02X", mix(r), mix(g), mix(b))
    }

    private static func escape(_ text: String) -> String {
        var out = ""
        for ch in text {
            switch ch {
            case "&": out += "&amp;"
            case "<": out += "&lt;"
            case ">": out += "&gt;"
            case "\"": out += "&quot;"
            case "'": out += "&apos;"
            default:
                if ch.unicodeScalars.allSatisfy({ $0.value >= 0x20 && !((0xD800...0xDFFF).contains($0.value)) }) {
                    out.append(ch)
                }
            }
        }
        return out
    }

    private static let WORKBOOK_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
        "<sheets><sheet name=\"OneDay 日志\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"

    private static let WORKBOOK_RELS_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
        "</Relationships>"

    private static let ROOT_RELS_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "</Relationships>"

    private static let CONTENT_TYPES_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
        "</Types>"

    // MARK: - Minimal ZIP writer (STORE method, CRC32)

    private static func crc32(_ data: Data) -> UInt32 {
        var crc: UInt32 = 0xFFFFFFFF
        for byte in data {
            crc ^= UInt32(byte)
            for _ in 0..<8 {
                crc = (crc & 1) != 0 ? (crc >> 1) ^ 0xEDB88320 : crc >> 1
            }
        }
        return crc ^ 0xFFFFFFFF
    }

    private static func le16(_ v: UInt16) -> [UInt8] { [UInt8(v & 0xFF), UInt8((v >> 8) & 0xFF)] }
    private static func le32(_ v: UInt32) -> [UInt8] {
        [0, 8, 16, 24].map { UInt8((v >> $0) & 0xFF) }
    }

    private static func writeZip(_ parts: [(String, String)], to url: URL) throws {
        var local = Data()
        var central = Data()
        for (path, content) in parts {
            let name = Array(path.utf8)
            let data = Data(content.utf8)
            let crc = crc32(data)
            let offset = UInt32(local.count)
            local.append(contentsOf: le32(0x04034b50))
            local.append(contentsOf: le16(20))
            local.append(contentsOf: le16(0))
            local.append(contentsOf: le16(0))             // STORE
            local.append(contentsOf: le16(0))
            local.append(contentsOf: le16(0))
            local.append(contentsOf: le32(crc))
            local.append(contentsOf: le32(UInt32(data.count)))
            local.append(contentsOf: le32(UInt32(data.count)))
            local.append(contentsOf: le16(UInt16(name.count)))
            local.append(contentsOf: le16(0))
            local.append(contentsOf: name)
            local.append(data)

            central.append(contentsOf: le32(0x02014b50))
            central.append(contentsOf: le16(20))
            central.append(contentsOf: le16(20))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le32(crc))
            central.append(contentsOf: le32(UInt32(data.count)))
            central.append(contentsOf: le32(UInt32(data.count)))
            central.append(contentsOf: le16(UInt16(name.count)))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le16(0))
            central.append(contentsOf: le32(0))
            central.append(contentsOf: le32(offset))
            central.append(contentsOf: name)
        }
        var eocd = Data()
        eocd.append(contentsOf: le32(0x06054b50))
        eocd.append(contentsOf: le16(0))
        eocd.append(contentsOf: le16(0))
        eocd.append(contentsOf: le16(UInt16(parts.count)))
        eocd.append(contentsOf: le16(UInt16(parts.count)))
        eocd.append(contentsOf: le32(UInt32(central.count)))
        eocd.append(contentsOf: le32(UInt32(local.count)))
        eocd.append(contentsOf: le16(0))
        var file = local
        file.append(central)
        file.append(eocd)
        try file.write(to: url)
    }
}
