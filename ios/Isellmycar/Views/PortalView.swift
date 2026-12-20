import SwiftUI

struct PortalView: View {
    @EnvironmentObject var m: AppModel
    let portal: Portal
    let done: () -> Void
    @StateObject private var engine = WebEngine()
    @State private var candidates: [String] = []
    @State private var candIdx = 0
    @State private var status = "Cookie-Banner bestätigen, ggf. Filter (EZ, km) im Portal anpassen, dann übernehmen."
    @State private var finished: String?
    @State private var job: Task<Void, Never>?

    var body: some View {
        VStack(spacing: 0) {
            WebViewHost(engine: engine)
            VStack(alignment: .leading, spacing: 8) {
                if engine.loading || job != nil { ProgressView().progressViewStyle(.linear) }
                if let f = finished, job == nil {
                    Text(f).font(.subheadline.weight(.semibold)).foregroundStyle(Brand.teal)
                    Button { done() } label: { Text("Zurück zur Auswertung").frame(maxWidth: .infinity) }.primary()
                } else {
                    Text(status).font(.footnote)
                }
                HStack {
                    if job == nil {
                        Button("Seite übernehmen") { finished = nil; single() }.buttonStyle(PrimaryButtonStyle(tonal: finished != nil))
                        Button("Auto (8 Seiten)") { finished = nil; auto() }.tonal()
                    } else {
                        Button("Stopp") { job?.cancel(); job = nil; status = "Abgebrochen." }.tonal()
                    }
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.bar)
        }
        .navigationTitle(portal.label)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button { engine.web.goBack() } label: { Image(systemName: "chevron.backward.circle") }.disabled(!engine.canGoBack)
                Button { candIdx = 0; if let u = candidates.first { engine.load(u) } } label: { Image(systemName: "arrow.clockwise") }
            }
        }
        .onAppear {
            guard candidates.isEmpty else { return }
            candidates = SearchUrls.candidates(portal, m.vehicle, home: m.homeGeo)
            engine.onFinish = { _ in Task { await checkNotFound() } }
            if let u = candidates.first { engine.load(u) }
        }
        .onDisappear { job?.cancel(); engine.web.stopLoading() }
    }

    /// „Seite nicht gefunden“ -> nächstallgemeinere Such-URL
    private func checkNotFound() async {
        guard candIdx < candidates.count - 1, await engine.eval(ListingParser.notFoundJS) == "yes" else { return }
        candIdx += 1
        status = "Seite gab es nicht – versuche allgemeinere Suche (\(candIdx + 1)/\(candidates.count)) …"
        engine.load(candidates[candIdx])
    }

    private func sleep(_ s: Double) async { try? await Task.sleep(nanoseconds: UInt64(s * 1_000_000_000)) }

    /// Seite durchscrollen (Lazy-Loading), Karten lesen -> (gefunden, neu)
    private func collectPage() async -> (Int, Int) {
        for _ in 0..<10 {
            let end = await engine.eval(ListingParser.scrollJS)
            await sleep(0.45)
            if end == "end" || Task.isCancelled { break }
        }
        let raw = await engine.eval(ListingParser.extractJS)
        let src = portal.label
        let list = await Task.detached { ListingParser.parse(source: src, json: raw) }.value
        return (list.count, m.addListings(list))
    }

    private func single() {
        job = Task {
            let (found, added) = await collectPage()
            status = found == 0 ? "Keine Angebote erkannt – Cookie-Banner/Captcha offen oder keine Treffer?"
                : "\(found) erkannt, \(added) neu · gesamt \(m.listings.count). Weiterblättern und erneut übernehmen."
            if found > 0 { finished = "✓ Seite übernommen – \(found) erkannt, \(added) neu, insgesamt \(m.listings.count)." }
            job = nil
        }
    }

    private func auto() {
        job = Task {
            var pages = 0, total = 0, emptyInRow = 0
            while !Task.isCancelled {
                let (found, added) = await collectPage()
                pages += 1; total += added
                status = "Seite \(pages): \(found) erkannt, \(added) neu …"
                if found == 0 || pages >= 8 { break }
                emptyInRow = added == 0 ? emptyInRow + 1 : 0
                if emptyInRow >= 2 { break }
                if let next = SearchUrls.nextPageUrl(engine.web.url, page: pages + 1) { engine.load(next) }
                else if await engine.eval(ListingParser.nextJS) != "ok" { break }
                await sleep(1.5)
                await engine.waitLoaded()
                await sleep(1.5)
            }
            if !Task.isCancelled {
                status = "Fertig: \(pages) Seite(n), \(total) neue Angebote · gesamt \(m.listings.count)."
                finished = "✓ \(pages >= 8 ? "8 Seiten" : "Alle \(pages) Seite(n)") durchsucht – \(total) neue Angebote, insgesamt \(m.listings.count) gesammelt. Die Ausstattung jedes vergleichbaren Autos wird jetzt in der Auswertung geprüft."
            }
            job = nil
        }
    }
}

/// Prüft vergleichbare Inserate unsichtbar im Hintergrund: Ausstattung, Titelbild, PLZ, Schadenshinweise
let CHECK_VER = 2

@MainActor
final class EquipmentChecker: ObservableObject {
    @Published var running = false
    @Published var done = 0
    @Published var total = 0
    private var task: Task<Void, Never>?
    let engine = WebEngine()

    static func needsCheck(_ l: Listing) -> Bool {
        (!l.checked || l.checkVer < CHECK_VER || l.image.isEmpty || l.zip.isEmpty) && !l.url.isEmpty
    }

    func stop() { task?.cancel(); task = nil; running = false; engine.web.stopLoading() }

    func run(_ m: AppModel, _ targets: [Listing]) {
        let todo = targets.filter(Self.needsCheck)
        guard !todo.isEmpty, task == nil else { return }
        running = true; done = 0; total = todo.count
        task = Task {
            for l in todo {
                if Task.isCancelled { break }
                engine.load(l.url)
                try? await Task.sleep(nanoseconds: 300_000_000)
                await engine.waitLoaded()
                try? await Task.sleep(nanoseconds: 1_200_000_000)
                _ = await engine.eval("window.scrollTo(0, document.body.scrollHeight/2); 'ok'")
                try? await Task.sleep(nanoseconds: 600_000_000)
                let raw = await engine.eval(ListingParser.detailJS)
                let o = raw.flatMap { $0.data(using: .utf8) }.flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
                var u = l
                if let o {
                    let eq = o["eq"] as? String ?? "", body = o["body"] as? String ?? ""
                    let text = eq.count > 200 ? eq : body
                    if !text.isEmpty { u.features = l.features.union(Equipment.detect(text)) }
                    if let img = o["img"] as? String, img.hasPrefix("http") { u.image = img }
                    if let z = o["zip"] as? String, z.count == 5 { u.zip = z }
                    u.damage = l.damage.union(Damage.detect(eq + "\n" + (o["state"] as? String ?? "")))
                    u.checked = true; u.checkVer = CHECK_VER
                }
                m.replaceListing(u)
                done += 1
            }
            running = false
            task = nil
            engine.load("about:blank")
            await m.resolveZips()
        }
    }
}
