import SwiftUI

func buildAdText(_ v: Vehicle, _ price: Int?) -> String {
    var s = ""
    func line(_ x: String = "") { s += x + "\n" }
    line(v.title.isEmpty ? "Fahrzeug" : v.title)
    line([v.regYear > 0 ? "EZ \(v.regText)" : nil, v.mileageKm > 0 ? fmtKm(v.mileageKm) : nil,
          v.powerKw > 0 ? "\(v.powerKw) kW (\(v.ps) PS)" : nil, v.fuel.label, v.gear.label].compactMap { $0 }.joined(separator: " · "))
    let extra = [v.huMonths > 0 ? "HU noch \(v.huMonths) Monate" : nil, v.owners > 0 ? "\(v.owners). Hand" : nil].compactMap { $0 }
    if !extra.isEmpty { line(extra.joined(separator: " · ")) }
    if let p = price { line("Preis: \(fmtEuro(p)) VB") }
    line()
    let feats = FEATURES.filter { v.features.contains($0) }
    if !feats.isEmpty { line("Ausstattung:"); feats.forEach { line("– " + $0) }; line() }
    line("Zustand: \(v.condition.label) – \(v.condition.hint).")
    if v.defects.isEmpty { line("Keine bekannten Mängel.") }
    else { line("Bekannte Mängel (siehe Fotos):"); v.defects.forEach { line("– " + $0) } }
    if !v.notes.trimmed.isEmpty { line(); line(v.notes) }
    line()
    line("Besichtigung und Probefahrt nach Absprache.")
    s += "Privatverkauf unter Ausschluss jeglicher Sachmängelhaftung."
    return s
}

struct AdView: View {
    @EnvironmentObject var m: AppModel
    @State private var text = ""
    @State private var copied = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                TextEditor(text: $text)
                    .frame(minHeight: 380)
                    .padding(8)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Color(.secondarySystemGroupedBackground)))
                HStack {
                    Button(copied ? "Kopiert ✓" : "Kopieren") { UIPasteboard.general.string = text; copied = true }.primary()
                    Button("Neu erzeugen") { text = buildAdText(m.vehicle, m.estimate()?.askPrice); copied = false }.tonal()
                }
            }.padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Inseratstext")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { ShareLink(item: text) { Image(systemName: "square.and.arrow.up") } } }
        .onAppear { if text.isEmpty { text = buildAdText(m.vehicle, m.estimate()?.askPrice) } }
    }
}

/// Neutrale Vorschau, wie das Inserat ungefähr aussieht (kein Portal-Design)
struct PreviewView: View {
    @EnvironmentObject var m: AppModel
    @State private var page = 0

    var body: some View {
        let v = m.vehicle
        let photos = m.shots.filter { m.hasPhoto($0.id) }
        let est = m.estimate()
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                ZStack(alignment: .bottomTrailing) {
                    if photos.isEmpty {
                        ZStack { Color(.tertiarySystemFill); Label("Noch keine Fotos", systemImage: "camera").foregroundStyle(.secondary) }
                            .frame(height: 260)
                    } else {
                        TabView(selection: $page) {
                            ForEach(Array(photos.enumerated()), id: \.offset) { i, s in
                                Group {
                                    if let img = m.thumb(s.id, 1200) { Image(uiImage: img).resizable().scaledToFill() } else { Color.gray }
                                }
                                .frame(maxWidth: .infinity).frame(height: 260).clipped().tag(i)
                            }
                        }
                        .tabViewStyle(.page(indexDisplayMode: .never))
                        .frame(height: 260)
                        Text("\(page + 1) / \(photos.count)").font(.caption.bold()).foregroundStyle(.white)
                            .padding(.horizontal, 8).padding(.vertical, 4).background(Capsule().fill(.black.opacity(0.55))).padding(10)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 18))

                VStack(alignment: .leading, spacing: 6) {
                    Text(v.title.isEmpty ? "Dein Auto" : v.title).font(.title2.bold())
                    if !v.variant.trimmed.isEmpty { Text(v.variant).foregroundStyle(.secondary) }
                    Text(est.map { fmtEuro($0.askPrice) + " VB" } ?? "Preis VB").font(.title.weight(.heavy)).foregroundStyle(Brand.blue)
                }
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], alignment: .leading, spacing: 10) {
                    fact("calendar", "Erstzulassung", v.regYear > 0 ? v.regText : "–")
                    fact("speedometer", "Kilometer", v.mileageKm > 0 ? fmtKm(v.mileageKm) : "–")
                    fact("bolt", "Leistung", v.powerKw > 0 ? "\(v.powerKw) kW (\(v.ps) PS)" : "–")
                    fact("fuelpump", "Kraftstoff", v.fuel.label)
                    fact("gearshape", "Getriebe", v.gear.label)
                    fact("checkmark.shield", "HU", v.huMonths > 0 ? "noch \(v.huMonths) Mon." : "fällig")
                }
                .padding(14).background(RoundedRectangle(cornerRadius: 16).fill(Color(.secondarySystemGroupedBackground)))

                let feats = FEATURES.filter { v.features.contains($0) }
                if !feats.isEmpty {
                    Text("Ausstattung").font(.headline)
                    FlowLayout(spacing: 6) { ForEach(feats, id: \.self) { Pill(text: $0) } }
                }
                Text("Beschreibung").font(.headline)
                Text(buildAdText(v, est?.askPrice)).font(.subheadline)
                    .padding(14).frame(maxWidth: .infinity, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: 16).fill(Color(.secondarySystemGroupedBackground)))
                Text("Vorschau – so ungefähr sehen Käufer dein Inserat. Das tatsächliche Aussehen hängt vom Portal ab.")
                    .font(.caption).foregroundStyle(.secondary)
            }.padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Inserat-Vorschau")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func fact(_ icon: String, _ k: String, _ v: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon).foregroundStyle(Brand.blue).frame(width: 22)
            VStack(alignment: .leading, spacing: 0) {
                Text(k).font(.caption2).foregroundStyle(.secondary)
                Text(v).font(.subheadline.weight(.semibold))
            }
        }
    }
}
