import SwiftUI

/// Exact colour values from Android ui/theme/OneDayTheme.kt.
enum OneDayColors {
    static let background = Color(hex: 0xFFFFFCF5)
    static let sheet = Color(hex: 0xFFFFFFFF)
    static let ink = Color(hex: 0xFF241130)
    static let inkSoft = Color(hex: 0xFF43335A)
    static let muted = Color(hex: 0xFF6B5A86)
    static let axisLine = Color(hex: 0xFFCDBFE0)
    static let axisText = Color(hex: 0xFF3A2A52)
    static let axisTick = Color(hex: 0xFFA794C4)
    static let liveFill = Color(hex: 0xFFFFD98A)
    static let liveFillHot = Color(hex: 0xFFFFC24D)
    static let liveBorder = Color(hex: 0xFFFF7A00)
    static let liveText = Color(hex: 0xFF7A3300)
    static let liveDot = Color(hex: 0xFF16A34A)
    static let undefinedFill = Color(hex: 0xFFEAE5DB)
    static let undefinedBorder = Color(hex: 0xFFB9AD99)
    static let undefinedText = Color(hex: 0xFF554A3A)
    static let pendingEditFill = Color(hex: 0xFFF3EAFF)
    static let pendingEditText = Color(hex: 0xFF6B3FA0)
    static let primary = Color(hex: 0xFF7B2FF7)
    static let primaryDark = Color(hex: 0xFF4B0FB0)
    static let primaryContainer = Color(hex: 0xFFEBDDFF)
    static let selection = Color(hex: 0xFFFF2E88)
    static let red = Color(hex: 0xFFFF2D55)
    static let sun = Color(hex: 0xFFFFE01A)
    static let pink = Color(hex: 0xFFFF3D9A)
    static let field = Color(hex: 0xFFF2ECFA)
    static let border = Color(hex: 0xFFD3C4E6)
    static let hairline = Color(hex: 0xFFE8DFF2)
    static let danger = Color(hex: 0xFFE10B3C)
    static let dangerContainer = Color(hex: 0xFFFFE0E8)
    static let white = Color(hex: 0xFFFFFFFF)
    static let scrim = Color(hex: 0x33000000)
}

extension Color {
    init(argb: UInt64) { self.init(hex: argb) }
    init(hex: UInt64) {
        let a = Double((hex >> 24) & 0xFF) / 255.0
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: a)
    }
    var argbUInt64: UInt64 {
        guard let cg = UIColor(self).cgColor.converted(to: CGColorSpace(name: CGColorSpace.sRGB)!,
                                                       intent: .defaultIntent, options: nil),
              let comps = cg.components else { return 0xFFFFFFFF }
        let a = (comps.count > 3 ? comps[3] : 1.0)
        let r = comps[0], g = comps[1], b = comps[2]
        func byte(_ v: Double) -> UInt64 { UInt64(min(255, max(0, v * 255).rounded())) }
        return (byte(a) << 24) | (byte(r) << 16) | (byte(g) << 8) | byte(b)
    }
}

func bulkInk(_ fill: UInt64) -> Color {
    let r = Double((fill >> 16) & 0xFF) / 255.0
    let g = Double((fill >> 8) & 0xFF) / 255.0
    let b = Double(fill & 0xFF) / 255.0
    let luminance = 0.299 * r + 0.587 * g + 0.114 * b
    return luminance < 0.30 ? Color(hex: 0xFF241130) : .white
}

/// SF Symbols matching Android's eventIconFor iconKey semantics.
func eventIconName(_ key: String) -> String {
    switch key {
    case "work": return "briefcase"
    case "study", "menubook", "school": return "book"
    case "food", "restaurant": return "fork.knife"
    case "exercise", "fitness", "health": return "dumbbell"
    case "sleep", "bedtime": return "bed.double"
    case "rest", "weekend": return "sofa"
    case "entertainment", "movie": return "film"
    case "life", "home": return "house"
    case "social", "groups": return "person.2"
    case "date": return "heart"
    case "phonecall": return "phone"
    case "travel", "bus": return "bus"
    case "alarm": return "alarm"
    case "clean", "chores": return "sparkles"
    case "label": return "tag"
    case "assignment": return "doc.text"
    case "laptop": return "laptopcomputer"
    case "pharmacy": return "cross.case"
    case "walk": return "figure.walk"
    case "selfimprove": return "book.circle"
    case "music": return "music.note"
    default: return "tag"
    }
}

// MARK: - AuxButton / AuxIconButton (Android OneDayButtons.kt: 48dp / 44dp)

enum AuxButtonTone {
    case primary, soft, tinted, danger, dangerSoft

    var fill: Color {
        switch self {
        case .primary: return OneDayColors.primary
        case .soft: return OneDayColors.field
        case .tinted: return OneDayColors.primaryContainer
        case .danger: return OneDayColors.danger
        case .dangerSoft: return OneDayColors.dangerContainer
        }
    }
    var ink: Color {
        switch self {
        case .primary, .danger: return .white
        case .soft: return OneDayColors.ink
        case .tinted: return OneDayColors.primaryDark
        case .dangerSoft: return OneDayColors.danger
        }
    }
    var disabledFill: Color {
        switch self {
        case .primary: return OneDayColors.primary.opacity(0.28)
        case .danger: return OneDayColors.danger.opacity(0.28)
        case .tinted, .dangerSoft: return OneDayColors.field
        case .soft: return OneDayColors.field.opacity(0.55)
        }
    }
    var disabledInk: Color {
        switch self {
        case .primary, .danger: return .white.opacity(0.85)
        case .soft, .tinted, .dangerSoft: return OneDayColors.muted
        }
    }
}

/// Press feedback driven by ButtonStyle.isPressed. A DragGesture(minimumDistance: 0)
/// attached with simultaneousGesture claims the touch on touch-down and competes with
/// Button's own tap gesture, which made buttons feel unresponsive or delayed.
struct PressScaleButtonStyle: ButtonStyle {
    let scale: CGFloat
    var duration: TimeInterval = 0.09
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            // Whole frame is tappable even where the label has transparent padding.
            .contentShape(Rectangle())
            .scaleEffect(configuration.isPressed ? scale : 1)
            .animation(.easeOut(duration: duration), value: configuration.isPressed)
    }
}

/// Mirrors Android ui/components/OneDayButtons.kt: 48pt tall, 14pt corners, 14.5pt extra-bold,
/// 18pt icon, 6pt gap, 0.97 press scale. `tone` defaults to `.soft` exactly like Android.
struct AuxButton: View {
    let title: String
    var icon: String? = nil
    var tone: AuxButtonTone = .soft
    var disabled: Bool = false
    var height: CGFloat = 48
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon = icon { Image(systemName: icon).font(.system(size: 18, weight: .semibold)) }
                Text(title).font(.system(size: 14.5, weight: .heavy)).lineLimit(1)
            }
            .frame(maxWidth: .infinity, minHeight: height)
            .background(disabled ? tone.disabledFill : tone.fill)
            .foregroundStyle(disabled ? tone.disabledInk : tone.ink)
            .clipShape(RoundedRectangle(cornerRadius: 14))
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.97))
        .disabled(disabled)
    }
}

/// Mirrors Android AuxIconButton: 44pt circle, 21pt glyph, 0.92 press scale.
struct AuxIconButton: View {
    let icon: String
    var tone: AuxButtonTone = .soft
    var disabled: Bool = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 21, weight: .semibold))
                .frame(width: 44, height: 44)
                .background(disabled ? tone.disabledFill : tone.fill)
                .foregroundStyle(disabled ? tone.disabledInk : tone.ink)
                .clipShape(Circle())
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.92))
        .disabled(disabled)
    }
}

/// Label-only 44pt glyph used as the anchor of a SwiftUI `Menu`.
struct AuxIconGlyph: View {
    let icon: String
    var tone: AuxButtonTone = .soft
    var body: some View {
        Image(systemName: icon)
            .font(.system(size: 21, weight: .semibold))
            .frame(width: 44, height: 44)
            .background(tone.fill)
            .foregroundStyle(tone.ink)
            .clipShape(Circle())
    }
}

/// Standard 44pt back / close icon button shared by all secondary screens.
struct BackIconButton: View {
    let action: () -> Void
    var body: some View {
        AuxIconButton(icon: "chevron.left", action: action)
    }
}

struct CloseIconButton: View {
    let action: () -> Void
    var body: some View {
        AuxIconButton(icon: "xmark", action: action)
    }
}

/// Mirrors Android Sheets.kt:172 OneDaySheet: full-width bottom sheet, 10pt top corners,
/// white surface, scrim 0x33000000, no outline / no grabber, 240ms ease-out slide + 160ms
/// fade (no spring). Replaces SwiftUI's system .sheet for the clip form so the presentation
/// matches Android exactly.
struct OneDaySheet<Content: View>: View {
    let onDismiss: () -> Void
    var fixedHeightFraction: CGFloat? = 0.74
    var maxHeightFraction: CGFloat = 0.94
    @ViewBuilder let content: Content
    @State private var keyboardHeight: CGFloat = 0
    @State private var appeared = false

    var body: some View {
        GeometryReader { geo in
            let availableH = max(1, geo.size.height - keyboardHeight)
            let sheetH = availableH * (keyboardHeight > 0 ? 0.92 : (fixedHeightFraction ?? 0.74))
            let maxH = availableH * (keyboardHeight > 0 ? 0.96 : maxHeightFraction)
            let height = min(sheetH, maxH)
            ZStack(alignment: .bottom) {
                OneDayColors.scrim
                    .ignoresSafeArea()
                    .onTapGesture { onDismiss() }
                Group {
                    if fixedHeightFraction == nil {
                        content.frame(width: geo.size.width).frame(maxHeight: maxH)
                    } else {
                        content.frame(width: geo.size.width, height: height)
                    }
                }
                .clipShape(UnevenRoundedRectangle(topLeadingRadius: 10, topTrailingRadius: 10))
                // Android applies navigationBarsPadding() inside the sheet, so the sheet
                // colour fills the whole bottom edge. On iOS the GeometryReader is bounded by
                // the safe area, which would leave the home-indicator strip uncovered; let
                // the sheet background bleed into it.
                .background(
                    OneDayColors.sheet
                        .clipShape(UnevenRoundedRectangle(topLeadingRadius: 10, topTrailingRadius: 10))
                        .ignoresSafeArea(edges: .bottom)
                )
                .offset(y: appeared ? 0 : height)
                .opacity(appeared ? 1 : 0)
            }
            .frame(width: geo.size.width, height: geo.size.height)
            .padding(.bottom, keyboardHeight)
        }
        .onAppear {
            withAnimation(.easeOut(duration: 0.24)) { appeared = true }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
            guard let frame = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
            let kh = max(0, UIScreen.main.bounds.height - frame.origin.y)
            withAnimation(.easeOut(duration: 0.16)) { keyboardHeight = kh }
        }
    }
}
