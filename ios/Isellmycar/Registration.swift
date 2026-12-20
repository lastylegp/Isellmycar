import UIKit
import Vision

/// Werte aus der Zulassungsbescheinigung Teil I. Nur Fahrzeugdaten – Halter, Adresse, FIN werden ignoriert.
struct RegData {
    var make: String?, model: String?, regMonth: Int?, regYear: Int?, kw: Int?, fuel: Fuel?
    var isEmpty: Bool { make == nil && model == nil && regYear == nil && kw == nil && fuel == nil }
}

enum Registration {
    private static let MAKES = [
        "MERCEDES-BENZ", "MERCEDES", "VOLKSWAGEN", "VW", "BMW", "AUDI", "OPEL", "FORD", "SKODA", "SEAT", "CUPRA",
        "RENAULT", "PEUGEOT", "CITROEN", "DACIA", "FIAT", "TOYOTA", "HYUNDAI", "KIA", "MAZDA", "NISSAN", "HONDA",
        "VOLVO", "PORSCHE", "MINI", "SMART", "SUZUKI", "MITSUBISHI", "SUBARU", "TESLA", "JEEP", "ALFA ROMEO",
        "LAND ROVER", "JAGUAR", "LEXUS", "DS", "MG", "BYD", "LANCIA", "CHEVROLET", "SSANGYONG", "POLESTAR"
    ]
    private static let ABBR: Set<String> = ["BMW", "VW", "MG", "DS", "BYD", "KIA"]
    private static let MODEL_NAMES = [
        "GOLF", "PASSAT", "POLO", "TIGUAN", "TOURAN", "SHARAN", "TOUAREG", "T-ROC", "T-CROSS", "UP", "ARTEON", "CADDY",
        "ASTRA", "CORSA", "INSIGNIA", "ZAFIRA", "MOKKA", "MERIVA", "VECTRA", "GRANDLAND", "CROSSLAND",
        "FOCUS", "FIESTA", "MONDEO", "KUGA", "PUMA", "C-MAX", "S-MAX", "GALAXY", "TRANSIT",
        "OCTAVIA", "FABIA", "SUPERB", "KODIAQ", "KAROQ", "YETI", "LEON", "IBIZA", "ATECA", "ALHAMBRA",
        "CLIO", "MEGANE", "SCENIC", "CAPTUR", "KADJAR", "TWINGO", "SANDERO", "DUSTER", "LOGAN",
        "YARIS", "COROLLA", "AURIS", "RAV4", "AYGO", "CIVIC", "JAZZ", "CR-V", "QASHQAI", "MICRA", "JUKE",
        "I10", "I20", "I30", "TUCSON", "SANTA FE", "CEED", "SPORTAGE", "PICANTO", "RIO", "SORENTO",
        "MAZDA2", "MAZDA3", "MAZDA6", "CX-5", "CX-3", "MX-5", "SWIFT", "VITARA", "PANDA", "PUNTO", "TIPO", "500",
        "COOPER", "FORTWO", "FORFOUR", "CAYENNE", "MACAN", "BOXSTER", "PANAMERA", "MODEL 3", "MODEL Y",
        "XC60", "XC90", "XC40", "V40", "V60", "V70", "V90", "S60", "S90"
    ]

    /// box: Ursprung oben links, Pixel
    private struct L { let text: String; let box: CGRect }

    static func read(_ image: UIImage) async -> RegData? {
        guard let cg = image.cgImage else { return nil }
        return await Task.detached(priority: .userInitiated) { () -> RegData? in
            let req = VNRecognizeTextRequest()
            req.recognitionLevel = .accurate
            req.usesLanguageCorrection = false
            req.recognitionLanguages = ["de-DE"]
            do { try VNImageRequestHandler(cgImage: cg, orientation: Self.cgOrientation(image.imageOrientation), options: [:]).perform([req]) }
            catch { return nil }
            let W = CGFloat(cg.width), H = CGFloat(cg.height)
            let lines: [L] = (req.results ?? []).compactMap { o in
                guard let s = o.topCandidates(1).first?.string else { return nil }
                let b = o.boundingBox
                return L(text: s.trimmed, box: CGRect(x: b.minX * W, y: (1 - b.maxY) * H, width: b.width * W, height: b.height * H))
            }
            let full = lines.sorted { ($0.box.minY, $0.box.minX) < ($1.box.minY, $1.box.minX) }.map { $0.text }.joined(separator: "\n")
            return parse(lines, full)
        }.value
    }

    private static func cgOrientation(_ o: UIImage.Orientation) -> CGImagePropertyOrientation {
        switch o {
        case .up: return .up; case .down: return .down; case .left: return .left; case .right: return .right
        case .upMirrored: return .upMirrored; case .downMirrored: return .downMirrored
        case .leftMirrored: return .leftMirrored; case .rightMirrored: return .rightMirrored
        @unknown default: return .up
        }
    }

    private static func valueFor(_ lines: [L], _ label: String) -> String? {
        for l in lines {
            let re = RX.get(label, true)
            guard let m = re.firstMatch(in: l.text, range: NSRange(l.text.startIndex..., in: l.text)), m.range.location == 0 else { continue }
            let rest = (l.text as NSString).substring(from: m.range.location + m.range.length)
                .trimmingCharacters(in: CharacterSet(charactersIn: ":. "))
            if rest.count >= 2 { return rest }
            let h = max(l.box.height, 1)
            if let r = lines.filter({ $0.box != l.box && abs($0.box.midY - l.box.midY) < 0.6 * h && $0.box.minX > l.box.maxX - 4 })
                .min(by: { $0.box.minX < $1.box.minX }) { return r.text }
            if let r = lines.filter({ $0.box.minY > l.box.minY + h / 2 && abs($0.box.minX - l.box.minX) < 3 * h })
                .min(by: { $0.box.minY < $1.box.minY }) { return r.text }
        }
        return nil
    }

    private static func cap(_ w: String) -> String { w.prefix(1).uppercased() + w.dropFirst().lowercased() }

    private static func prettyMake(_ s: String) -> String {
        let u = s.uppercased()
        if u.hasPrefix("MERCEDES") { return "Mercedes-Benz" }
        if u == "VOLKSWAGEN" { return "VW" }
        if ABBR.contains(u) { return u }
        return u.components(separatedBy: CharacterSet(charactersIn: " -")).filter { !$0.isEmpty }.map(cap).joined(separator: " ")
    }

    private static func prettyModel(_ s: String) -> String {
        let t = RX.get("\\s{2,}", false).stringByReplacingMatches(in: s.trimmed, range: NSRange(s.trimmed.startIndex..., in: s.trimmed), withTemplate: " ")
        if t.count > 3 && t.allSatisfy({ $0.isLetter || $0 == " " || $0 == "-" }) {
            return t.split(separator: " ").map { cap(String($0)) }.joined(separator: " ")
        }
        return t
    }

    private static func esc(_ s: String) -> String { NSRegularExpression.escapedPattern(for: s) }

    private static func parse(_ lines: [L], _ full: String) -> RegData {
        let up = full.uppercased()
        let d1 = valueFor(lines, "^D\\s?[.,]?\\s?1(?![0-9])")
        var makeRaw: String? = nil
        if let v = d1 { makeRaw = MAKES.first { v.uppercased().contains($0) } ?? ((2...20).contains(v.count) ? v : nil) }
        if makeRaw == nil { makeRaw = MAKES.first { up.matches("\\b\(esc($0))\\b", ci: false) } }
        let make = makeRaw.map(prettyMake)

        var model = valueFor(lines, "^D\\s?[.,]?\\s?3(?![0-9])").flatMap { v -> String? in
            ((1...30).contains(v.count) && !v.lowercased().contains("handelsbez")) ? prettyModel(v) : nil
        }
        if model == nil { model = guessModel(up, make) }

        let dateRe = "(\\d{2})\\.(\\d{2})\\.((?:19|20)\\d{2})"
        var month: Int? = nil, year: Int? = nil
        func take(_ s: String, _ m: NSTextCheckingResult) { month = Int(s.sub(m.range(at: 2))).flatMap { (1...12).contains($0) ? $0 : nil }; year = Int(s.sub(m.range(at: 3))) }
        if let b = valueFor(lines, "^B(?=\\s|$|:)"), let m = b.allMatches(dateRe).first { take(b, m) }
        else if let m = full.allMatches(dateRe).min(by: { a, b in
            func k(_ x: NSTextCheckingResult) -> Int { (Int(full.sub(x.range(at: 3))) ?? 0) * 10000 + (Int(full.sub(x.range(at: 2))) ?? 0) * 100 + (Int(full.sub(x.range(at: 1))) ?? 0) }
            return k(a) < k(b)
        }) { take(full, m) }

        let kw = full.allMatches("(?<!\\d)(\\d{2,3})\\s*/\\s*(\\d{4})(?!\\d)").first { m in
            let rpm = Int(full.sub(m.range(at: 2))) ?? 0, k = Int(full.sub(m.range(at: 1))) ?? 0
            return (1000...9500).contains(rpm) && (20...800).contains(k)
        }.flatMap { Int(full.sub($0.range(at: 1))) }

        let p3 = (valueFor(lines, "^P\\s?[.,]?\\s?3(?![0-9])") ?? "").uppercased() + " " + up
        let fuel: Fuel?
        if p3.matches("HYBR.{0,8}DIESEL|DIESEL.{0,4}/\\s*E", ci: false) { fuel = .hybridD }
        else if p3.matches("HYBR|BENZIN.{0,4}/\\s*E", ci: false) { fuel = .hybridB }
        else if p3.contains("DIESEL") { fuel = .diesel }
        else if p3.matches("FL[ÜU]SSIGGAS|LPG", ci: false) { fuel = .lpg }
        else if p3.matches("ERDGAS|CNG", ci: false) { fuel = .cng }
        else if p3.contains("BENZIN") || p3.contains("SUPER") { fuel = .benzin }
        else if p3.contains("ELEKTR") { fuel = .elektro }
        else { fuel = nil }
        return RegData(make: make, model: model, regMonth: month, regYear: year, kw: kw, fuel: fuel)
    }

    private static func guessModel(_ up: String, _ make: String?) -> String? {
        let m = make?.uppercased() ?? ""
        if m.hasPrefix("BMW") {
            if let g = up.firstGroup("\\b([1-8]\\d{2}(?:XD|XI|SI|CI|CD|I|D|E))\\b", ci: false) { return cap(g) }
            if let g = up.firstGroup("\\b([XZM][1-8])\\b", ci: false) { return g }
        }
        if m.hasPrefix("MERCEDES"), let r = up.allMatches("\\b([ABCEGSV]|CL[AKS]|GL[ABCEKS]|ML|SL[CK]?)\\s?(\\d{3})\\b", ci: false).first {
            return up.sub(r.range(at: 1)) + " " + up.sub(r.range(at: 2))
        }
        if m == "AUDI", let g = up.firstGroup("\\b(A[1-8]|Q[2-8]|TT|RS\\s?\\d|S[1-8])\\b", ci: false) { return g }
        return MODEL_NAMES.first { up.matches("\\b\(esc($0))\\b", ci: false) }.map(prettyModel)
    }
}
