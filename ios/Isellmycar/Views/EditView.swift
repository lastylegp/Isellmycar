import SwiftUI

/// Erkannte Bereiche prüfen, an-/abschalten, eigene Bereiche aufziehen, dann anwenden
struct EditView: View {
    @EnvironmentObject var m: AppModel
    let id: String
    let done: () -> Void
    @State private var image: UIImage?
    @State private var regions: [Region] = []
    @State private var main: CGRect?
    @State private var working = true
    @State private var drawMode = false
    @State private var dragStart: CGPoint?
    @State private var dragRect: CGRect?

    var body: some View {
        VStack(spacing: 0) {
            GeometryReader { g in
                if let img = image {
                    let fit = fitRect(img.size, in: g.size)
                    ZStack(alignment: .topLeading) {
                        Image(uiImage: img).resizable().frame(width: fit.width, height: fit.height).position(x: fit.midX, y: fit.midY)
                        ForEach(regions) { r in
                            let rr = CGRect(x: fit.minX + r.rect.minX * fit.width, y: fit.minY + r.rect.minY * fit.height,
                                            width: r.rect.width * fit.width, height: r.rect.height * fit.height)
                            Rectangle()
                                .fill(Color(r.kind.color).opacity(r.enabled ? 0.28 : 0.04))
                                .overlay(Rectangle().stroke(Color(r.kind.color), style: StrokeStyle(lineWidth: 2, dash: r.enabled ? [] : [6, 4])))
                                .frame(width: rr.width, height: rr.height).position(x: rr.midX, y: rr.midY)
                                .onTapGesture { toggle(r.id) }
                        }
                        if let d = dragRect {
                            Rectangle().stroke(Brand.amber, lineWidth: 2).frame(width: d.width, height: d.height).position(x: d.midX, y: d.midY)
                        }
                    }
                    .contentShape(Rectangle())
                    .gesture(drawMode ? DragGesture(minimumDistance: 4)
                        .onChanged { v in
                            let s = dragStart ?? v.startLocation
                            dragStart = s
                            dragRect = CGRect(x: min(s.x, v.location.x), y: min(s.y, v.location.y),
                                              width: abs(v.location.x - s.x), height: abs(v.location.y - s.y))
                        }
                        .onEnded { _ in
                            if let d = dragRect, d.width > 8, d.height > 8 {
                                let n = CGRect(x: (d.minX - fit.minX) / fit.width, y: (d.minY - fit.minY) / fit.height,
                                               width: d.width / fit.width, height: d.height / fit.height)
                                regions.append(Region(id: (regions.map { $0.id }.max() ?? 0) + 1, kind: .manual, rect: Anonymizer.clamp(n)))
                            }
                            dragStart = nil; dragRect = nil
                        } : nil)
                }
            }
            .background(Color.black)
            .overlay { if working { ProgressView().tint(.white).scaleEffect(1.4) } }

            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 6) {
                    ForEach(RegionKind.allCases, id: \.self) { k in
                        let n = regions.filter { $0.kind == k }.count
                        if n > 0 { Pill(text: "\(k.label) \(n)", color: Color(k.color)) }
                    }
                }
                Text(drawMode ? "Rechteck über den Bereich ziehen, der unkenntlich werden soll."
                              : "Antippen schaltet einen Bereich an/aus. Fremdfahrzeuge werden aus der Umgebung aufgefüllt.")
                    .font(.footnote).foregroundStyle(.secondary)
                HStack {
                    Toggle(isOn: $drawMode) { Label("Bereich ziehen", systemImage: "rectangle.dashed") }
                        .toggleStyle(.button)
                    Spacer()
                    Button("Anwenden") { apply() }.primary().disabled(working || image == nil)
                }
            }
            .padding(14)
            .background(Color(.secondarySystemBackground))
        }
        .navigationTitle("Unkenntlich machen")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    private func fitRect(_ s: CGSize, in c: CGSize) -> CGRect {
        let k = min(c.width / max(s.width, 1), c.height / max(s.height, 1))
        let w = s.width * k, h = s.height * k
        return CGRect(x: (c.width - w) / 2, y: (c.height - h) / 2, width: w, height: h)
    }

    private func toggle(_ rid: Int) {
        if drawMode { return }
        if let i = regions.firstIndex(where: { $0.id == rid }) { regions[i].enabled.toggle() }
    }

    private func load() async {
        let fm = FileManager.default
        let src = fm.fileExists(atPath: m.origURL(id).path) ? m.origURL(id) : m.photoURL(id)
        let car = m.shots.first { $0.id == id }?.guide.isCar ?? false
        let an = m.anonymizer
        let r: (UIImage, Detection)? = await Task.detached(priority: .userInitiated) {
            guard let img = Imaging.load(src, maxPx: 3200) else { return nil }
            return (img, an.detect(img, carShot: car))
        }.value
        if let r { image = r.0; regions = r.1.regions; main = r.1.mainCar }
        working = false
    }

    private func apply() {
        guard let img = image else { return }
        working = true
        let an = m.anonymizer, regs = regions, mc = main
        Task {
            let out = await Task.detached(priority: .userInitiated) { an.apply(img, regions: regs, main: mc) }.value
            m.savePhoto(id, processed: out, original: nil, warnings: m.warnings[id] ?? [])
            working = false
            done()
        }
    }
}
