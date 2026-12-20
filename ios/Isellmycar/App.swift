import SwiftUI
import CoreLocation

@main
struct IsellmycarApp: App {
    @StateObject private var model = AppModel()
    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(model).tint(Brand.blue)
        }
    }
}

private struct Persisted: Codable {
    var vehicle = Vehicle()
    var listings: [Listing] = []
    var warnings: [String: [String]] = [:]
    var skipped: Set<String> = []
    var geo: [String: Coord] = [:]
    var gallery: [String: String] = [:]   // Foto-ID -> PHAsset localIdentifier
}

@MainActor
final class AppModel: ObservableObject {
    @Published var vehicle: Vehicle { didSet { if vehicle != oldValue { save() } } }
    @Published private(set) var listings: [Listing]
    @Published private(set) var warnings: [String: [String]]
    @Published private(set) var skipped: Set<String>
    @Published private(set) var geo: [String: Coord]
    @Published private(set) var photoVersion = 0
    @Published var busy: String? = nil
    private var gallery: [String: String]

    let anonymizer = Anonymizer()
    private let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    private var stateURL: URL { docs.appendingPathComponent("state.json") }
    private var photoDir: URL { docs.appendingPathComponent("photos", isDirectory: true) }
    private var origDir: URL { docs.appendingPathComponent("originals", isDirectory: true) }

    init() {
        let url = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("state.json")
        let p = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(Persisted.self, from: $0) } ?? Persisted()
        vehicle = p.vehicle; listings = p.listings; warnings = p.warnings; skipped = p.skipped; geo = p.geo; gallery = p.gallery
        for d in [photoDir, origDir] { try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true) }
    }

    private func save() {
        let p = Persisted(vehicle: vehicle, listings: listings, warnings: warnings, skipped: skipped, geo: geo, gallery: gallery)
        if let d = try? JSONEncoder().encode(p) { try? d.write(to: stateURL, options: .atomic) }
    }

    // MARK: Fotos

    var shots: [Shot] { ShotCatalog.shots(for: vehicle) }
    func photoURL(_ id: String) -> URL { photoDir.appendingPathComponent("\(id).jpg") }
    func origURL(_ id: String) -> URL { origDir.appendingPathComponent("\(id).jpg") }
    func hasPhoto(_ id: String) -> Bool { _ = photoVersion; return FileManager.default.fileExists(atPath: photoURL(id).path) }
    func isSkipped(_ id: String) -> Bool { skipped.contains(id) }
    func setSkipped(_ id: String, _ s: Bool) { if s { skipped.insert(id) } else { skipped.remove(id) }; save() }
    func isOpen(_ s: Shot) -> Bool { s.required && !isSkipped(s.id) && !hasPhoto(s.id) }
    func thumb(_ id: String, _ px: Int = 400) -> UIImage? { _ = photoVersion; return Imaging.load(photoURL(id), maxPx: px) }

    func requiredDone() -> (Int, Int) {
        let req = shots.filter { $0.required && !isSkipped($0.id) }
        return (req.filter { hasPhoto($0.id) }.count, req.count)
    }
    func nextMissing(exclude: String? = nil) -> Shot? { shots.first { $0.id != exclude && isOpen($0) } }

    func hints() -> [String] {
        var out: [String] = []
        let s = shots
        if !hasPhoto("front34l") && !isSkipped("front34l") { out.append("Titelbild (Front ¾) fehlt – das entscheidet, ob jemand dein Inserat anklickt.") }
        s.filter { $0.id != "front34l" && isOpen($0) }.forEach { out.append("Fehlt: \($0.title)") }
        s.filter { hasPhoto($0.id) && !(warnings[$0.id] ?? []).isEmpty }.forEach { out.append("\($0.title): \(warnings[$0.id]![0]) Neu aufnehmen?") }
        if !vehicle.isBasicComplete { out.append("Fahrzeugdaten unvollständig – Marke, Modell, EZ und km eintragen.") }
        if vehicle.features.isEmpty { out.append("Ausstattung eintragen – dann schlage ich passende Detailfotos vor (Navi, AHK, Leder …).") }
        if (vehicle.condition == .gebraucht || vehicle.condition == .maengel) && vehicle.defects.isEmpty {
            out.append("Zustand „\(vehicle.condition.label)“, aber keine Mängel eingetragen – Macken einzeln eintragen, dann bekommst du je eine Foto-Aufgabe.")
        }
        let optionalOpen = s.filter { !$0.required && !hasPhoto($0.id) }.count
        if optionalOpen > 0 && !s.contains(where: { isOpen($0) }) {
            out.append("Pflicht erledigt 👍 – noch \(optionalOpen) optionale Fotos möglich (mehr Fotos = mehr Vertrauen).")
        }
        return out
    }

    /// Fertiges (bearbeitetes) Bild speichern, Original für spätere Bearbeitung behalten, in Fotos-Album legen
    func savePhoto(_ id: String, processed: UIImage, original: Data?, warnings w: [String]) {
        if let d = Imaging.jpeg(processed) { try? d.write(to: photoURL(id), options: .atomic) }
        if let o = original { try? o.write(to: origURL(id), options: .atomic) }
        warnings[id] = w
        photoVersion += 1
        save()
        exportToGallery(id)
    }

    func deletePhoto(_ id: String) {
        if let a = gallery.removeValue(forKey: id) { Task { await GalleryExport.removeFromAlbum(a) } }
        try? FileManager.default.removeItem(at: photoURL(id))
        try? FileManager.default.removeItem(at: origURL(id))
        warnings[id] = nil
        photoVersion += 1
        save()
    }

    func exportToGallery(_ id: String) {
        let url = photoURL(id), old = gallery[id]
        Task {
            if let old { await GalleryExport.removeFromAlbum(old) }
            if let new = await GalleryExport.add(url) { gallery[id] = new; save() }
        }
    }

    /// Aufnahme oder Import: Erkennung + Unkenntlichmachen automatisch, danach im Editor nachbearbeitbar
    func autoProcess(_ id: String, data: Data, tilt: Double? = nil) async {
        let car = shots.first { $0.id == id }?.guide.isCar ?? false
        let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("in_\(id).jpg")
        try? data.write(to: tmp)
        let an = anonymizer
        let result: (UIImage, [String])? = await Task.detached(priority: .userInitiated) {
            guard let img = Imaging.load(tmp, maxPx: 3200) else { return nil }
            let det = an.detect(img, carShot: car)
            let out = det.regions.isEmpty ? img : an.apply(img, regions: det.regions, main: det.mainCar)
            return (out, PhotoQuality.analyze(tmp, tilt: tilt, checkTilt: car))
        }.value
        try? FileManager.default.removeItem(at: tmp)
        guard let r = result else { return }
        savePhoto(id, processed: r.0, original: data, warnings: r.1)
    }

    // MARK: Inserate

    func addListings(_ new: [Listing]) -> Int {
        var keys = Set(listings.map { $0.key })
        let add = new.filter { keys.insert($0.key).inserted }
        listings += add
        save()
        return add.count
    }
    func replaceListing(_ l: Listing) {
        if let i = listings.firstIndex(where: { $0.key == l.key }) { listings[i] = l; save() }
    }
    func clearListings() { listings = []; save() }
    func estimate() -> Estimate? { PriceEstimator.estimate(vehicle, listings) { self.distanceOf($0) } }

    // MARK: Umkreis

    var homeGeo: Coord? { vehicle.homeZip.count == 5 ? geo[vehicle.homeZip] : nil }
    func distanceOf(_ l: Listing) -> Double? {
        guard let h = homeGeo, let g = geo[l.zip] else { return nil }
        return distanceKm(h, g)
    }

    /// Fehlende PLZ auflösen (eigene + Anbieter). CLGeocoder ist gedrosselt -> nacheinander, mit Pause.
    func resolveZips() async {
        let need = ([vehicle.homeZip] + listings.map { $0.zip }).filter { $0.count == 5 && geo[$0] == nil }
        var seen = Set<String>()
        let list = need.filter { seen.insert($0).inserted }
        guard !list.isEmpty else { return }
        let g = CLGeocoder()
        for (i, z) in list.prefix(40).enumerated() {
            if let p = try? await g.geocodeAddressString("\(z), Deutschland", in: nil, preferredLocale: Locale(identifier: "de_DE")).first,
               let c = p.location?.coordinate {
                geo[z] = Coord(lat: c.latitude, lon: c.longitude)
            }
            if i % 5 == 4 { save() }
            try? await Task.sleep(nanoseconds: 350_000_000)
        }
        save()
    }
}
