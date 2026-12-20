import SwiftUI

struct PriceView: View {
    @EnvironmentObject var m: AppModel
    let go: (Route) -> Void
    @StateObject private var checker = EquipmentChecker()
    @State private var confirmClear = false
    @State private var open: IdentURL?
    @State private var zip = ""

    var body: some View {
        let v = m.vehicle
        let comps = m.listings.filter { PriceEstimator.isComparable(v, $0, dist: m.distanceOf($0)) }.sorted { $0.price < $1.price }
        let est = m.estimate()
        let unchecked = comps.filter { (!$0.checked || $0.checkVer < CHECK_VER) && !$0.url.isEmpty }.count
        ScrollView {
            LazyVStack(spacing: 14) {
                if !v.isBasicComplete {
                    SectionCard(title: "Fahrzeugdaten fehlen") {
                        Text("Fehlt: " + v.missingFields().joined(separator: ", ") + ". Ohne diese Angaben kann nicht sinnvoll verglichen werden.")
                    }
                }
                radiusCard(v)
                yearSpanCard(v)
                SectionCard(title: "Vergleichsangebote sammeln") {
                    Text("Öffnet die Portalsuche mit deinen Daten. Dort ggf. Cookie-Banner bestätigen, dann „Seite übernehmen“ oder „Auto“ (blättert bis zu 8 Seiten – mehr Angebote = genauere Ausstattungswerte).")
                        .font(.subheadline)
                    HStack { ForEach(Portal.allCases) { p in Button(p.label) { go(.portal(p)) }.primary() } }
                    let by = Dictionary(grouping: m.listings, by: { $0.source }).mapValues { $0.count }
                    Text("Gesammelt: \(m.listings.count) (" + Portal.allCases.map { "\($0.label) \(by[$0.label] ?? 0)" }.joined(separator: ", ")
                         + ") – vergleichbar: \(comps.count)").font(.footnote).foregroundStyle(.secondary)
                }
                if !comps.isEmpty {
                    SectionCard(title: "Ausstattung der Vergleichsautos") {
                        if checker.running {
                            Text("Prüfe Inserat \(min(checker.done + 1, checker.total)) von \(checker.total) – lese komplette Ausstattungsliste …").font(.subheadline)
                            ProgressView(value: Double(checker.done), total: Double(max(checker.total, 1)))
                            Button("Stopp") { checker.stop() }.tonal()
                        } else if unchecked == 0 {
                            Text("✓ Alle \(comps.count) vergleichbaren Autos geprüft – Ausstattung abgeglichen, Schäden markiert.")
                                .font(.subheadline.weight(.semibold)).foregroundStyle(Brand.teal)
                        } else {
                            Text("\(unchecked) von \(comps.count) Inseraten noch nicht im Detail geprüft.").font(.subheadline)
                            Button("Jetzt prüfen") { checker.run(m, comps) }.primary()
                        }
                    }
                }
                if let e = est { EstimateCard(e: e, ownKm: v.mileageKm, hasFeatures: !v.features.isEmpty) }
                else {
                    SectionCard(title: "Noch keine Schätzung") {
                        Text("Mindestens 3 vergleichbare Angebote nötig (EZ ±\(v.effYearSpan) Jahre, km ±\(v.isClassic ? 60 : 40) %, Leistung ±15 %).")
                    }
                }
                if !comps.isEmpty {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Vergleichbare Angebote (\(comps.count))").font(.headline)
                        Text("Antippen öffnet das Inserat – so kannst du Zustand und Ausstattung selbst vergleichen.")
                            .font(.footnote).foregroundStyle(.secondary)
                        let dmg = comps.filter { !$0.damage.isEmpty }.count
                        if dmg > 0 {
                            Text("⚠ \(dmg) Angebot(e) mit Schadenshinweis – " + (v.condition == .maengel
                                 ? "werden mitgerechnet (dein Auto hat Mängel)." : "nicht im Preis berücksichtigt."))
                                .font(.footnote).foregroundStyle(.red)
                        }
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    ForEach(comps) { l in
                        ListingRow(l: l, own: v.features, dist: m.distanceOf(l))
                            .onTapGesture { if let u = URL(string: l.url), !l.url.isEmpty { open = IdentURL(url: u) } }
                        Divider()
                    }
                }
                Text("Hinweis: Portalpreise sind Angebotspreise, keine Verkaufspreise – überwiegend von Händlern inkl. Gewährleistung. Privat wird meist etwas darunter verkauft; das ist im empfohlenen Preis berücksichtigt.")
                    .font(.footnote).foregroundStyle(.secondary).padding(.vertical, 12)
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .background(alignment: .topLeading) { WebViewHost(engine: checker.engine).frame(width: 2, height: 2).opacity(0.01).allowsHitTesting(false) }
        .navigationTitle("Preis ermitteln")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { confirmClear = true } label: { Image(systemName: "trash") }.disabled(m.listings.isEmpty)
            }
        }
        .confirmationDialog("Alle \(m.listings.count) Angebote löschen?", isPresented: $confirmClear, titleVisibility: .visible) {
            Button("Löschen", role: .destructive) { checker.stop(); m.clearListings() }
        } message: { Text("Sinnvoll, wenn du Fahrzeugdaten stark geändert hast.") }
        .sheet(item: $open) { SafariView(url: $0.url).ignoresSafeArea() }
        .onAppear {
            zip = m.vehicle.homeZip
            Task { await m.resolveZips() }
            // nach dem Sammeln automatisch prüfen
            if comps.contains(where: EquipmentChecker.needsCheck) { checker.run(m, comps) }
        }
        .onDisappear { checker.stop() }
    }

    private func yearSpanCard(_ v: Vehicle) -> some View {
        SectionCard(title: "Baujahr-Spanne") {
            FlowLayout(spacing: 6) {
                ForEach([0, 1, 2, 3, 5, 10, 15], id: \.self) { s in
                    Chip(text: s == 0 ? "Auto (±\(v.autoYearSpan))" : "±\(s) J.", on: (v.yearSpan ?? 0) == s) {
                        m.vehicle.yearSpan = s == 0 ? nil : s
                    }
                }
            }
            Text((v.regYear > 0 ? "Vergleich mit EZ \(v.regYear - v.effYearSpan)–\(v.regYear + v.effYearSpan). " : "")
                 + (v.isClassic ? "Oldtimer: km-Stand zählt weniger (±60 %). " : "")
                 + "Für seltene Fahrzeuge/Oldtimer größere Spanne wählen – das Alter wird im Preis herausgerechnet. Nach Änderung neu sammeln.")
                .font(.footnote).foregroundStyle(.secondary)
        }
    }

    private func radiusCard(_ v: Vehicle) -> some View {
        SectionCard(title: "Umkreis – lokale Marktlage") {
            TextField("Deine PLZ", text: $zip)
                .keyboardType(.numberPad).textFieldStyle(.roundedBorder)
                .onChange(of: zip) { _, z in
                    let c = String(z.digitsOnly.prefix(5))
                    if c != z { zip = c; return }
                    if c.count == 5 || c.isEmpty {
                        m.vehicle.homeZip = c
                        if c.isEmpty { m.vehicle.radiusKm = 0 }
                        Task { await m.resolveZips() }
                    }
                }
            Text(zip.count != 5 ? "Für Entfernung und Umkreis-Suche" : (m.homeGeo == nil ? "Ort wird ermittelt …" : "✓ Ort gefunden"))
                .font(.caption).foregroundStyle(.secondary)
            FlowLayout(spacing: 6) {
                ForEach([50, 100, 200, 0], id: \.self) { r in
                    Chip(text: r == 0 ? "Bundesweit" : "\(r) km", on: v.radiusKm == r) {
                        if r == 0 || zip.count == 5 { m.vehicle.radiusKm = r }
                    }.opacity(r == 0 || zip.count == 5 ? 1 : 0.4)
                }
            }
            Text(v.radiusKm > 0 ? "Portalsuche und Preis nur mit Autos im Umkreis von \(v.radiusKm) km. Nach Änderung neu sammeln."
                                : "Bundesweit – Entfernung wird je Angebot angezeigt.")
                .font(.footnote).foregroundStyle(.secondary)
        }
    }
}

private struct KV: View {
    let k: String, v: String
    var body: some View { HStack(alignment: .top) { Text(k); Spacer(); Text(v).fontWeight(.semibold) }.font(.subheadline) }
}

private struct EstimateCard: View {
    let e: Estimate
    let ownKm: Int
    let hasFeatures: Bool

    var body: some View {
        VStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 8) {
                Text("EMPFOHLENER INSERATSPREIS (VB)").font(.caption.bold()).foregroundStyle(.white.opacity(0.75))
                Text(fmtEuro(e.askPrice)).font(.system(size: 44, weight: .heavy)).foregroundStyle(.white)
                HStack(spacing: 18) {
                    stat("Schmerzgrenze", e.floor); stat("Schnellverkauf", e.quick); stat("Marktniveau", e.market)
                }
                Text("Günstiger als \(100 - e.askPercentile) % der \(e.used.count) Vergleichsangebote")
                    .font(.subheadline.weight(.semibold)).foregroundStyle(Brand.amber)
            }
            .padding(22).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 28).fill(Brand.gradient))

            SectionCard(title: "Ausstattung im Preis") {
                if !hasFeatures {
                    Text("Keine Ausstattung eingetragen – trag sie unter Fahrzeugdaten ein, sie fließt in den Preis ein.").font(.subheadline)
                } else {
                    ForEach(e.equipDetails) { l in
                        KV(k: l.name + (l.market ? "  · Markt (\(l.n))" : "  · Richtwert"),
                           v: (l.euro >= 0 ? "+ " : "− ") + fmtEuro(abs(l.euro)))
                    }
                    Divider()
                    KV(k: "Ausstattung gesamt", v: "+ \(fmtEuro(e.equipEuro)) (" + String(format: "%.1f %%", e.equipOwn * 100) + ")")
                    Text("„Markt“ = aus den gesammelten Angeboten mit/ohne Merkmal berechnet (Zahl = Angebote mit Merkmal). „Richtwert“ = noch zu wenig Angebote; je mehr du sammelst, desto mehr zählt der Markt.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                Text(String(format: "Vergleichsangebote: Ø %.1f %% Ausstattungswert erkannt – wird herausgerechnet.", e.equipAvg * 100))
                    .font(.caption).foregroundStyle(.secondary)
            }
            SectionCard(title: "Marktdaten") {
                KV(k: "Spanne der Angebote (25–75 %)", v: "\(fmtEuro(e.p25)) – \(fmtEuro(e.p75))")
                KV(k: "Median", v: fmtEuro(e.median))
                if let x = e.per10kKm { KV(k: "Preiseffekt je 10.000 km", v: fmtEuro(x)) }
                if let x = e.perYear { KV(k: "Preiseffekt je Jahr", v: fmtEuro(x)) }
                Text(e.method).font(.caption).foregroundStyle(.secondary)
                scatter
            }
        }
    }

    private func stat(_ l: String, _ v: Int) -> some View {
        VStack(alignment: .leading) {
            Text(l).font(.caption2).foregroundStyle(.white.opacity(0.7))
            Text(fmtEuro(v)).font(.subheadline.bold()).foregroundStyle(.white)
        }
    }

    private var scatter: some View {
        let pts = e.used
        let minKm = Double(min(pts.map { $0.km }.min() ?? 0, ownKm)), maxKm = Double(max(pts.map { $0.km }.max() ?? 1, ownKm))
        let minP = Double(min(pts.map { $0.price }.min() ?? 0, e.askPrice)), maxP = Double(max(pts.map { $0.price }.max() ?? 1, e.market))
        return VStack(alignment: .leading, spacing: 4) {
            Text("Preis über km-Stand (orange = dein Auto)").font(.caption.weight(.semibold))
            Canvas { ctx, size in
                let pad = 6.0
                func x(_ km: Double) -> Double { pad + (km - minKm) / max(maxKm - minKm, 1) * (size.width - 2 * pad) }
                func y(_ p: Double) -> Double { size.height - pad - (p - minP) / max(maxP - minP, 1) * (size.height - 2 * pad) }
                var axis = Path()
                axis.move(to: CGPoint(x: pad, y: pad)); axis.addLine(to: CGPoint(x: pad, y: size.height - pad))
                axis.addLine(to: CGPoint(x: size.width - pad, y: size.height - pad))
                ctx.stroke(axis, with: .color(.secondary.opacity(0.6)), lineWidth: 1)
                for p in pts {
                    ctx.fill(Path(ellipseIn: CGRect(x: x(Double(p.km)) - 4, y: y(Double(p.price)) - 4, width: 8, height: 8)),
                             with: .color(Brand.blue.opacity(0.55)))
                }
                let ox = x(Double(ownKm))
                var dl = Path(); dl.move(to: CGPoint(x: ox, y: pad)); dl.addLine(to: CGPoint(x: ox, y: size.height - pad))
                let own = Color(red: 1, green: 0.435, blue: 0)
                ctx.stroke(dl, with: .color(own.opacity(0.5)), style: StrokeStyle(lineWidth: 1.5, dash: [6, 4]))
                ctx.fill(Path(ellipseIn: CGRect(x: ox - 7, y: y(Double(e.askPrice)) - 7, width: 14, height: 14)), with: .color(own))
            }.frame(height: 180)
            HStack { Text(fmtKm(Int(minKm))); Spacer(); Text(fmtKm(Int(maxKm))) }.font(.caption2).foregroundStyle(.secondary)
            Text("\(fmtEuro(Int(minP))) – \(fmtEuro(Int(maxP)))").font(.caption2).foregroundStyle(.secondary)
        }
    }
}

private struct ListingRow: View {
    let l: Listing
    let own: Set<String>
    let dist: Double?

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Group {
                if l.image.isEmpty { ZStack { Color(.tertiarySystemFill); Image(systemName: "car.side").foregroundStyle(.secondary) } }
                else { NetImage(url: l.image) }
            }
            .frame(width: 96, height: 72).clipShape(RoundedRectangle(cornerRadius: 10))
            VStack(alignment: .leading, spacing: 3) {
                Text(l.title.isEmpty ? "(ohne Titel)" : l.title).font(.subheadline.weight(.semibold)).lineLimit(2)
                if !l.damage.isEmpty {
                    Text("⚠ " + l.damage.sorted().joined(separator: ", ")).font(.caption.bold()).foregroundStyle(.white)
                        .padding(.horizontal, 6).padding(.vertical, 2).background(RoundedRectangle(cornerRadius: 6).fill(.red))
                }
                Text(fmtEuro(l.price)).font(.headline).foregroundStyle(Brand.blue)
                Text(meta).font(.caption).foregroundStyle(.secondary)
                if !own.isEmpty && l.checked {
                    let same = own.filter { l.features.contains($0) }.count
                    Text("Ausstattung: \(same) von \(own.count) wie bei dir").font(.caption.weight(.semibold))
                        .foregroundStyle(same * 2 >= own.count ? Brand.teal : .red)
                    let missing = FEATURES.filter { own.contains($0) && !l.features.contains($0) }
                    if !missing.isEmpty { Text("fehlt: " + missing.joined(separator: ", ")).font(.caption2).foregroundStyle(.secondary).lineLimit(2) }
                    let extra = FEATURES.filter { l.features.contains($0) && !own.contains($0) }
                    if !extra.isEmpty { Text("zusätzlich: " + extra.joined(separator: ", ")).font(.caption2).foregroundStyle(Brand.teal).lineLimit(2) }
                } else if !l.checked {
                    Text("Ausstattung wird geprüft …").font(.caption2).foregroundStyle(.secondary)
                } else if !l.features.isEmpty {
                    Text(FEATURES.filter { l.features.contains($0) }.joined(separator: " · ")).font(.caption2).foregroundStyle(Brand.teal).lineLimit(2)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").foregroundStyle(.tertiary)
        }
        .contentShape(Rectangle())
    }

    private var meta: String {
        var p: [String] = []
        if l.regYear > 0 { p.append("EZ " + (l.regMonth > 0 ? String(format: "%02d/", l.regMonth) : "") + "\(l.regYear)") }
        p.append(fmtKm(l.km))
        if l.kw > 0 { p.append("\(l.kw) kW") }
        p.append(l.source)
        if let d = dist { p.append("≈ \(Int(d)) km entfernt") } else if !l.zip.isEmpty { p.append("PLZ \(l.zip)") }
        return p.joined(separator: " · ")
    }
}
