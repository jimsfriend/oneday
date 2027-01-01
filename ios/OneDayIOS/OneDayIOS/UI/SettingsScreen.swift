import SwiftUI

/// 1:1 port of Android ui/settings/SettingsScreen.kt.
struct SettingsScreen: View {
    @ObservedObject var state: AppState

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 10) {
                    AuxIconButton(icon: "chevron.left", action: { state.pop() })
                    Text("设置")
                        .font(.system(size: 22, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                    Spacer(minLength: 0)
                }
                .padding(.top, 8)
                .padding(.bottom, 4)

                Text("关于")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(OneDayColors.inkSoft)
                    .padding(.top, 18)
                    .padding(.leading, 2)
                    .padding(.bottom, 8)

                VStack(spacing: 0) {
                    SettingsRow(icon: "info.circle",
                                title: "关于 OneDay",
                                subtitle: "版本 \(appVersionString)") {
                        state.push(.about)
                    }
                }
                .background(OneDayColors.sheet)
                .clipShape(RoundedRectangle(cornerRadius: 18))
                .overlay(RoundedRectangle(cornerRadius: 18)
                    .stroke(OneDayColors.hairline, lineWidth: 1))

                Text("OneDay · 记录每一天")
                    .font(.system(size: 11.5))
                    .foregroundStyle(OneDayColors.muted)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.top, 28)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
        }
        .background(OneDayColors.background.ignoresSafeArea())
    }
}

var appVersionString: String {
    Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.1.0"
}

private struct SettingsRow: View {
    let icon: String
    let title: String
    let subtitle: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 0) {
                Image(systemName: icon)
                    .font(.system(size: 18, weight: .regular))
                    .foregroundStyle(OneDayColors.primaryDark)
                    .frame(width: 36, height: 36)
                    .background(OneDayColors.field)
                    .clipShape(RoundedRectangle(cornerRadius: 11))
                Spacer().frame(width: 12)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(OneDayColors.ink)
                    Text(subtitle)
                        .font(.system(size: 11.5))
                        .foregroundStyle(OneDayColors.muted)
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.right")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(OneDayColors.muted)
                    .frame(width: 18, height: 18)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 13)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// 1:1 port of Android ui/settings/AboutScreen.kt.
struct AboutScreen: View {
    @ObservedObject var state: AppState

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 10) {
                    AuxIconButton(icon: "chevron.left", action: { state.pop() })
                    Text("关于 OneDay")
                        .font(.system(size: 22, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                    Spacer(minLength: 0)
                }
                .padding(.top, 8)
                .padding(.bottom, 4)

                VStack(spacing: 0) {
                    Image(systemName: "chart.xyaxis.line")
                        .font(.system(size: 34, weight: .regular))
                        .foregroundStyle(OneDayColors.primaryDark)
                        .frame(width: 74, height: 74)
                        .background(OneDayColors.primaryContainer)
                        .clipShape(RoundedRectangle(cornerRadius: 22))
                    Spacer().frame(height: 14)
                    Text("OneDay")
                        .font(.system(size: 24, weight: .heavy))
                        .foregroundStyle(OneDayColors.ink)
                    Text("版本 \(appVersionString)")
                        .font(.system(size: 12.5))
                        .foregroundStyle(OneDayColors.muted)
                        .padding(.top, 4)
                    Text("记录每一天，看清时间花在哪。")
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(OneDayColors.inkSoft)
                        .multilineTextAlignment(.center)
                        .padding(.top, 14)
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 28)

                AboutBlock(title: "关于应用",
                           text: "OneDay 用一条连续的时间轴记录你的每一天，支持分类标记、日历回顾、区间统计与表格导出。")
                    .padding(.top, 26)
                AboutBlock(title: "数据与隐私",
                           text: "所有记录只保存在本机，不会上传到服务器，也无需联网。")
                    .padding(.top, 10)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
        }
        .background(OneDayColors.background.ignoresSafeArea())
    }
}

private struct AboutBlock: View {
    let title: String
    let text: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.system(size: 12.5, weight: .bold))
                .foregroundStyle(OneDayColors.inkSoft)
            Text(text)
                .font(.system(size: 12.5))
                .foregroundStyle(OneDayColors.muted)
                .lineSpacing(6.5)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 14)
        .padding(.vertical, 13)
        .background(OneDayColors.sheet)
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(OneDayColors.hairline, lineWidth: 1))
    }
}
