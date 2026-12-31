import SwiftUI

struct SettingsScreen: View {
    @ObservedObject var state: AppState
    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                Text("设置").font(.system(size: 19, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            ScrollView {
                VStack(spacing: 12) {
                    Button { state.push(.about) } label: {
                        HStack {
                            Image(systemName: "info.circle").foregroundStyle(OneDayColors.primary)
                            Text("关于 OneDay")
                                .font(.system(size: 14.5, weight: .semibold))
                                .foregroundStyle(OneDayColors.ink)
                            Spacer()
                            Image(systemName: "chevron.right").foregroundStyle(OneDayColors.muted)
                        }
                        .padding(14)
                        .background(OneDayColors.sheet)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                    }
                }
                .padding(16)
            }
            .background(OneDayColors.background)
        }
    }
}

struct AboutScreen: View {
    @ObservedObject var state: AppState
    private var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.1.0"
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { state.pop() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .bold))
                        .foregroundStyle(OneDayColors.ink).frame(width: 36, height: 36)
                }
                Text("关于 OneDay").font(.system(size: 19, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .background(OneDayColors.sheet)

            ScrollView {
                VStack(spacing: 18) {
                    VStack(spacing: 6) {
                        Image(systemName: "clock.arrow.circlepath")
                            .font(.system(size: 44, weight: .semibold))
                            .foregroundStyle(OneDayColors.primary)
                        Text("OneDay").font(.system(size: 24, weight: .heavy)).foregroundStyle(OneDayColors.ink)
                        Text("版本 \(appVersion)").font(.system(size: 13, weight: .medium))
                            .foregroundStyle(OneDayColors.muted)
                    }
                    .padding(.top, 26)

                    AboutBlock(title: "关于应用",
                               text: "OneDay 用一条连续的时间轴记录你的每一天，支持分类标记、日历回顾、区间统计与表格导出。")
                    AboutBlock(title: "数据与隐私",
                               text: "所有记录只保存在本机，不会上传到服务器，也无需联网。")
                }
                .padding(20)
            }
            .background(OneDayColors.background)
        }
    }
}

private struct AboutBlock: View {
    let title: String
    let text: String
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.system(size: 14, weight: .bold)).foregroundStyle(OneDayColors.ink)
            Text(text).font(.system(size: 13.5)).foregroundStyle(OneDayColors.inkSoft)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }
}
