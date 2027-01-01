import SwiftUI
import UIKit

/// 1:1 port of Android ui/export/ExportResultScreen.kt: compact spreadsheet preview with
/// fixed PrimaryContainer header row, zebra rows, category tint, plus 查看 / 分享 buttons.
struct ExportResultScreen: View {
    @ObservedObject var state: AppState
    let outcome: ExportOutcome
    @State private var activeSheet: ExportResultSheet? = nil

    private let columnWidths: [CGFloat] = [148, 148, 104, 220, 76]
    private let headers = ["开始日期时间", "结束日期时间", "分类", "说明", "时长"]
    private var totalWidth: CGFloat { columnWidths.reduce(0, +) }

    var body: some View {
        VStack(spacing: 0) {
            // Header: 60pt, 44pt back + 12pt gap + two-line title block.
            HStack(spacing: 0) {
                AuxIconButton(icon: "chevron.left", action: { state.pop() })
                Spacer().frame(width: 12)
                VStack(alignment: .leading, spacing: 2) {
                    Text("表格已生成")
                        .font(.system(size: 20, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                    Text("\(outcome.rangeLabel) · 共 \(outcome.rows.count) 条记录")
                        .font(.system(size: 11))
                        .foregroundStyle(OneDayColors.muted)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .frame(height: 60)

            // Table preview: square-cornered, horizontal + vertical scroll inside a bordered box.
            GeometryReader { geo in
                let tableHeight = max(1, geo.size.height - 16)
                ScrollView(.horizontal, showsIndicators: true) {
                    VStack(spacing: 0) {
                        // Header row
                        HStack(spacing: 0) {
                            ForEach(Array(headers.enumerated()), id: \.offset) { i, label in
                                Text(label)
                                    .font(.system(size: 12, weight: .heavy))
                                    .foregroundStyle(OneDayColors.primaryDark)
                                    .lineLimit(1)
                                    .padding(.horizontal, 8)
                                    .frame(width: columnWidths[i], height: 36, alignment: .leading)
                            }
                        }
                        .frame(width: totalWidth, alignment: .leading)
                        .background(OneDayColors.primaryContainer)

                        Rectangle().fill(OneDayColors.border).frame(width: totalWidth, height: 1)

                        ScrollView(.vertical, showsIndicators: true) {
                            LazyVStack(spacing: 0) {
                                if outcome.rows.isEmpty {
                                    Text("这段时间没有记录")
                                        .font(.system(size: 13))
                                        .foregroundStyle(OneDayColors.muted)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .padding(16)
                                }
                                ForEach(Array(outcome.rows.enumerated()), id: \.offset) { index, row in
                                    ExportTableRow(row: row, index: index,
                                                   columnWidths: columnWidths)
                                    Rectangle().fill(OneDayColors.hairline)
                                        .frame(width: totalWidth, height: 1)
                                }
                            }
                            .frame(width: totalWidth, alignment: .leading)
                        }
                        .frame(width: totalWidth, height: max(1, tableHeight - 37))
                    }
                    .frame(width: totalWidth, alignment: .leading)
                }
                .frame(width: geo.size.width, height: tableHeight)
                .background(OneDayColors.sheet)
                .overlay(Rectangle().stroke(OneDayColors.border, lineWidth: 1))
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            // Footer: Sheet surface with 1pt Hairline border, two equal-width AuxButtons.
            HStack(spacing: 10) {
                AuxButton(title: "查看", icon: "folder", tone: .soft) {
                    openExportFile()
                }
                AuxButton(title: "分享", icon: "square.and.arrow.up", tone: .primary) {
                    activeSheet = .share
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(OneDayColors.sheet)
            .overlay(Rectangle().stroke(OneDayColors.hairline, lineWidth: 1))
        }
        .background(OneDayColors.background.ignoresSafeArea())
        .sheet(item: $activeSheet) { sheet in
            switch sheet {
            case .preview:
                QuickLookPreview(url: outcome.url)
            case .share:
                ShareSheet(items: [outcome.url])
            }
        }
    }

    /// Shows the generated workbook in Quick Look. The exported file also lives in the app's
    /// Documents folder, which is exposed to the Files app (UIFileSharingEnabled).
    private func openExportFile() {
        guard FileManager.default.fileExists(atPath: outcome.url.path) else {
            state.emit("文件已不存在，请重新导出")
            return
        }
        activeSheet = .preview
    }
}

private enum ExportResultSheet: String, Identifiable {
    case preview, share
    var id: String { rawValue }
}

private struct ExportTableRow: View {
    let row: ExportRow
    let index: Int
    let columnWidths: [CGFloat]

    var body: some View {
        let rowBg = index % 2 == 1 ? OneDayColors.field : OneDayColors.sheet
        let catTint = row.colorArgb.map { exportTint($0, 0.20) }
        let cells = (0..<5).map { i in i < row.cells.count ? row.cells[i] : "" }

        HStack(alignment: .top, spacing: 0) {
            ForEach(0..<5, id: \.self) { i in
                let tinted = i == 2 && catTint != nil
                Text(cells[i])
                    .font(.system(size: 11.5, weight: tinted ? .bold : .regular))
                    .foregroundStyle(
                        row.muted && i == 2 ? OneDayColors.muted
                            : (tinted ? OneDayColors.ink : OneDayColors.inkSoft))
                    .lineLimit(3)
                    .truncationMode(.tail)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 2)
                    .frame(width: columnWidths[i], alignment: .leading)
                    .background(tinted ? (catTint ?? Color.clear) : Color.clear)
            }
        }
        .padding(.vertical, 8)
        .frame(width: columnWidths.reduce(0, +), alignment: .leading)
        .background(rowBg)
    }
}

/// Matches the light category tint used by the exporter: v + (255 - v) * (1 - ratio).
private func exportTint(_ argb: UInt64, _ ratio: Double) -> Color {
    let r = Double((argb >> 16) & 0xFF)
    let g = Double((argb >> 8) & 0xFF)
    let b = Double(argb & 0xFF)
    func mix(_ v: Double) -> Double {
        min(1, max(0, (v + (255 - v) * (1 - ratio)) / 255.0))
    }
    return Color(.sRGB, red: mix(r), green: mix(g), blue: mix(b), opacity: 1)
}
