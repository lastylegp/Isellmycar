import UIKit
import Vision
import MediaPipeTasksVision

enum RegionKind: String, CaseIterable {
    case plate, sticker, vehicle, manual
    var label: String {
        switch self { case .plate: return "Kennzeichen"; case .sticker: return "Umweltplakette"
        case .vehicle: return "Fremdfahrzeug"; case .manual: return "Manuell" }
    }
    var color: UIColor {
        switch self {
        case .plate: return UIColor(red: 1, green: 0.09, blue: 0.27, alpha: 1)
        case .sticker: return UIColor(red: 0, green: 0.9, blue: 0.46, alpha: 1)
        case .vehicle: return UIColor(red: 0.16, green: 0.47, blue: 1, alpha: 1)
        case .manual: return UIColor(red: 1, green: 0.77, blue: 0, alpha: 1)
        }
    }
}

/// rect normalisiert (0…1), Ursprung oben links
struct Region: Identifiable, Equatable {
    let id: Int
    let kind: RegionKind
    var rect: CGRect
    var enabled = true
}

struct Detection { var regions: [Region]; var mainCar: CGRect? }

/// Alles on-device: Fahrzeuge (MediaPipe EfficientDet-Lite2), Kennzeichen (Vision-Texterkennung + Muster,
/// Fallback helles Rechteck), Umweltplakette (runde grüne Fläche). Anwenden: Verpixeln bzw. Auffüllen aus der Umgebung.
final class Anonymizer {
    private lazy var detector: ObjectDetector? = {
        guard let path = Bundle.main.path(forResource: "efficientdet_lite2", ofType: "tflite") else { return nil }
        let o = ObjectDetectorOptions()
        o.baseOptions.modelAssetPath = path
        o.runningMode = .image
        o.maxResults = 25
        o.scoreThreshold = 0.30
        return try? ObjectDetector(options: o)
    }()
    private let lock = NSLock()
    private static let vehicleClasses: Set<String> = ["car", "truck", "bus", "motorcycle"]

    // MARK: Erkennung

    func detect(_ image: UIImage, carShot: Bool) -> Detection {
        lock.lock(); defer { lock.unlock() }
        guard let cgFull = image.cgImage else { return Detection(regions: [], mainCar: nil) }
        let work = Self.scaled(cgFull, maxSide: 1280) ?? cgFull
        let W = CGFloat(work.width), H = CGFloat(work.height)
        var regions: [Region] = []
        var nid = 0
        func add(_ k: RegionKind, _ r: CGRect) { regions.append(Region(id: nid, kind: k, rect: Self.clamp(r))); nid += 1 }

        var vehicles: [CGRect] = []
        if let det = detector, let mp = try? MPImage(uiImage: UIImage(cgImage: work)), let res = try? det.detect(image: mp) {
            for d in res.detections where Self.vehicleClasses.contains(d.categories.first?.categoryName ?? "") {
                let b = d.boundingBox
                vehicles.append(Self.clamp(CGRect(x: b.minX / W, y: b.minY / H, width: b.width / W, height: b.height / H)))
            }
        }
        let main = vehicles.max { a, b in
            Self.area(a) * (1 - hypot(a.midX - 0.5, a.midY - 0.5)) < Self.area(b) * (1 - hypot(b.midX - 0.5, b.midY - 0.5))
        }
        if carShot, let m = main {
            for v in vehicles where v != m {
                let inside = Self.area(v.intersection(m)) / max(Self.area(v), 1e-6)
                if inside < 0.6 && Self.area(v) > 0.002 { add(.vehicle, v.insetBy(dx: -v.width * 0.04, dy: -v.height * 0.04)) }
            }
        }

        let plates = Self.merge(ocrPlates(work))
        plates.forEach { add(.plate, $0) }

        let grid = HsvGrid(cg: work, maxSide: 640)
        if let m = main, !plates.contains(where: { $0.intersects(m) }), let p = grid?.findPlate(car: m) { add(.plate, p) }
        grid?.findStickers(car: main).forEach { add(.sticker, $0) }
        return Detection(regions: regions, mainCar: main)
    }

    private static let DE = "^[A-ZÄÖÜ]{1,3}[A-Z]{1,2}[0-9]{1,4}[EH]?$"

    static func isPlate(_ raw: String) -> Bool {
        let up = raw.uppercased()
        let t = up.filter { ($0 >= "A" && $0 <= "Z") || ($0 >= "0" && $0 <= "9") || "ÄÖÜ".contains($0) }
        if t.matches(DE, ci: false) { return true }
        if t.hasPrefix("D") && t.count >= 5 && String(t.dropFirst()).matches(DE, ci: false) { return true }
        let groups = up.components(separatedBy: CharacterSet(charactersIn: " -·•:")).filter { !$0.isEmpty }
        let letters = t.filter { $0.isLetter }.count, digits = t.filter { $0.isNumber }.count
        return (5...9).contains(t.count) && letters >= 1 && digits >= 1 && (2...4).contains(groups.count)
            && groups.allSatisfy { g in g.count <= 4 && g.allSatisfy { $0.isLetter || $0.isNumber } }
    }

    private func ocrPlates(_ cg: CGImage) -> [CGRect] {
        let req = VNRecognizeTextRequest()
        req.recognitionLevel = .accurate
        req.usesLanguageCorrection = false
        req.recognitionLanguages = ["de-DE", "en-US"]
        try? VNImageRequestHandler(cgImage: cg, options: [:]).perform([req])
        struct L { var text: String; var box: CGRect }  // normalisiert, oben links
        var lines: [L] = (req.results ?? []).compactMap { o in
            guard let s = o.topCandidates(1).first?.string else { return nil }
            let b = o.boundingBox
            return L(text: s, box: CGRect(x: b.minX, y: 1 - b.maxY, width: b.width, height: b.height))
        }
        lines.sort { $0.box.minX < $1.box.minX }
        var cands = lines
        let aspect = CGFloat(cg.width) / CGFloat(cg.height)  // Breite/Höhe in normierten Einheiten vergleichbar machen
        for i in lines.indices {
            var cur = lines[i]
            for j in (i + 1)..<max(i + 1, lines.count) {
                let n = lines[j]
                let h = (cur.box.height + n.box.height) / 2
                if abs(cur.box.midY - n.box.midY) < 0.5 * h && (n.box.minX - cur.box.maxX) * aspect < 3 * h {
                    cur = L(text: cur.text + " " + n.text, box: cur.box.union(n.box))
                    cands.append(cur)
                }
            }
        }
        return cands.filter { $0.box.width * aspect >= 1.6 * $0.box.height && Self.isPlate($0.text) }.map { c in
            let b = c.box, w = b.width, h = b.height
            return Self.clamp(CGRect(x: b.minX - 0.28 * w - 0.6 * h / aspect, y: b.minY - 0.55 * h,
                                     width: w * 1.38 + 0.9 * h / aspect, height: h * 2.1))
        }
    }

    // MARK: Anwenden

    func apply(_ image: UIImage, regions: [Region], main: CGRect?) -> UIImage {
        guard let cg = image.cgImage, var px = Pixels(cg: cg) else { return image }
        let W = px.w, H = px.h
        func toPx(_ r: CGRect) -> (Int, Int, Int, Int) {
            (max(0, Int(r.minX * CGFloat(W))), max(0, Int(r.minY * CGFloat(H))),
             min(W, Int(r.maxX * CGFloat(W))), min(H, Int(r.maxY * CGFloat(H))))
        }
        let mainPx = main.map { toPx($0) }
        let active = regions.filter { $0.enabled }
        for r in active where r.kind == .vehicle { Self.fill(&px, toPx(r.rect), exclude: mainPx) }
        for r in active where r.kind == .manual {
            let p = toPx(r.rect)
            Self.blur(&px, p, targetW: max(4, (p.2 - p.0) / 25), feather: max(2, min(p.2 - p.0, p.3 - p.1) / 8))
        }
        for r in active where r.kind == .plate || r.kind == .sticker {
            let p = toPx(r.rect)
            Self.blur(&px, p, targetW: 6, feather: max(2, min(p.2 - p.0, p.3 - p.1) / 6))
        }
        guard let out = px.cgImage() else { return image }
        return UIImage(cgImage: out)
    }

    /// Mittelwert-Raster (tw×th) eines Bereichs, Float-RGB
    private static func grid(_ px: Pixels, _ r: (Int, Int, Int, Int), _ tw: Int, _ th: Int) -> [Float] {
        var acc = [Float](repeating: 0, count: tw * th * 3), cnt = [Float](repeating: 0, count: tw * th)
        let w = r.2 - r.0, h = r.3 - r.1
        for y in r.1..<r.3 {
            let gy = min(th - 1, (y - r.1) * th / h)
            for x in r.0..<r.2 {
                let gx = min(tw - 1, (x - r.0) * tw / w)
                let o = (y * px.w + x) * 4, g = gy * tw + gx
                acc[g * 3] += Float(px.data[o]); acc[g * 3 + 1] += Float(px.data[o + 1]); acc[g * 3 + 2] += Float(px.data[o + 2])
                cnt[g] += 1
            }
        }
        for g in 0..<(tw * th) where cnt[g] > 0 { acc[g * 3] /= cnt[g]; acc[g * 3 + 1] /= cnt[g]; acc[g * 3 + 2] /= cnt[g] }
        return acc
    }

    /// bilineare Abfrage im Raster an relativer Position (0…1)
    private static func sample(_ g: [Float], _ tw: Int, _ th: Int, _ fx: Float, _ fy: Float) -> (Float, Float, Float) {
        let x = min(max(fx * Float(tw) - 0.5, 0), Float(tw - 1)), y = min(max(fy * Float(th) - 0.5, 0), Float(th - 1))
        let x0 = Int(x), y0 = Int(y), x1 = min(x0 + 1, tw - 1), y1 = min(y0 + 1, th - 1)
        let ax = x - Float(x0), ay = y - Float(y0)
        func c(_ xx: Int, _ yy: Int, _ k: Int) -> Float { g[(yy * tw + xx) * 3 + k] }
        func m(_ k: Int) -> Float {
            let top = c(x0, y0, k) * (1 - ax) + c(x1, y0, k) * ax
            let bot = c(x0, y1, k) * (1 - ax) + c(x1, y1, k) * ax
            return top * (1 - ay) + bot * ay
        }
        return (m(0), m(1), m(2))
    }

    private static func blur(_ px: inout Pixels, _ r: (Int, Int, Int, Int), targetW: Int, feather: Int) {
        let w = r.2 - r.0, h = r.3 - r.1
        guard w >= 2 && h >= 2 else { return }
        let tw = max(1, min(targetW, w)), th = max(1, tw * h / w)
        let g = grid(px, r, tw, th)
        for y in r.1..<r.3 {
            for x in r.0..<r.2 {
                let d = min(min(x - r.0, r.2 - 1 - x), min(y - r.1, r.3 - 1 - y))
                let a = min(1, Float(d + 1) / Float(max(1, feather)))
                let (cr, cg, cb) = sample(g, tw, th, (Float(x - r.0) + 0.5) / Float(w), (Float(y - r.1) + 0.5) / Float(h))
                let o = (y * px.w + x) * 4
                px.data[o] = UInt8(max(0, min(255, Float(px.data[o]) * (1 - a) + cr * a)))
                px.data[o + 1] = UInt8(max(0, min(255, Float(px.data[o + 1]) * (1 - a) + cg * a)))
                px.data[o + 2] = UInt8(max(0, min(255, Float(px.data[o + 2]) * (1 - a) + cb * a)))
            }
        }
    }

    /// Fremdfahrzeug aus der Umgebung auffüllen (Diffusion auf kleinem Raster), Hauptfahrzeug bleibt unberührt
    private static func fill(_ px: inout Pixels, _ r: (Int, Int, Int, Int), exclude: (Int, Int, Int, Int)?) {
        let margin = max(4, Int(Double(max(r.2 - r.0, r.3 - r.1)) * 0.12))
        let c = (max(0, r.0 - margin), max(0, r.1 - margin), min(px.w, r.2 + margin), min(px.h, r.3 + margin))
        let cw = c.2 - c.0, ch = c.3 - c.1
        guard cw >= 4 && ch >= 4 else { return }
        let s = min(1, 96 / Double(max(cw, ch)))
        let sw = max(8, Int(Double(cw) * s)), sh = max(8, Int(Double(ch) * s))
        var g = grid(px, c, sw, sh)
        func inside(_ gx: Int, _ gy: Int, _ rr: (Int, Int, Int, Int)) -> Bool { gx >= rr.0 && gx < rr.2 && gy >= rr.1 && gy < rr.3 }
        var unknown = [Bool](repeating: false, count: sw * sh)
        var kr: Float = 0, kg: Float = 0, kb: Float = 0, kn: Float = 0
        for y in 0..<sh {
            for x in 0..<sw {
                let gx = c.0 + Int((Double(x) + 0.5) / Double(sw) * Double(cw))
                let gy = c.1 + Int((Double(y) + 0.5) / Double(sh) * Double(ch))
                let u = inside(gx, gy, r) && !(exclude.map { inside(gx, gy, $0) } ?? false)
                let i = y * sw + x
                unknown[i] = u
                if !u { kr += g[i * 3]; kg += g[i * 3 + 1]; kb += g[i * 3 + 2]; kn += 1 }
            }
        }
        guard kn > 0 else { blur(&px, r, targetW: max(4, (r.2 - r.0) / 25), feather: margin); return }
        for i in 0..<(sw * sh) where unknown[i] { g[i * 3] = kr / kn; g[i * 3 + 1] = kg / kn; g[i * 3 + 2] = kb / kn }
        for _ in 0..<400 {
            for y in 0..<sh {
                for x in 0..<sw {
                    let i = y * sw + x
                    guard unknown[i] else { continue }
                    let l = x > 0 ? i - 1 : i, rt = x < sw - 1 ? i + 1 : i, up = y > 0 ? i - sw : i, dn = y < sh - 1 ? i + sw : i
                    for k in 0..<3 { g[i * 3 + k] = (g[l * 3 + k] + g[rt * 3 + k] + g[up * 3 + k] + g[dn * 3 + k]) * 0.25 }
                }
            }
        }
        let feather = max(3, margin / 2)
        var seed: UInt32 = 42
        for y in c.1..<c.3 {
            for x in c.0..<c.2 {
                let dx = max(max(r.0 - x, x - (r.2 - 1)), 0), dy = max(max(r.1 - y, y - (r.3 - 1)), 0)
                var a = 1 - Float(max(dx, dy)) / Float(feather)
                if let e = exclude {
                    let ex = max(max(e.0 - x, x - (e.2 - 1)), 0), ey = max(max(e.1 - y, y - (e.3 - 1)), 0)
                    a *= min(1, Float(max(ex, ey)) / Float(feather))
                }
                guard a > 0 else { continue }
                a = min(1, a)
                seed = seed &* 1664525 &+ 1013904223
                let noise = Float(Int(seed >> 28) - 8) * 0.5
                let (cr, cgc, cb) = sample(g, sw, sh, (Float(x - c.0) + 0.5) / Float(cw), (Float(y - c.1) + 0.5) / Float(ch))
                let o = (y * px.w + x) * 4
                px.data[o] = UInt8(max(0, min(255, Float(px.data[o]) * (1 - a) + (cr + noise) * a)))
                px.data[o + 1] = UInt8(max(0, min(255, Float(px.data[o + 1]) * (1 - a) + (cgc + noise) * a)))
                px.data[o + 2] = UInt8(max(0, min(255, Float(px.data[o + 2]) * (1 - a) + (cb + noise) * a)))
            }
        }
    }

    // MARK: Helfer

    static func scaled(_ cg: CGImage, maxSide: Int) -> CGImage? {
        guard max(cg.width, cg.height) > maxSide else { return cg }
        return Pixels(cg: cg, maxSide: maxSide)?.cgImage()
    }
    static func area(_ r: CGRect) -> CGFloat { r.isNull ? 0 : max(0, r.width) * max(0, r.height) }
    static func clamp(_ r: CGRect) -> CGRect {
        let x0 = min(max(r.minX, 0), 1), y0 = min(max(r.minY, 0), 1), x1 = min(max(r.maxX, 0), 1), y1 = min(max(r.maxY, 0), 1)
        return CGRect(x: x0, y: y0, width: max(0, x1 - x0), height: max(0, y1 - y0))
    }
    static func merge(_ list: [CGRect]) -> [CGRect] {
        var out: [CGRect] = []
        for r in list {
            if let i = out.firstIndex(where: { area($0.intersection(r)) / max(1e-6, min(area($0), area(r))) > 0.3 }) {
                out[i] = out[i].union(r)
            } else { out.append(r) }
        }
        return out
    }
}

/// HSV-Raster für Farb-/Form-Erkennung (Kennzeichen-Fallback, Umweltplakette)
private struct HsvGrid {
    let w: Int, h: Int
    var hue: [Float], sat: [Float], val: [Float]

    init?(cg: CGImage, maxSide: Int) {
        guard let px = Pixels(cg: cg, maxSide: maxSide) else { return nil }
        w = px.w; h = px.h
        let n = w * h
        hue = [Float](repeating: 0, count: n); sat = hue; val = hue
        for i in 0..<n {
            let r = Float(px.data[i * 4]) / 255, g = Float(px.data[i * 4 + 1]) / 255, b = Float(px.data[i * 4 + 2]) / 255
            let mx = max(r, g, b), mn = min(r, g, b), d = mx - mn
            var hh: Float = 0
            if d > 0 {
                if mx == r { hh = 60 * ((g - b) / d).truncatingRemainder(dividingBy: 6) }
                else if mx == g { hh = 60 * ((b - r) / d + 2) }
                else { hh = 60 * ((r - g) / d + 4) }
            }
            if hh < 0 { hh += 360 }
            hue[i] = hh; sat[i] = mx == 0 ? 0 : d / mx; val[i] = mx
        }
    }

    struct Comp { var x0, y0, x1, y1, n: Int
        var bw: Int { x1 - x0 + 1 }; var bh: Int { y1 - y0 + 1 }
        var fill: Float { Float(n) / Float(bw * bh) }
    }

    func roi(_ r: CGRect) -> (Int, Int, Int, Int) {
        (min(max(Int(r.minX * CGFloat(w)), 0), w - 1), min(max(Int(r.minY * CGFloat(h)), 0), h - 1),
         min(max(Int(r.maxX * CGFloat(w)), 1), w), min(max(Int(r.maxY * CGFloat(h)), 1), h))
    }

    func components(_ r: (Int, Int, Int, Int), _ test: (Int) -> Bool) -> [Comp] {
        var seen = [Bool](repeating: false, count: w * h)
        var q = [Int](repeating: 0, count: w * h)
        var out: [Comp] = []
        guard r.0 < r.2 && r.1 < r.3 else { return [] }
        for y in r.1..<r.3 {
            for x in r.0..<r.2 {
                let i = y * w + x
                if seen[i] || !test(i) { continue }
                var head = 0, tail = 0
                q[tail] = i; tail += 1; seen[i] = true
                var c = Comp(x0: x, y0: y, x1: x, y1: y, n: 0)
                while head < tail {
                    let p = q[head]; head += 1
                    let cx = p % w, cy = p / w
                    c.x0 = min(c.x0, cx); c.x1 = max(c.x1, cx); c.y0 = min(c.y0, cy); c.y1 = max(c.y1, cy)
                    for nb in [cx > r.0 ? p - 1 : -1, cx < r.2 - 1 ? p + 1 : -1, cy > r.1 ? p - w : -1, cy < r.3 - 1 ? p + w : -1]
                    where nb >= 0 && !seen[nb] && test(nb) {
                        seen[nb] = true; q[tail] = nb; tail += 1
                    }
                }
                c.n = tail
                out.append(c)
            }
        }
        return out
    }

    func norm(_ c: Comp, grow: Float) -> CGRect {
        let gx = Float(c.bw) * grow, gy = Float(c.bh) * grow
        return Anonymizer.clamp(CGRect(x: CGFloat((Float(c.x0) - gx) / Float(w)), y: CGFloat((Float(c.y0) - gy) / Float(h)),
                                       width: CGFloat((Float(c.bw) + 2 * gx) / Float(w)), height: CGFloat((Float(c.bh) + 2 * gy) / Float(h))))
    }

    func findPlate(car: CGRect) -> CGRect? {
        let lower = CGRect(x: car.minX, y: car.minY + car.height * 0.45, width: car.width, height: car.height * 0.55)
        let r = roi(lower)
        let carW = Float(r.2 - r.0)
        let comps = components(r) { i in (sat[i] < 0.25 && val[i] > 0.62) || (hue[i] >= 40 && hue[i] <= 62 && sat[i] > 0.45 && val[i] > 0.55) }
        let ok = comps.filter { c in
            let ar = Float(c.bw) / Float(c.bh)
            return ar >= 2 && ar <= 6.5 && c.fill >= 0.5 && Float(c.bw) >= carW * 0.06 && Float(c.bw) <= carW * 0.5 && c.bh >= 3
                && (0.04...0.5).contains(darkRatio(c))
        }
        return ok.max { a, b in
            a.fill * (1 - abs(Float(a.bw) / Float(a.bh) - 4.5) / 4.5) < b.fill * (1 - abs(Float(b.bw) / Float(b.bh) - 4.5) / 4.5)
        }.map { norm($0, grow: 0.15) }
    }

    private func darkRatio(_ c: Comp) -> Float {
        var d = 0
        for y in c.y0...c.y1 { for x in c.x0...c.x1 where val[y * w + x] < 0.35 { d += 1 } }
        return Float(d) / Float(c.bw * c.bh)
    }

    func findStickers(car: CGRect?) -> [CGRect] {
        let area = car.map { CGRect(x: $0.minX, y: $0.minY, width: $0.width, height: $0.height * 0.65) } ?? CGRect(x: 0, y: 0, width: 1, height: 1)
        let maxD: Float = car != nil ? 0.08 : 0.35
        return components(roi(area)) { i in hue[i] >= 75 && hue[i] <= 165 && sat[i] > 0.35 && val[i] > 0.25 }
            .filter { c in
                let ar = Float(c.bw) / Float(c.bh), d = Float(max(c.bw, c.bh)) / Float(w)
                return c.bw >= 3 && c.bh >= 3 && ar >= 0.7 && ar <= 1.43 && c.fill >= 0.55 && c.fill <= 0.95 && d >= 0.006 && d <= maxD
            }
            .sorted { $0.n > $1.n }.prefix(3).map { norm($0, grow: 0.2) }
    }
}
