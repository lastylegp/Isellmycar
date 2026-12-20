import SwiftUI

enum Route: Hashable {
    case vehicle, shots, price, portal(Portal), ad, preview, importBatch, edit(String)
}

struct RootView: View {
    @EnvironmentObject var m: AppModel
    @State private var path: [Route] = []

    var body: some View {
        NavigationStack(path: $path) {
            HomeView(go: { path.append($0) })
                .navigationDestination(for: Route.self) { r in
                    switch r {
                    case .vehicle: VehicleView()
                    case .shots: ShotsView(go: { path.append($0) })
                    case .price: PriceView(go: { path.append($0) })
                    case .portal(let p): PortalView(portal: p, done: { _ = path.popLast() })
                    case .ad: AdView()
                    case .preview: PreviewView()
                    case .importBatch: ImportView(done: { _ = path.popLast() })
                    case .edit(let id): EditView(id: id, done: { _ = path.popLast() })
                    }
                }
        }
    }
}

struct HomeView: View {
    @EnvironmentObject var m: AppModel
    let go: (Route) -> Void

    var body: some View {
        let v = m.vehicle
        let (done, total) = m.requiredDone()
        let hints = m.hints()
        let est = m.estimate()
        ScrollView {
            VStack(spacing: 14) {
                header(v, est, done, total)
                SectionCard(title: "Fahrzeug", step: 1, done: v.isBasicComplete) {
                    if v.make.trimmed.isEmpty {
                        Text("Daten eingeben oder direkt aus dem Fahrzeugschein übernehmen.").foregroundStyle(.secondary)
                    } else {
                        Text([v.title, v.regYear > 0 ? "EZ \(v.regText)" : nil, v.mileageKm > 0 ? fmtKm(v.mileageKm) : nil]
                            .compactMap { $0 }.joined(separator: " · "))
                    }
                    if !v.make.trimmed.isEmpty && !v.isBasicComplete {
                        Text("Fehlt noch: " + v.missingFields().joined(separator: ", ")).font(.footnote).foregroundStyle(.orange)
                    }
                    Button(v.make.trimmed.isEmpty ? "Daten eingeben" : "Bearbeiten") { go(.vehicle) }.primary()
                }
                SectionCard(title: "Fotos", step: 2, done: total > 0 && done == total) {
                    HStack(alignment: .firstTextBaseline) {
                        Text("\(done) / \(total)").font(.title2.bold())
                        Text("Pflichtfotos").foregroundStyle(.secondary)
                    }
                    ProgressView(value: total > 0 ? Double(done) / Double(total) : 0).tint(Brand.teal)
                    ForEach(hints.prefix(3), id: \.self) { Text("• " + $0).font(.subheadline) }
                    if hints.count > 3 { Text("… und \(hints.count - 3) weitere").font(.footnote).foregroundStyle(.secondary) }
                    HStack {
                        Button("Foto-Assistent") { go(.shots) }.primary()
                        Button("Aus Galerie") { go(.importBatch) }.tonal()
                    }
                }
                SectionCard(title: "Preis", step: 3, done: est != nil) {
                    if let e = est {
                        Text("Empfohlener Inseratspreis \(fmtEuro(e.askPrice)) – Schmerzgrenze \(fmtEuro(e.floor)), aus \(e.used.count) vergleichbaren Angeboten.")
                    } else {
                        Text("Vergleichsangebote von mobile.de und AutoScout24 sammeln – daraus ergibt sich der Marktpreis.")
                            .foregroundStyle(.secondary)
                    }
                    Button("Preis ermitteln") { go(.price) }.primary()
                }
                SectionCard(title: "Inserat", step: 4) {
                    Text("Text erzeugen, Fotos in Inseratsreihenfolge teilen – liegen auch im Album „Ich verkaufe mein Auto“.")
                        .foregroundStyle(.secondary)
                    Button("Inserat-Vorschau ansehen") { go(.preview) }.primary()
                    HStack {
                        Button("Inseratstext") { go(.ad) }.tonal()
                        let urls = m.shots.filter { m.hasPhoto($0.id) }.map { m.photoURL($0.id) }
                        if !urls.isEmpty {
                            ShareLink(items: urls) { Label("Fotos teilen", systemImage: "square.and.arrow.up") }.tonal()
                        }
                    }
                }
                Text("Alle Berechnungen und Bildbearbeitungen laufen auf dem Gerät.")
                    .font(.caption).foregroundStyle(.secondary).padding(.top, 4)
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .navigationBarHidden(true)
    }

    private func header(_ v: Vehicle, _ est: Estimate?, _ done: Int, _ total: Int) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("ICH VERKAUFE MEIN AUTO").font(.caption.weight(.bold)).tracking(1.5).foregroundStyle(.white.opacity(0.75))
            Text(v.title.isEmpty ? "Dein Auto" : v.title).font(.title.bold()).foregroundStyle(.white)
            HStack {
                if v.regYear > 0 { Pill(text: "EZ \(v.regText)", onGradient: true) }
                if v.mileageKm > 0 { Pill(text: fmtKm(v.mileageKm), onGradient: true) }
                if v.powerKw > 0 { Pill(text: "\(v.ps) PS", onGradient: true) }
            }
            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Inseratspreis").font(.subheadline).foregroundStyle(.white.opacity(0.75))
                    Text(est.map { fmtEuro($0.askPrice) } ?? "–").font(.system(size: 34, weight: .heavy)).foregroundStyle(.white)
                    if let e = est { Text("Schmerzgrenze \(fmtEuro(e.floor))").font(.footnote.weight(.semibold)).foregroundStyle(Brand.amber) }
                }
                Spacer()
                ZStack {
                    Circle().stroke(.white.opacity(0.25), lineWidth: 6)
                    Circle().trim(from: 0, to: total > 0 ? Double(done) / Double(total) : 0)
                        .stroke(Brand.amber, style: StrokeStyle(lineWidth: 6, lineCap: .round)).rotationEffect(.degrees(-90))
                    Text("\(done)/\(total)").font(.caption.bold()).foregroundStyle(.white)
                }.frame(width: 58, height: 58)
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 24).fill(Brand.gradient))
    }
}
