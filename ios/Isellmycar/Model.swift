import Foundation

// MARK: - Grundtypen

enum Fuel: String, Codable, CaseIterable, Identifiable {
    case benzin, diesel, hybridB, hybridD, elektro, lpg, cng
    var id: String { rawValue }
    var label: String {
        switch self {
        case .benzin: return "Benzin"
        case .diesel: return "Diesel"
        case .hybridB: return "Hybrid (Benzin)"
        case .hybridD: return "Hybrid (Diesel)"
        case .elektro: return "Elektro"
        case .lpg: return "Autogas (LPG)"
        case .cng: return "Erdgas (CNG)"
        }
    }
}

enum Gear: String, Codable, CaseIterable, Identifiable {
    case manuell, automatik
    var id: String { rawValue }
    var label: String { self == .manuell ? "Schaltgetriebe" : "Automatik" }
}

enum Condition: String, Codable, CaseIterable, Identifiable {
    case sehrGut, gut, gebraucht, maengel
    var id: String { rawValue }
    var label: String {
        switch self {
        case .sehrGut: return "Sehr gut"
        case .gut: return "Gut"
        case .gebraucht: return "Gebraucht"
        case .maengel: return "Mit Mängeln"
        }
    }
    var factor: Double {
        switch self {
        case .sehrGut: return 1.04
        case .gut: return 1.0
        case .gebraucht: return 0.93
        case .maengel: return 0.82
        }
    }
    var hint: String {
        switch self {
        case .sehrGut: return "gepflegt, kaum Gebrauchsspuren"
        case .gut: return "normale, altersgerechte Gebrauchsspuren"
        case .gebraucht: return "deutliche Gebrauchsspuren, kleinere Macken"
        case .maengel: return "technische Mängel / Reparaturbedarf"
        }
    }
}

let FEATURES = [
    "Navi", "Rückfahrkamera", "Einparkhilfe", "Leder", "Sitzheizung", "Klimaautomatik", "Tempomat",
    "Xenon/LED", "Panoramadach", "Schiebedach", "Anhängerkupplung", "Standheizung", "Alufelgen",
    "Winterräder extra", "Sportpaket", "Head-up-Display", "Scheckheft", "Nichtraucher"
]

func ageYears(month: Int, year: Int) -> Double {
    guard year > 0 else { return 0 }
    let c = Calendar.current.dateComponents([.year, .month], from: Date())
    let m = (1...12).contains(month) ? month : 6
    return (Double(c.year ?? 2026) + (Double(c.month ?? 6) - 0.5) / 12.0) - (Double(year) + (Double(m) - 0.5) / 12.0)
}

struct Vehicle: Codable, Equatable {
    var make = ""
    var model = ""
    var variant = ""
    var regMonth = 0
    var regYear = 0
    var mileageKm = 0
    var powerKw = 0
    var fuel = Fuel.benzin
    var gear = Gear.manuell
    var condition = Condition.gut
    var huMonths = 24
    var owners = 0
    var features: Set<String> = []
    var defects: [String] = []
    var notes = ""
    var homeZip = ""
    var radiusKm = 0
    /// EZ-Spanne ± Jahre; nil/0 = automatisch (±2, ab 25 Jahren ±5). Optional -> alte Speicherstände bleiben lesbar
    var yearSpan: Int? = nil

    var ageYears: Double { Isellmycar.ageYears(month: regMonth, year: regYear) }
    func missingFields() -> [String] {
        var m: [String] = []
        if make.trimmed.isEmpty { m.append("Marke") }
        if model.trimmed.isEmpty { m.append("Modell") }
        if regYear <= 1900 { m.append("Erstzulassung") }
        if mileageKm <= 0 { m.append("km-Stand") }
        return m
    }
    var isBasicComplete: Bool { missingFields().isEmpty }
    var title: String { [make, model, variant].filter { !$0.trimmed.isEmpty }.joined(separator: " ") }
    var regText: String {
        guard regYear > 0 else { return "–" }
        return (1...12).contains(regMonth) ? String(format: "%02d/%d", regMonth, regYear) : "\(regYear)"
    }
    var ps: Int { Int(Double(powerKw) * 1.35962) }
    var isClassic: Bool { ageYears >= 30 }
    var autoYearSpan: Int { ageYears >= 25 ? 5 : 2 }
    var effYearSpan: Int { (yearSpan ?? 0) > 0 ? yearSpan! : autoYearSpan }
    var searchYearSpan: Int { (yearSpan ?? 0) == 0 && effYearSpan == 2 ? 1 : effYearSpan }
    func kmTol(search: Bool) -> Double {
        isClassic ? max(50_000, Double(mileageKm) * (search ? 0.55 : 0.6)) : max(30_000, Double(mileageKm) * (search ? 0.35 : 0.4))
    }
}

struct Listing: Codable, Identifiable, Equatable {
    var source: String
    var title: String
    var price: Int
    var km: Int
    var regMonth: Int
    var regYear: Int
    var kw: Int
    var url: String
    var features: Set<String> = []
    var image = ""
    var checked = false
    var zip = ""
    var damage: Set<String> = []
    var checkVer = 0

    var id: String { key }
    var ageYears: Double { Isellmycar.ageYears(month: regMonth, year: regYear) }

    /// mobile.de nutzt für alle Inserate dieselbe Seite details.html?id=… -> Inserats-ID behalten
    var key: String {
        if url.isEmpty { return "\(source)|\(price)|\(km)|\(regMonth)/\(regYear)" }
        let path = url.components(separatedBy: "?")[0].components(separatedBy: "#")[0]
        if let id = url.firstGroup(#"[?&](?:id|listingId|adId)=([A-Za-z0-9-]+)"#) { return path + "#" + id }
        return path
    }
}

struct Coord: Codable, Equatable { var lat: Double; var lon: Double }

func distanceKm(_ a: Coord, _ b: Coord) -> Double {
    let r = 6371.0
    let dLat = (b.lat - a.lat) * .pi / 180, dLon = (b.lon - a.lon) * .pi / 180
    let h = pow(sin(dLat / 2), 2) + cos(a.lat * .pi / 180) * cos(b.lat * .pi / 180) * pow(sin(dLon / 2), 2)
    return 2 * r * asin(sqrt(h))
}

// MARK: - Formatierung / Regex-Helfer

private let deFormatter: NumberFormatter = {
    let f = NumberFormatter()
    f.locale = Locale(identifier: "de_DE")
    f.numberStyle = .decimal
    f.groupingSeparator = "."
    f.maximumFractionDigits = 0
    return f
}()

func fmtNum(_ v: Int) -> String { deFormatter.string(from: NSNumber(value: v)) ?? "\(v)" }
func fmtEuro(_ v: Int) -> String { fmtNum(v) + " €" }
func fmtKm(_ v: Int) -> String { fmtNum(v) + " km" }

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }

    func rx(_ pattern: String, _ ci: Bool = true) -> NSRegularExpression {
        RX.get(pattern, ci)
    }
    func matches(_ pattern: String, ci: Bool = true) -> Bool {
        RX.get(pattern, ci).firstMatch(in: self, range: NSRange(startIndex..., in: self)) != nil
    }
    /// Erste Gruppe (oder ganzer Treffer, wenn keine Gruppe)
    func firstGroup(_ pattern: String, ci: Bool = true) -> String? {
        guard let m = RX.get(pattern, ci).firstMatch(in: self, range: NSRange(startIndex..., in: self)) else { return nil }
        let r = m.numberOfRanges > 1 ? m.range(at: 1) : m.range
        guard r.location != NSNotFound, let rr = Range(r, in: self) else { return nil }
        return String(self[rr])
    }
    func allMatches(_ pattern: String, ci: Bool = true) -> [NSTextCheckingResult] {
        RX.get(pattern, ci).matches(in: self, range: NSRange(startIndex..., in: self))
    }
    func sub(_ r: NSRange) -> String {
        guard r.location != NSNotFound, let rr = Range(r, in: self) else { return "" }
        return String(self[rr])
    }
    var digitsOnly: String { filter { $0.isNumber } }
}

enum RX {
    private static var cache: [String: NSRegularExpression] = [:]
    private static let lock = NSLock()
    static func get(_ p: String, _ ci: Bool) -> NSRegularExpression {
        lock.lock(); defer { lock.unlock() }
        let k = (ci ? "i:" : "c:") + p
        if let r = cache[k] { return r }
        let r = (try? NSRegularExpression(pattern: p, options: ci ? [.caseInsensitive] : [])) ?? (try! NSRegularExpression(pattern: "(?!)"))
        cache[k] = r
        return r
    }
}

/// Stabiler Hash (FNV-1a) – Swifts hashValue ist pro Start zufällig
func stableHash(_ s: String) -> String {
    var h: UInt32 = 2166136261
    for b in s.utf8 { h ^= UInt32(b); h = h &* 16777619 }
    return String(h, radix: 16)
}

// MARK: - Foto-Katalog

enum Category: String, CaseIterable {
    case aussen = "Außen", innen = "Innenraum", raeder = "Räder & Reifen", technik = "Technik"
    case ausstattung = "Ausstattung", dokumente = "Unterlagen", maengel = "Mängel – ehrlich zeigen"
}

enum Guide { case car34, carSide, carFront, interior, detail, document
    var isCar: Bool { self == .car34 || self == .carSide || self == .carFront }
}

struct Shot: Identifiable, Equatable {
    let id: String
    let cat: Category
    let title: String
    let tip: String
    let guide: Guide
    var required = true
}

enum ShotCatalog {
    static let generalTips = [
        "Licht: bewölkter Tag oder die Stunde vor Sonnenuntergang. Keine pralle Mittagssonne – harte Schatten und Spiegelungen.",
        "Auto gewaschen, Felgen sauber, innen gesaugt, Fußmatten sauber, alles Private raus.",
        "Ruhiger Hintergrund: leerer Parkplatz, Industriegebiet am Sonntag. Keine anderen Autos, Mülltonnen, Menschen.",
        "Alle Außenfotos am selben Ort und zur selben Zeit – wirkt wie vom Profi.",
        "Querformat. Nicht nah ran mit Weitwinkel (verzerrt), lieber zwei Schritte zurück.",
        "Kennzeichen werden automatisch unkenntlich gemacht – trotzdem kurz prüfen.",
        "Mängel offen zeigen: schafft Vertrauen und spart Diskussionen bei der Besichtigung."
    ]

    static let base: [Shot] = [
        Shot(id: "front34l", cat: .aussen, title: "Titelbild: Front ¾ links",
             tip: "Das wichtigste Foto – entscheidet, ob jemand klickt. Aus ca. 1,5 Fahrzeuglängen, Kamera auf Scheinwerferhöhe, Vorderräder leicht zur Kamera eingeschlagen.", guide: .car34),
        Shot(id: "front", cat: .aussen, title: "Front gerade", tip: "Mittig vor dem Auto, Kamera auf Scheinwerferhöhe.", guide: .carFront),
        Shot(id: "side_l", cat: .aussen, title: "Seite links komplett", tip: "Exakt seitlich, Kamera auf Türgriffhöhe. Weit genug weg, damit nichts verzerrt.", guide: .carSide),
        Shot(id: "rear34r", cat: .aussen, title: "Heck ¾ rechts", tip: "Diagonal von hinten rechts, gleiche Höhe und Distanz wie das Titelbild.", guide: .car34),
        Shot(id: "rear", cat: .aussen, title: "Heck gerade", tip: "Mittig hinter dem Auto.", guide: .carFront),
        Shot(id: "side_r", cat: .aussen, title: "Seite rechts komplett", tip: "Exakt seitlich von rechts – Käufer suchen hier nach Parkremplern.", guide: .carSide),
        Shot(id: "cockpit", cat: .innen, title: "Cockpit (durch die Fahrertür)", tip: "Tür ganz auf, aus der Hocke leicht schräg: Lenkrad, Armaturen, Mittelkonsole.", guide: .interior),
        Shot(id: "odo", cat: .innen, title: "Tacho mit km-Stand", tip: "Zündung an, km-Stand gut lesbar, KEINE Warnleuchten.", guide: .detail),
        Shot(id: "dash_rear", cat: .innen, title: "Armaturenbrett von hinten", tip: "Von der Rückbank-Mitte nach vorn.", guide: .interior),
        Shot(id: "seats_front", cat: .innen, title: "Vordersitze (Fahrersitz-Wange!)", tip: "Die Einstiegswange des Fahrersitzes ist das Erste, worauf Käufer achten.", guide: .interior),
        Shot(id: "seats_rear", cat: .innen, title: "Rückbank", tip: "Tür hinten auf, Sitzfläche und Lehnen ganz im Bild.", guide: .interior),
        Shot(id: "center", cat: .innen, title: "Mittelkonsole / Schalthebel", tip: "Sauber machen, dann fotografieren.", guide: .detail, required: false),
        Shot(id: "headliner", cat: .innen, title: "Dachhimmel", tip: "Flecken oder hängender Himmel? Kurz zeigen.", guide: .interior, required: false),
        Shot(id: "trunk", cat: .innen, title: "Kofferraum offen", tip: "Leer räumen, Laderaumabdeckung drin. Von hinten mittig.", guide: .interior),
        Shot(id: "trunk_floor", cat: .innen, title: "Reserverad-Mulde / Pannenset", tip: "Boden hochklappen: trocken, kein Rost.", guide: .detail, required: false),
        Shot(id: "wheel", cat: .raeder, title: "Rad vorne (Felge + Reifen)", tip: "Ventil nach unten, Felge sauber, aus Nabenhöhe.", guide: .detail),
        Shot(id: "tread", cat: .raeder, title: "Reifenprofil", tip: "Profiltiefenmesser oder 1-€-Münze ins Profil.", guide: .detail, required: false),
        Shot(id: "dot", cat: .raeder, title: "DOT-Nummer (Reifenalter)", tip: "4-stellige DOT-Zahl an der Reifenflanke.", guide: .detail, required: false),
        Shot(id: "engine", cat: .technik, title: "Motorraum", tip: "Sauber, aber nicht frisch dampfgestrahlt. Haube ganz offen.", guide: .interior),
        Shot(id: "service_display", cat: .technik, title: "Service-Anzeige / Bordcomputer", tip: "Nächster Service fällig in … – keine Fehlermeldungen.", guide: .detail, required: false),
        Shot(id: "keys", cat: .dokumente, title: "Alle Schlüssel", tip: "Alle vorhandenen Schlüssel nebeneinander.", guide: .detail),
        Shot(id: "hu", cat: .dokumente, title: "HU-/TÜV-Bericht", tip: "Name, Adresse und FIN schwärzen.", guide: .document, required: false),
        Shot(id: "invoices", cat: .dokumente, title: "Rechnungen größerer Arbeiten", tip: "Zahnriemen, Kupplung, Bremsen … Persönliche Daten schwärzen.", guide: .document, required: false)
    ]

    static let featureShots: [String: Shot] = [
        "Navi": Shot(id: "f_navi", cat: .ausstattung, title: "Navi / Infotainment an", tip: "Display an, Karte sichtbar, ohne Spiegelung.", guide: .detail),
        "Rückfahrkamera": Shot(id: "f_cam", cat: .ausstattung, title: "Rückfahrkamera-Bild", tip: "Rückwärtsgang rein (Bremse treten), Display fotografieren.", guide: .detail),
        "Leder": Shot(id: "f_leder", cat: .ausstattung, title: "Lederausstattung Detail", tip: "Nahaufnahme Sitzfläche + Naht.", guide: .detail),
        "Panoramadach": Shot(id: "f_pano", cat: .ausstattung, title: "Panoramadach von innen", tip: "Rollo auf, vom Rücksitz nach oben.", guide: .interior),
        "Schiebedach": Shot(id: "f_sd", cat: .ausstattung, title: "Schiebedach", tip: "Offen fotografieren – zeigt, dass es funktioniert.", guide: .detail),
        "Anhängerkupplung": Shot(id: "f_ahk", cat: .ausstattung, title: "Anhängerkupplung", tip: "Ausgeklappt/montiert, mit Steckdose.", guide: .detail),
        "Standheizung": Shot(id: "f_sh", cat: .ausstattung, title: "Standheizung (Bedienteil)", tip: "Bedienteil oder Fernbedienung.", guide: .detail),
        "Xenon/LED": Shot(id: "f_light", cat: .ausstattung, title: "Scheinwerfer an", tip: "Licht ein, schräg von vorn – am besten in der Dämmerung.", guide: .detail),
        "Winterräder extra": Shot(id: "f_winter", cat: .ausstattung, title: "Zweiter Radsatz", tip: "Alle vier Räder nebeneinander + Profilfoto.", guide: .detail),
        "Sportpaket": Shot(id: "f_sport", cat: .ausstattung, title: "Sportpaket-Details", tip: "Lenkrad, Schürze, Emblem, Sportsitze.", guide: .detail),
        "Head-up-Display": Shot(id: "f_hud", cat: .ausstattung, title: "Head-up-Display", tip: "Aus Fahrerperspektive mit Anzeige.", guide: .interior),
        "Scheckheft": Shot(id: "f_sheft", cat: .dokumente, title: "Serviceheft mit Stempeln", tip: "Aufgeschlagen, Stempel lesbar.", guide: .document)
    ]

    static func defectId(_ t: String) -> String { "defect_" + stableHash(t.trimmed.lowercased()) }

    static func shots(for v: Vehicle) -> [Shot] {
        let feats = FEATURES.filter { v.features.contains($0) }.compactMap { featureShots[$0] }
        var seen = Set<String>()
        let defects = v.defects.filter { !$0.trimmed.isEmpty }.compactMap { d -> Shot? in
            let id = defectId(d)
            guard seen.insert(id).inserted else { return nil }
            return Shot(id: id, cat: .maengel, title: "Mangel: \(d.trimmed)",
                        tip: "Nahaufnahme + ein Foto mit Abstand, damit man sieht, WO der Mangel ist.", guide: .detail)
        }
        return base + feats + defects
    }
}

// MARK: - Ausstattung und Schäden in Inseratstexten

enum Equipment {
    static let table: [(String, Double, String)] = [
        ("Navi", 0.015, "NAVI|NAVIGATION|COMAND|MMI\\s*PLUS|PROFESSIONAL"),
        ("Rückfahrkamera", 0.010, "R[ÜU]CKFAHRKAMERA|KAMERA|\\bRFK\\b|CAMERA|\\b360\\b"),
        ("Einparkhilfe", 0.005, "\\bPDC\\b|EINPARK|PARKTRONIC|PARKPILOT|PARKASSIST"),
        ("Leder", 0.020, "LEDER|LEATHER|NAPPA|DAKOTA|VERNASCA"),
        ("Sitzheizung", 0.005, "\\bSHZ\\b|SITZHEIZ"),
        ("Klimaautomatik", 0.005, "KLIMAAUTOMATIK|CLIMATRONIC|\\d-ZONEN|\\bKLIMAAUT"),
        ("Tempomat", 0.005, "TEMPOMAT|\\bACC\\b|\\bGRA\\b|DISTRONIC"),
        ("Xenon/LED", 0.015, "XENON|MATRIX|LASERLICHT|\\bLED\\b|LED-SCHEINW|VOLL-LED"),
        ("Panoramadach", 0.025, "PANORAMA|\\bPANO\\b"),
        ("Schiebedach", 0.010, "SCHIEBEDACH|\\bSD\\b|GLASDACH"),
        ("Anhängerkupplung", 0.015, "\\bAHK\\b|ANH[ÄA]NGERKUPPLUNG"),
        ("Standheizung", 0.020, "STANDHEIZ"),
        ("Alufelgen", 0.005, "\\bALU\\b|ALUFELG|LM-FELG|\\bLMF\\b|LEICHTMETALL"),
        ("Winterräder extra", 0.015, "WINTERR[ÄA]DER|WINTERREIFEN AUF|8-?FACH"),
        ("Sportpaket", 0.040, "M[ -]?SPORT|M-PAKET|S[ -]LINE|\\bAMG\\b|R[ -]LINE|ST[ -]LINE|\\bGTI\\b|\\bOPC\\b|\\bRS\\b|SPORTPAKET"),
        ("Head-up-Display", 0.010, "HEAD[ -]?UP|\\bHUD\\b"),
        ("Scheckheft", 0.030, "SCHECKHEFT|SERVICEHEFT|LÜCKENLOS"),
        ("Nichtraucher", 0.010, "NICHTRAUCHER")
    ]
    static func prior(_ name: String) -> Double { table.first { $0.0 == name }?.1 ?? 0 }
    static func detect(_ text: String) -> Set<String> {
        Set(table.filter { text.matches($0.2) }.map { $0.0 })
    }
}

enum Damage {
    private static let rules: [(String, String, Bool)] = [
        ("Unfallschaden", "unfallschaden|unfallfahrzeug|unfallwagen|vorschaden|reparierter unfall|unfall\\s*:\\s*ja", false),
        ("Motorschaden", "motorschaden|motor\\s+(?:ist\\s+)?(?:defekt|kaputt)|kolbenfresser|zylinderkopfdichtung\\s+(?:defekt|kaputt)|steuerkette\\s+(?:defekt|gerissen)", false),
        ("Getriebeschaden", "getriebeschaden|getriebe\\s+(?:ist\\s+)?(?:defekt|kaputt)|kupplung\\s+(?:ist\\s+)?(?:defekt|kaputt)", false),
        ("Hagelschaden", "hagelschaden|hagel", false),
        ("Nicht fahrbereit", "nicht\\s+fahrbereit|nicht\\s+fahrtüchtig|nicht\\s+fahrfähig|springt nicht an", true),
        ("Bastler/Export", "bastler|für\\s+export|export\\s*/\\s*händler|händler\\s*/\\s*export|an\\s+händler|ersatzteilspender|teileträger", false),
        ("TÜV abgelaufen", "tüv\\s+(?:ist\\s+)?abgelaufen|hu\\s+abgelaufen|ohne\\s+tüv|kein\\s+tüv|tüv\\s+fällig|ohne\\s+hu\\b", true),
        ("Defekt/Mängel", "\\bdefekt\\b|\\bmängel\\b|\\bbeschädigt\\b|durchgerostet|starker\\s+rost|rostschaden|wasserschaden|elektronikfehler|motorkontrollleuchte", false)
    ]
    private static let negation = "(kein|keine|keinen|keiner|ohne|nicht|frei\\s+von|null)\\W{1,3}(\\w+\\W{1,3}){0,2}$"

    static func detect(_ text: String) -> Set<String> {
        guard !text.isEmpty else { return [] }
        let ns = text as NSString
        var out = Set<String>()
        for (label, pattern, ignoreNeg) in rules {
            for m in text.allMatches(pattern) {
                let start = max(0, m.range.location - 30)
                let before = ns.substring(with: NSRange(location: start, length: m.range.location - start))
                if !ignoreNeg && before.matches(negation) { continue }
                out.insert(label); break
            }
        }
        return out
    }
}
