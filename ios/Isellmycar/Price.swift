import Foundation

enum Portal: String, CaseIterable, Identifiable {
    case mobile, as24
    var id: String { rawValue }
    var label: String { self == .mobile ? "mobile.de" : "AutoScout24" }
}

// MARK: - Such-URLs

enum SearchUrls {
    private static let makeAlias: [String: String] = [
        "vw": "volkswagen", "mercedes": "mercedes-benz", "mercedes benz": "mercedes-benz", "mb": "mercedes-benz",
        "alfa": "alfa-romeo", "alfa romeo": "alfa-romeo", "land rover": "land-rover", "range rover": "land-rover"
    ]
    private static let mobileMakeIds: [String: Int] = [
        "bmw": 3500, "volkswagen": 25200, "mercedes-benz": 17200, "audi": 1900, "opel": 19000, "ford": 9000
    ]

    static func slug(_ s: String) -> String {
        var t = s.trimmed.lowercased()
        for (a, b) in [("ä", "ae"), ("ö", "oe"), ("ü", "ue"), ("ß", "ss"), ("é", "e"), ("è", "e"), ("ë", "e"), ("š", "s")] {
            t = t.replacingOccurrences(of: a, with: b)
        }
        t = RX.get("[^a-z0-9]+", false).stringByReplacingMatches(in: t, range: NSRange(t.startIndex..., in: t), withTemplate: "-")
        return t.trimmingCharacters(in: CharacterSet(charactersIn: "-"))
    }
    static func makeSlug(_ m: String) -> String { makeAlias[m.trimmed.lowercased()] ?? slug(m) }

    /// Portale führen Basismodelle: "320i" -> "320", "C 200 CDI" -> "c-200"
    static func modelSlug(_ model: String) -> String {
        let m = model.trimmed
        if let base = m.firstGroup("^(\\d{3})[a-zA-Z]{0,3}$") { return base }
        let stop: Set<String> = ["CDI", "TDI", "TSI", "TFSI", "HDI", "DCI", "CRDI", "D", "I", "E", "AMG", "LINE", "TOURING", "AVANT", "KOMBI"]
        var cut: [String] = []
        for p in m.split(separator: " ").map(String.init) {
            if stop.contains(p.uppercased()) { break }
            cut.append(p)
        }
        return slug(cut.isEmpty ? m : cut.joined(separator: " "))
    }

    static func candidates(_ p: Portal, _ v: Vehicle, home: Coord?) -> [String] {
        let make = v.make.trimmed.isEmpty ? "" : makeSlug(v.make)
        let model = v.model.trimmed.isEmpty ? "" : modelSlug(v.model)
        var out: [String] = []
        switch p {
        case .mobile:
            let fuel = v.fuel == .benzin ? "benzin" : (v.fuel == .diesel ? "diesel" : "")
            let base = "https://suchen.mobile.de/auto/"
            if let id = mobileMakeIds[make] { out.append(mobileSearch(v, id, home)) }
            if !make.isEmpty && !model.isEmpty && !fuel.isEmpty { out.append("\(base)\(make)-\(model)-\(fuel).html") }
            if !make.isEmpty && !model.isEmpty { out.append("\(base)\(make)-\(model).html") }
            if !make.isEmpty && !fuel.isEmpty { out.append("\(base)\(make)-\(fuel).html") }
            if !make.isEmpty { out.append("\(base)\(make).html") }
            out.append("https://suchen.mobile.de/fahrzeuge/search.html?vc=Car")
        case .as24:
            if !make.isEmpty && !model.isEmpty { out.append(autoscout(v, "/\(make)/\(model)", home)) }
            if !make.isEmpty { out.append(autoscout(v, "/\(make)", home)) }
            out.append(autoscout(v, "", home))
            out.append("https://www.autoscout24.de/lst")
        }
        var seen = Set<String>()
        return out.filter { seen.insert($0).inserted }
    }

    private static func mobileSearch(_ v: Vehicle, _ makeId: Int, _ home: Coord?) -> String {
        var q: [URLQueryItem] = [
            .init(name: "isSearchRequest", value: "true"), .init(name: "s", value: "Car"), .init(name: "vc", value: "Car"),
            .init(name: "dam", value: "false"), .init(name: "ms", value: "\(makeId);;;")
        ]
        if v.radiusKm > 0, let h = home {
            q.append(.init(name: "ll", value: String(format: "%.6f,%.6f", h.lat, h.lon)))
            q.append(.init(name: "rd", value: "\(v.radiusKm)"))
            q.append(.init(name: "cn", value: "DE"))
        }
        if v.regYear > 0 { q.append(.init(name: "fr", value: "\(v.regYear - v.searchYearSpan):\(v.regYear + v.searchYearSpan)")) }
        if v.mileageKm > 0 {
            let tol = v.kmTol(search: true)
            q.append(.init(name: "ml", value: "\(max(0, Int(Double(v.mileageKm) - tol))):\(Int(Double(v.mileageKm) + tol))"))
        }
        if v.powerKw > 0 { q.append(.init(name: "pw", value: "\(Int(Double(v.powerKw) * 0.9)):\(Int(Double(v.powerKw) * 1.1))")) }
        let ft: String
        switch v.fuel {
        case .benzin: ft = "PETROL"; case .diesel: ft = "DIESEL"; case .elektro: ft = "ELECTRICITY"
        case .lpg: ft = "LPG"; case .cng: ft = "CNG"; case .hybridB: ft = "HYBRID"; case .hybridD: ft = "HYBRID_DIESEL"
        }
        q.append(.init(name: "ft", value: ft))
        var c = URLComponents(string: "https://suchen.mobile.de/fahrzeuge/search.html")!
        c.queryItems = q
        return c.url!.absoluteString
    }

    private static func autoscout(_ v: Vehicle, _ path: String, _ home: Coord?) -> String {
        var q: [URLQueryItem] = [.init(name: "atype", value: "C"), .init(name: "cy", value: "D")]
        if v.radiusKm > 0 && v.homeZip.count == 5 {
            q.append(.init(name: "zip", value: v.homeZip)); q.append(.init(name: "zipr", value: "\(v.radiusKm)"))
            if let h = home {
                q.append(.init(name: "lat", value: String(format: "%.5f", h.lat)))
                q.append(.init(name: "lon", value: String(format: "%.5f", h.lon)))
            }
        }
        if v.regYear > 0 {
            q.append(.init(name: "fregfrom", value: "\(v.regYear - v.searchYearSpan)")); q.append(.init(name: "fregto", value: "\(v.regYear + v.searchYearSpan)"))
        }
        if v.mileageKm > 0 {
            let tol = v.kmTol(search: true)
            q.append(.init(name: "kmfrom", value: "\(max(0, Int(Double(v.mileageKm) - tol)))"))
            q.append(.init(name: "kmto", value: "\(Int(Double(v.mileageKm) + tol))"))
        }
        if v.powerKw > 0 {
            q.append(.init(name: "powertype", value: "kw"))
            q.append(.init(name: "powerfrom", value: "\(Int(Double(v.powerKw) * 0.9))"))
            q.append(.init(name: "powerto", value: "\(Int(Double(v.powerKw) * 1.1))"))
        }
        let fuel: String
        switch v.fuel {
        case .benzin: fuel = "B"; case .diesel: fuel = "D"; case .elektro: fuel = "E"
        case .hybridB: fuel = "2"; case .hybridD: fuel = "3"; case .lpg: fuel = "L"; case .cng: fuel = "C"
        }
        q.append(.init(name: "fuel", value: fuel))
        q.append(.init(name: "gear", value: v.gear == .automatik ? "A" : "M"))
        var c = URLComponents(string: "https://www.autoscout24.de/lst\(path)")!
        c.queryItems = q
        return c.url!.absoluteString
    }

    /// Seitenparameter hochzählen (mobile.de: pageNumber, AutoScout24: page)
    static func nextPageUrl(_ url: URL?, page: Int) -> URL? {
        guard let url, var c = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return nil }
        let host = c.host ?? "", path = c.path
        let key: String
        if host.contains("mobile.de") && path.contains("/fahrzeuge/search") { key = "pageNumber" }
        else if host.contains("autoscout24") && path.hasPrefix("/lst") { key = "page" }
        else { return nil }
        var q = (c.queryItems ?? []).filter { $0.name != key }
        q.append(.init(name: key, value: "\(page)"))
        c.queryItems = q
        return c.url
    }
}

// MARK: - Auslesen der Trefferseiten

enum ListingParser {
    static let extractJS = #"""
(function(){
  var reP=/€/, reKm=/\d[\d.,\u00a0\u202f]*\s*km(?![a-z])/i, reEz=/\b(0?[1-9]|1[0-2])\/(19|20)\d{2}\b/;
  var els=document.querySelectorAll('article,li,a,div,section');
  var cand=[];
  for(var i=0;i<els.length;i++){
    var t=els[i].innerText;
    if(!t||t.length<20||t.length>2500) continue;
    if(reP.test(t)&&reKm.test(t)&&reEz.test(t)) cand.push(els[i]);
  }
  var set=new Set(cand), notMin=new Set();
  cand.forEach(function(e){ var p=e.parentElement; while(p){ if(set.has(p)) notMin.add(p); p=p.parentElement; } });
  var out=[], seen=new Set();
  cand.forEach(function(e){
    if(notMin.has(e)) return;
    var card=e, a=e.closest('a[href]')||e.querySelector('a[href]');
    for(var k=0;k<4&&!a&&card.parentElement;k++){ card=card.parentElement; a=card.querySelector('a[href]'); }
    var h=a?a.href:'';
    var box=e.closest('article')||card;
    var hd=box.querySelector('h2,h3,h4');
    var tw=document.createTreeWalker(e,NodeFilter.SHOW_TEXT,null), parts=[], nd;
    while((nd=tw.nextNode())){ var x=nd.nodeValue.trim(); if(x) parts.push(x); }
    var t=parts.join('\n');
    var is='', imgs=[].slice.call(box.querySelectorAll('img,source')).concat([].slice.call(card.querySelectorAll('img,source')));
    for(var q=0;q<imgs.length&&!is;q++){
      var m=imgs[q], c=[m.currentSrc,m.src,m.getAttribute('data-src'),m.getAttribute('data-lazy-src'),
        ((m.getAttribute('srcset')||m.getAttribute('data-srcset')||'').split(',')[0]||'').trim().split(' ')[0]];
      for(var z=0;z<c.length;z++){ var u=c[z]; if(u&&u.indexOf('http')===0&&!/\.svg|logo|icon|sprite|placeholder/i.test(u)){ is=u; break; } }
    }
    var key=h||t;
    if(seen.has(key)) return; seen.add(key);
    out.push({t:t, h:h, n:hd?hd.innerText:'', i:is});
  });
  return JSON.stringify(out);
})()
"""#

    static let detailJS = #"""
(function(){
  var parts=[];
  var hs=document.querySelectorAll('h1,h2,h3,h4,h5,dt,[data-testid],[class*="quipment"],[class*="usstattung"]');
  for(var i=0;i<hs.length;i++){
    var h=hs[i], t=((h.innerText||'')+' '+(h.getAttribute('data-testid')||'')+' '+(h.className||'')).slice(0,200);
    if(/ausstattung|equipment|features|beschreibung|description/i.test(t)){
      var s=h.closest('section')||h.parentElement;
      if(s&&s.innerText&&s.innerText.length<12000) parts.push(s.innerText);
    }
  }
  var og=document.querySelector('meta[property="og:image"]');
  var big='';
  if(!og||!og.content){ var im=document.querySelectorAll('img'); var bw=0;
    for(var k=0;k<im.length;k++){ var u=im[k].currentSrc||im[k].src; var w=im[k].naturalWidth||im[k].width;
      if(u&&u.indexOf('http')===0&&w>bw&&!/logo|icon|sprite/i.test(u)){ bw=w; big=u; } } }
  var body=(document.body?document.body.innerText:'');
  var zm=body.match(/DE-(\d{5})\s/)||body.match(/(\d{5})\s+[^\n]{2,60},\s*DE\b/)||body.match(/(?:^|\n)\s*(\d{5})\s+[A-ZÄÖÜ][a-zäöüß]/);
  var zip=zm?zm[1]:'';
  var st=[], sm, sre=/(fahrzeugzustand|zustand|schäden|schaden|unfallschaden|unfallfrei|hauptuntersuchung|hu)\s*[:\n]\s*([^\n]{0,80})/gi;
  while((sm=sre.exec(body))!==null && st.length<20) st.push(sm[1]+': '+sm[2]);
  var cut=body.search(/ähnliche fahrzeuge|ähnliche angebote|das könnte dich|weitere angebote|similar/i);
  if(cut>0) body=body.slice(0,cut);
  return JSON.stringify({eq:parts.join('\n').slice(0,20000), body:body.slice(0,15000), img:(og&&og.content)?og.content:big, zip:zip, state:st.join('\n')});
})()
"""#

    static let nextJS = #"""
(function(){
  function bad(e){
    var t=((e.getAttribute('aria-label')||'')+' '+(e.className||'')+' '+(e.getAttribute('data-testid')||'')).toLowerCase();
    if(/bild|image|photo|foto|slide|gallery|galerie|carousel|karussell/.test(t)) return true;
    return !!e.closest('[class*="allery"],[class*="arousel"],[class*="lider"],[class*="mage"],figure,article');
  }
  var s=['nav[aria-label*="pagin" i] a[rel=next]','a[rel=next]','[class*="agination"] [aria-label*="nächste" i]',
         '[class*="agination"] [aria-label*="weiter" i]','[class*="agination"] [aria-label*="next" i]',
         '[data-testid*="pagination-forward" i]','[aria-label*="nächste Seite" i]','[aria-label*="next page" i]'];
  for(var i=0;i<s.length;i++){
    var l=document.querySelectorAll(s[i]);
    for(var j=0;j<l.length;j++){
      var e=l[j];
      if(e.disabled||e.getAttribute('aria-disabled')==='true'||e.offsetParent===null||bad(e)) continue;
      e.click(); return 'ok';
    }
  }
  return 'none';
})()
"""#

    static let scrollJS = "window.scrollBy(0, Math.round(window.innerHeight*1.5)); (document.documentElement.scrollTop + window.innerHeight >= document.documentElement.scrollHeight - 10) ? 'end' : 'more'"

    static let notFoundJS = "(function(){var t=(document.title+' '+(document.body?document.body.innerText.slice(0,1500):''));return /seite nicht gefunden|seite nicht finden|page not found|\\b404\\b/i.test(t)?'yes':'no';})()"

    private static let NUM = "(\\d{1,3}(?:[.,\\u00A0\\u202F]\\d{3})+|\\d{1,7})"

    private static func num(_ s: String) -> Int { Int(s.digitsOnly) ?? 0 }

    static func parse(source: String, json: String?) -> [Listing] {
        guard let json, let data = json.data(using: .utf8),
              let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return [] }
        return arr.compactMap { o in
            parseCard(source: source, text: o["t"] as? String ?? "", href: o["h"] as? String ?? "",
                      heading: o["n"] as? String ?? "", img: o["i"] as? String ?? "")
        }
    }

    static func parseCard(source: String, text: String, href: String, heading: String, img: String) -> Listing? {
        let t0 = text.replacingOccurrences(of: "\u{00A0}", with: " ")
        let ezRe = "(?<!\\d)(0?[1-9]|1[0-2])/((?:19|20)\\d{2})"
        var month = 0, year = 0
        var t = t0
        if let m = RX.get(ezRe, true).firstMatch(in: t0, range: NSRange(t0.startIndex..., in: t0)) {
            month = Int(t0.sub(m.range(at: 1))) ?? 0
            year = Int(t0.sub(m.range(at: 2))) ?? 0
            t = (t0 as NSString).replacingCharacters(in: m.range, with: "\n")
        }
        let ns = t as NSString
        var prices: [Int] = []
        for p in ["€\\s*" + NUM, NUM + "(?:,-|,00)?\\s*€"] {
            for m in t.allMatches(p) {
                let lineStart = ns.range(of: "\n", options: .backwards, range: NSRange(location: 0, length: m.range.location)).location
                let ls = lineStart == NSNotFound ? 0 : lineStart + 1
                let after = NSRange(location: m.range.location + m.range.length, length: ns.length - m.range.location - m.range.length)
                let le0 = ns.range(of: "\n", range: after).location
                let le = le0 == NSNotFound ? ns.length : le0
                let a = max(ls, m.range.location - 12), b = min(le, m.range.location + m.range.length + 16)
                let ctx = ns.substring(with: NSRange(location: a, length: max(0, b - a)))
                if ctx.matches("(mtl|monat|/\\s*mo|rate|month|leasing|finanz)") { continue }
                let v = num(t.sub(m.range(at: 1)))
                if v >= 500 && v <= 2_000_000 { prices.append(v) }
            }
        }
        guard let price = prices.min() else { return nil }
        let km = t.allMatches(NUM + "\\s*km(?![a-zA-Z/])", ci: false).map { num(t.sub($0.range(at: 1))) }
            .filter { $0 >= 1 && $0 <= 1_500_000 }.max() ?? 0
        let kw = Int(t.firstGroup("(\\d{2,4})\\s*kW", ci: false) ?? "") ?? 0
        let firstLine = t.components(separatedBy: "\n").map { $0.trimmed }.first { $0.count > 3 && !$0.contains("€") } ?? ""
        let title = String((heading.trimmed.isEmpty ? firstLine : heading.trimmed).prefix(120))
        let zip = t0.firstGroup("(?:^|[\\s,(]|DE-)(\\d{5})\\s+[A-ZÄÖÜ][a-zäöüß]", ci: false) ?? ""
        return Listing(source: source, title: title, price: price, km: km, regMonth: month, regYear: year, kw: kw,
                       url: href, features: Equipment.detect(heading + "\n" + t0),
                       image: img.hasPrefix("http") ? img : "", zip: zip, damage: Damage.detect(heading + "\n" + t0))
    }
}

// MARK: - Preisschätzung

struct EquipLine: Identifiable { var id: String { name }; let name: String; let euro: Int; let market: Bool; let n: Int }

struct Estimate {
    let used: [Listing]
    let market: Int, askPrice: Int, floor: Int, quick: Int
    let p25: Int, median: Int, p75: Int
    let method: String
    let per10kKm: Int?, perYear: Int?
    let askPercentile: Int
    let equipOwn: Double, equipAvg: Double, equipEuro: Int
    let equipDetails: [EquipLine]
}

enum PriceEstimator {
    static func isComparable(_ v: Vehicle, _ l: Listing, dist: Double?) -> Bool {
        if v.radiusKm > 0 {
            if let d = dist, d > Double(v.radiusKm) { return false }
            if dist == nil && l.checked && l.zip.isEmpty { return false }
        }
        if l.price <= 0 || l.km <= 0 || l.regYear <= 0 { return false }
        if v.regYear > 0 && abs(l.regYear - v.regYear) > v.effYearSpan { return false }
        if v.mileageKm > 0 && Double(abs(l.km - v.mileageKm)) > v.kmTol(search: false) { return false }
        if v.powerKw > 0 && l.kw > 0 && Double(abs(l.kw - v.powerKw)) > max(10, Double(v.powerKw) * 0.15) { return false }
        if !v.model.trimmed.isEmpty && !l.title.isEmpty {
            let token = SearchUrls.modelSlug(v.model).filter { $0.isLetter || $0.isNumber }.lowercased()
            let t = l.title.lowercased().filter { $0.isLetter || $0.isNumber }
            let series = token.matches("^\\d(er|reihe)$")
            if token.count >= 2 && !series && !t.contains(token) { return false }
        }
        return true
    }

    static func countsForPrice(_ v: Vehicle, _ l: Listing) -> Bool { l.damage.isEmpty || v.condition == .maengel }

    private static func pct(_ s: [Int], _ q: Double) -> Double {
        guard !s.isEmpty else { return 0 }
        let pos = q * Double(s.count - 1), lo = Int(pos), hi = min(lo + 1, s.count - 1)
        return Double(s[lo]) + Double(s[hi] - s[lo]) * (pos - Double(lo))
    }
    private static func r100(_ x: Double) -> Int { Int((x / 100).rounded()) * 100 }
    private static func r10(_ x: Double) -> Int { Int((x / 10).rounded()) * 10 }
    private static func nice(_ x: Double) -> Int { let h = r100(x); return h >= 2000 ? h - 10 : h }
    private static func huFactor(_ m: Int) -> Double { m <= 0 ? 0.92 : (m < 6 ? 0.96 : (m < 12 ? 0.98 : 1.0)) }

    /// price = a + b*(km/10000) + c*age
    private static func ols(_ l: [(price: Double, km: Double, age: Double)]) -> [Double]? {
        var m = Array(repeating: Array(repeating: 0.0, count: 4), count: 3)
        for x in l {
            let r = [1.0, x.km / 10_000, x.age]
            for i in 0..<3 { for j in 0..<3 { m[i][j] += r[i] * r[j] }; m[i][3] += r[i] * x.price }
        }
        for c in 0..<3 {
            var piv = c
            for r in (c + 1)..<3 where abs(m[r][c]) > abs(m[piv][c]) { piv = r }
            if abs(m[piv][c]) < 1e-9 { return nil }
            m.swapAt(c, piv)
            for r in 0..<3 where r != c {
                let f = m[r][c] / m[c][c]
                for k in c...3 { m[r][k] -= f * m[c][k] }
            }
        }
        return (0..<3).map { m[$0][3] / m[$0][$0] }
    }

    static func estimate(_ v: Vehicle, _ all: [Listing], dist: (Listing) -> Double?) -> Estimate? {
        let comps = all.filter { isComparable(v, $0, dist: dist($0)) && countsForPrice(v, $0) }
        guard comps.count >= 3 else { return nil }
        let ps = comps.map { $0.price }.sorted()
        let q1 = pct(ps, 0.25), q3 = pct(ps, 0.75), iqr = q3 - q1
        let used = comps.filter { Double($0.price) >= q1 - 1.5 * iqr && Double($0.price) <= q3 + 1.5 * iqr }
        guard used.count >= 3 else { return nil }
        let up = used.map { $0.price }.sorted()
        let vKm = Double(v.mileageKm > 0 ? v.mileageKm : used.map { $0.km }.reduce(0, +) / used.count)
        let vAge = v.regYear > 0 ? v.ageYears : used.map { $0.ageYears }.reduce(0, +) / Double(used.count)

        // Ausstattungswerte aus dem Markt lernen (mit/ohne-Vergleich nach km+Alter-Bereinigung)
        let raw = used.map { (price: Double($0.price), km: Double($0.km), age: $0.ageYears) }
        let c0 = used.count >= 8 ? ols(raw).flatMap { ($0[1] <= 0 && $0[2] <= 0) ? $0 : nil } : nil
        let med = pct(up, 0.5)
        let ratio: [Double] = used.map { l in
            let exp = c0.map { $0[0] + $0[1] * Double(l.km) / 10_000 + $0[2] * l.ageYears } ?? med
            return Double(l.price) / max(exp, 1)
        }
        func median(_ xs: [Double]) -> Double { let s = xs.sorted(); return s.isEmpty ? 1 : s[s.count / 2] }
        var effect: [String: (Double, Bool, Int)] = [:]
        for (name, prior, _) in Equipment.table {
            let withIdx = used.indices.filter { used[$0].features.contains(name) }
            let withoutIdx = used.indices.filter { !used[$0].features.contains(name) }
            if withIdx.count >= 3 && withoutIdx.count >= 3 {
                let e = min(0.20, max(-0.05, median(withIdx.map { ratio[$0] }) / median(withoutIdx.map { ratio[$0] }) - 1))
                let w = Double(withIdx.count) / (Double(withIdx.count) + 5)
                effect[name] = (w * e + (1 - w) * prior * 0.7, true, withIdx.count)
            } else {
                effect[name] = (prior * 0.7, false, withIdx.count)
            }
        }
        func prem(_ fs: Set<String>) -> Double { min(0.30, max(-0.10, fs.reduce(0) { $0 + (effect[$1]?.0 ?? 0) })) }

        let norm = used.map { (price: Double($0.price) / (1 + prem($0.features)), km: Double($0.km), age: $0.ageYears, kw: $0.kw) }
        let np = norm.map { Int($0.price.rounded()) }.sorted()
        let equipAvg = used.map { prem($0.features) }.reduce(0, +) / Double(used.count)
        let ownEq = prem(v.features)

        var est: Double? = nil
        var method = ""
        var b10k: Int? = nil, bYear: Int? = nil
        if norm.count >= 8, let c = ols(norm.map { (price: $0.price, km: $0.km, age: $0.age) }), c[1] <= 0, c[2] <= 0 {
            est = c[0] + c[1] * vKm / 10_000 + c[2] * vAge
            method = "Regression (km + Alter + Ausstattung) über \(used.count) Angebote"
            b10k = Int(c[1].rounded()); bYear = Int(c[2].rounded())
        }
        if est == nil {
            let near = norm.map { l -> (Double, Double) in
                var d = abs(l.km - vKm) / 20_000 + abs(l.age - vAge)
                if v.powerKw > 0 && l.kw > 0 { d += Double(abs(l.kw - v.powerKw)) / 20 }
                return (l.price, 1 / (1 + d))
            }.sorted { $0.1 > $1.1 }.prefix(7)
            est = near.reduce(0) { $0 + $1.0 * $1.1 } / near.reduce(0) { $0 + $1.1 }
            method = "Ähnlichste \(near.count) von \(used.count) Angeboten (gewichtet, ausstattungsbereinigt)"
        }
        let base = min(max(est ?? med, pct(np, 0.05)), pct(np, 0.95))
        let clamped = base * (1 + ownEq)
        let f = v.condition.factor * huFactor(v.huMonths)
        let ask = nice(clamped * f * 0.97)
        let details = v.features.compactMap { n -> EquipLine? in
            guard let e = effect[n] else { return nil }
            return EquipLine(name: n, euro: r10(base * e.0), market: e.1, n: e.2)
        }.sorted { $0.euro > $1.euro }
        return Estimate(
            used: used, market: r100(clamped), askPrice: ask, floor: r100(clamped * f * 0.90),
            quick: r100(min(pct(up, 0.25), clamped * 0.88) * f),
            p25: r100(pct(up, 0.25)), median: r100(pct(up, 0.5)), p75: r100(pct(up, 0.75)),
            method: method, per10kKm: b10k, perYear: bYear,
            askPercentile: Int((Double(up.filter { $0 <= ask }.count) * 100 / Double(up.count)).rounded()),
            equipOwn: ownEq, equipAvg: equipAvg, equipEuro: r10(base * ownEq), equipDetails: details)
    }
}
