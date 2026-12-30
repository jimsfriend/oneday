import SwiftUI
import UIKit

struct ExportResultScreen: View {
    @ObservedObject var state: AppState
    let url: URL
    @State private var showShare = false
    @State private var showFiles = false

    private var rows: [ExportRow] {
        let report = buildExportReport(state.timeline, start: ODDate.today(in: state.zone),
                                       end: ODDate.today(in: state.zone),
                                       nowMillis: state.nowMillis, zone: state.zone)
        return XlsxExporter.rows(report)
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                VStack(alignment: .leading) {
                    Text("导出完成").font(.system(size: 18, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                    Text(url.lastPathComponent).font(.system(size: 11)).foregroundStyle(OneDayColors.muted)
                }
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            // Square-cornered horizontally & vertically scrollable table preview
            ScrollView([.horizontal, .vertical]) {
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        ForEach(["开始日期时间", "结束日期时间", "分类", "说明", "时长"], id: \.self) { h in
                            Text(h)
                                .font(.system(size: 12, weight: .bold))
                                .foregroundStyle(.white)
                                .frame(width: h == "说明" ? 220 : 130, height: 36)
                                .background(OneDayColors.primary)
                                .border(OneDayColors.hairline, width: 0.6)
                        }
                    }
                    ForEach(Array(rows.enumerated()), id: \.offset) { i, row in
                        HStack(spacing: 0) {
                            ForEach(Array(row.cells.enumerated()), id: \.offset) { c, cell in
                                Text(cell)
                                    .font(.system(size: 11.5, weight: c == 2 ? .semibold : .regular))
                                    .foregroundStyle(row.muted && c == 2 ? OneDayColors.muted : OneDayColors.ink)
                                    .frame(width: c == 3 ? 220 : 130, height: 34, alignment: .leading)
                                    .background(c == 2 && !row.muted ? Color(argb: row.colorArgb ?? 0).opacity(0.2)
                                                : (i % 2 == 1 ? Color(hex: 0xFFF8F5FC) : OneDayColors.sheet))
                                    .border(OneDayColors.hairline, width: 0.6)
                            }
                        }
                    }
                }
            }
            .background(OneDayColors.sheet)

            HStack(spacing: 10) {
                AuxButton(title: "查看", icon: "folder", tone: .soft) {
                    showFiles = true
                }
                AuxButton(title: "分享", icon: "square.and.arrow.up", tone: .primary) {
                    showShare = true
                }
            }
            .padding(16)
            .background(OneDayColors.background)
        }
        .sheet(isPresented: $showShare) { ShareSheet(items: [url]) }
        .sheet(isPresented: $showFiles) {
            DocumentBrowserView(url: url)
        }
    }
}

/// Presents the exported file through the system Files picker at its containing folder.
private struct DocumentBrowserView: View {
    let url: URL
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Image(systemName: "doc.text").font(.system(size: 44)).foregroundStyle(OneDayColors.primary)
                Text(url.lastPathComponent).font(.system(size: 14, weight: .bold))
                Text("文件已保存在「文件 → 我的 iPhone → OneDay」中，可用表格应用打开。")
                    .font(.system(size: 13)).foregroundStyle(OneDayColors.muted)
                    .multilineTextAlignment(.center)
                AuxButton(title: "用系统应用打开", icon: "square.and.arrow.up") {
                    let vc = UIActivityViewController(activityItems: [url], applicationActivities: nil)
                    if let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
                       let root = scene.windows.first?.rootViewController {
                        root.present(vc, animated: true)
                    }
                    dismiss()
                }
                Spacer()
            }
            .padding(24)
            .navigationTitle("查看文件")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                }
            }
        }
    }
}
