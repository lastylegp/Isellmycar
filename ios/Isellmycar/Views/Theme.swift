import SwiftUI
import SafariServices

enum Brand {
    static let blue = Color(red: 0x15 / 255, green: 0x65 / 255, blue: 0xC0 / 255)
    static let teal = Color(red: 0x00 / 255, green: 0x89 / 255, blue: 0x7B / 255)
    static let amber = Color(red: 1, green: 0xB3 / 255, blue: 0)
    static let deep = Color(red: 0x0D / 255, green: 0x47 / 255, blue: 0xA1 / 255)
    static let gradient = LinearGradient(colors: [deep, blue, teal], startPoint: .topLeading, endPoint: .bottomTrailing)
}

struct SectionCard<Content: View>: View {
    let title: String
    var step: Int? = nil
    var done = false
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                if let step {
                    ZStack {
                        Circle().fill(done ? Brand.teal : Brand.blue).frame(width: 28, height: 28)
                        if done { Image(systemName: "checkmark").font(.caption.bold()).foregroundStyle(.white) }
                        else { Text("\(step)").font(.subheadline.bold()).foregroundStyle(.white) }
                    }
                }
                Text(title).font(.headline)
                Spacer()
            }
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 18).fill(Color(.secondarySystemGroupedBackground)))
    }
}

struct Pill: View {
    let text: String
    var onGradient = false
    var color: Color = Brand.blue
    var body: some View {
        Text(text).font(.caption.weight(.semibold))
            .padding(.horizontal, 10).padding(.vertical, 4)
            .foregroundStyle(onGradient ? .white : color)
            .background(Capsule().fill(onGradient ? Color.white.opacity(0.18) : color.opacity(0.14)))
    }
}

struct PrimaryButtonStyle: ButtonStyle {
    var tonal = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.subheadline.weight(.semibold))
            .padding(.horizontal, 16).padding(.vertical, 10)
            .foregroundStyle(tonal ? Brand.blue : .white)
            .background(Capsule().fill(tonal ? Brand.blue.opacity(0.14) : Brand.blue))
            .opacity(configuration.isPressed ? 0.75 : 1)
    }
}

extension View {
    func primary() -> some View { buttonStyle(PrimaryButtonStyle()) }
    func tonal() -> some View { buttonStyle(PrimaryButtonStyle(tonal: true)) }
}

/// Flow-Layout für Chips
struct FlowLayout: Layout {
    var spacing: CGFloat = 8
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxW = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, rowH: CGFloat = 0, width: CGFloat = 0
        for s in subviews {
            let sz = s.sizeThatFits(.unspecified)
            if x + sz.width > maxW && x > 0 { x = 0; y += rowH + spacing; rowH = 0 }
            x += sz.width + spacing; rowH = max(rowH, sz.height); width = max(width, x)
        }
        return CGSize(width: min(width, maxW), height: y + rowH)
    }
    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = b.minX, y = b.minY, rowH: CGFloat = 0
        for s in subviews {
            let sz = s.sizeThatFits(.unspecified)
            if x + sz.width > b.maxX && x > b.minX { x = b.minX; y += rowH + spacing; rowH = 0 }
            s.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(sz))
            x += sz.width + spacing; rowH = max(rowH, sz.height)
        }
    }
}

struct Chip: View {
    let text: String
    let on: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                if on { Image(systemName: "checkmark").font(.caption2.bold()) }
                Text(text).font(.subheadline)
            }
            .padding(.horizontal, 12).padding(.vertical, 7)
            .foregroundStyle(on ? .white : .primary)
            .background(Capsule().fill(on ? Brand.blue : Color(.tertiarySystemFill)))
        }.buttonStyle(.plain)
    }
}

/// Inserate im Safari-View öffnen (eigene Cookies/Bilder des Browsers, wie Chrome Custom Tab bei Android)
struct SafariView: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> SFSafariViewController {
        let c = SFSafariViewController.Configuration()
        c.barCollapsingEnabled = true
        let v = SFSafariViewController(url: url, configuration: c)
        v.preferredControlTintColor = UIColor(Brand.blue)
        return v
    }
    func updateUIViewController(_ vc: SFSafariViewController, context: Context) {}
}

struct IdentURL: Identifiable { let url: URL; var id: String { url.absoluteString } }

/// Bild aus dem Netz mit Fehleranzeige
struct NetImage: View {
    let url: String
    var body: some View {
        AsyncImage(url: URL(string: url)) { phase in
            switch phase {
            case .success(let img): img.resizable().scaledToFill()
            case .failure: ZStack { Color(.tertiarySystemFill); Image(systemName: "photo.badge.exclamationmark").foregroundStyle(.secondary) }
            default: ZStack { Color(.tertiarySystemFill); ProgressView() }
            }
        }
    }
}
