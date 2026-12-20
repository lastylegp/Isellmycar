import UIKit
import ImageIO

/// RGBA8-Pixelpuffer (Ursprung oben links)
struct Pixels {
    var w: Int
    var h: Int
    var data: [UInt8]

    init(w: Int, h: Int) { self.w = w; self.h = h; data = [UInt8](repeating: 255, count: w * h * 4) }

    init?(cg: CGImage, maxSide: Int? = nil) {
        var W = cg.width, H = cg.height
        if let m = maxSide, max(W, H) > m {
            let s = Double(m) / Double(max(W, H))
            W = max(1, Int(Double(W) * s)); H = max(1, Int(Double(H) * s))
        }
        w = W; h = H
        data = [UInt8](repeating: 0, count: W * H * 4)
        let ok: Bool = data.withUnsafeMutableBytes { p in
            guard let ctx = CGContext(data: p.baseAddress, width: W, height: H, bitsPerComponent: 8, bytesPerRow: W * 4,
                                      space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            ctx.interpolationQuality = .high
            ctx.draw(cg, in: CGRect(x: 0, y: 0, width: W, height: H))
            return true
        }
        if !ok { return nil }
    }

    func cgImage() -> CGImage? {
        var copy = data
        return copy.withUnsafeMutableBytes { p -> CGImage? in
            guard let ctx = CGContext(data: p.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                      space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
            return ctx.makeImage()
        }
    }
}

enum Imaging {
    /// Lädt ein Bild orientierungsrichtig und höchstens maxPx groß (lange Seite)
    static func load(_ url: URL, maxPx: Int) -> UIImage? {
        guard let src = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
        let opts: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPx,
            kCGImageSourceShouldCacheImmediately: true
        ]
        guard let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary) else { return nil }
        return UIImage(cgImage: cg)
    }

    /// JPEG ohne Metadaten (kein GPS)
    static func jpeg(_ img: UIImage, quality: CGFloat = 0.92) -> Data? { img.jpegData(compressionQuality: quality) }
}

/// Bildprüfung: Helligkeit, Überbelichtung, Schärfe (Laplace-Varianz), Neigung
enum PhotoQuality {
    static func analyze(_ url: URL, tilt: Double?, checkTilt: Bool) -> [String] {
        guard let img = Imaging.load(url, maxPx: 480), let cg = img.cgImage, let px = Pixels(cg: cg) else { return [] }
        let n = px.w * px.h
        var g = [Int](repeating: 0, count: n)
        var sum = 0, hi = 0, lo = 0
        for i in 0..<n {
            let o = i * 4
            let v = (Int(px.data[o]) * 299 + Int(px.data[o + 1]) * 587 + Int(px.data[o + 2]) * 114) / 1000
            g[i] = v; sum += v
            if v >= 250 { hi += 1 }; if v <= 8 { lo += 1 }
        }
        let mean = Double(sum) / Double(n)
        var ls = 0.0, ls2 = 0.0, cnt = 0.0
        if px.w > 2 && px.h > 2 {
            for y in 1..<(px.h - 1) {
                for x in 1..<(px.w - 1) {
                    let i = y * px.w + x
                    let l = Double(g[i - 1] + g[i + 1] + g[i - px.w] + g[i + px.w] - 4 * g[i])
                    ls += l; ls2 += l * l; cnt += 1
                }
            }
        }
        let lapVar = cnt > 0 ? ls2 / cnt - (ls / cnt) * (ls / cnt) : 0
        var out: [String] = []
        if mean < 70 { out.append("Zu dunkel – mehr Licht oder anderen Standort wählen.") }
        if mean > 200 { out.append("Zu hell / überstrahlt.") }
        if Double(hi) * 100 / Double(n) > 12 { out.append("Große überbelichtete Flächen (Gegenlicht/Spiegelung?).") }
        if Double(lo) * 100 / Double(n) > 25 { out.append("Große schwarze Flächen – Details saufen ab.") }
        if lapVar < 35 { out.append("Unscharf oder verwackelt – ruhig halten.") }
        if checkTilt, let t = tilt, abs(t) > 3 { out.append(String(format: "Kamera schief (%.1f°) – Auto wirkt gekippt.", abs(t))) }
        return out
    }
}
