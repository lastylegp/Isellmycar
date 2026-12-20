package de.quantum.autoverkauf.price

import de.quantum.autoverkauf.data.Damage
import de.quantum.autoverkauf.data.Equipment
import de.quantum.autoverkauf.data.Listing
import org.json.JSONArray
import org.json.JSONTokener

/**
 * Liest Angebotskarten aus der gerade im WebView angezeigten Ergebnisseite.
 * Absichtlich layout-unabhängig: Eine "Karte" ist das kleinste Element, dessen Text einen €-Preis,
 * eine km-Angabe und ein Datum MM/JJJJ enthält. Übersteht so die meisten Redesigns von mobile.de / AutoScout24.
 */
object ListingParser {

    /** Liefert JSON-String: [{t:text, h:href, n:title}, ...] */
    const val EXTRACT_JS = """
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
    var key=h||t;
    if(seen.has(key)) return; seen.add(key);
    var is='', imgs=[].slice.call(box.querySelectorAll('img,source')).concat([].slice.call(card.querySelectorAll('img,source')));
    for(var q=0;q<imgs.length&&!is;q++){
      var m=imgs[q], c=[m.currentSrc,m.src,m.getAttribute('data-src'),m.getAttribute('data-lazy-src'),
        ((m.getAttribute('srcset')||m.getAttribute('data-srcset')||'').split(',')[0]||'').trim().split(' ')[0]];
      for(var z=0;z<c.length;z++){ var u=c[z]; if(u&&u.indexOf('http')===0&&!/\.svg|logo|icon|sprite|placeholder/i.test(u)){ is=u; break; } }
    }
    out.push({t:t, h:h, n:hd?hd.innerText:'', i:is});
  });
  return JSON.stringify(out);
})()
"""

    /**
     * Detailseite eines Inserats: Ausstattungs-/Beschreibungsabschnitt + Titelbild (og:image).
     * Liefert JSON-String {eq, body, img}.
     */
    const val DETAIL_JS = """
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
"""

    /** Klickt auf "nächste Seite", falls vorhanden. Liefert "ok" oder "none". */
    /** Klickt auf "nächste Seite" der Ergebnisliste – Bildergalerien/Karussells werden ausgeschlossen. */
    const val NEXT_JS = """
(function(){
  function bad(e){
    var t=((e.getAttribute('aria-label')||'')+' '+(e.className||'')+' '+(e.getAttribute('data-testid')||'')).toLowerCase();
    if(/bild|image|photo|foto|slide|gallery|galerie|carousel|karussell/.test(t)) return true;
    var p=e.closest('[class*="allery"],[class*="arousel"],[class*="lider"],[class*="mage"],figure,article');
    return !!p;
  }
  var s=['nav[aria-label*="pagin" i] a[rel=next]','a[rel=next]','[class*="agination"] [aria-label*="nächste" i]',
         '[class*="agination"] [aria-label*="weiter" i]','[class*="agination"] [aria-label*="next" i]',
         '[data-testid*="pagination-forward" i]','[data-testid*="pagination"][data-testid*="next" i]',
         'nav [aria-label*="nächste Seite" i]','[aria-label*="nächste Seite" i]','[aria-label*="next page" i]'];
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
"""

    /** Seitenparameter in der URL hochzählen (mobile.de: pageNumber, AutoScout24: page). null = nicht möglich. */
    fun nextPageUrl(url: String?, page: Int): String? {
        if (url.isNullOrBlank()) return null
        val u = android.net.Uri.parse(url)
        val key = when {
            u.host?.contains("mobile.de") == true && u.path?.contains("/fahrzeuge/search") == true -> "pageNumber"
            u.host?.contains("autoscout24") == true && u.path?.startsWith("/lst") == true -> "page"
            else -> return null
        }
        val b = u.buildUpon().clearQuery()
        u.queryParameterNames.filter { it != key }.forEach { n -> u.getQueryParameters(n).forEach { b.appendQueryParameter(n, it) } }
        b.appendQueryParameter(key, page.toString())
        return b.build().toString()
    }

    const val SCROLL_JS = "window.scrollBy(0, Math.round(window.innerHeight*1.5)); document.documentElement.scrollTop + window.innerHeight >= document.documentElement.scrollHeight - 10"

    private const val NUM = """(\d{1,3}(?:[.,\u00A0\u202F]\d{3})+|\d{1,7})"""
    private val priceAfterEuro = Regex("""€\s*$NUM""")
    private val priceBeforeEuro = Regex("""$NUM(?:,-|,00)?\s*€""")
    private val kmRe = Regex("""$NUM\s*km(?![a-zA-Z/])""")
    private val ezRe = Regex("""(?<!\d)(0?[1-9]|1[0-2])/((?:19|20)\d{2})""")
    private val kwRe = Regex("""(\d{2,4})\s*kW""")
    private val monthlyRe = Regex("""(mtl|monat|/\s*mo|rate|month|leasing|finanz)""", RegexOption.IGNORE_CASE)

    private fun num(s: String) = s.filter { it.isDigit() }.toIntOrNull() ?: 0

    data class Raw(val text: String, val href: String, val heading: String, val img: String)

    fun decodeJsResult(raw: String?): List<Raw> {
        if (raw.isNullOrBlank() || raw == "null") return emptyList()
        val s = JSONTokener(raw).nextValue() as? String ?: return emptyList()
        val a = JSONArray(s)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Raw(o.optString("t"), o.optString("h"), o.optString("n"), o.optString("i"))
        }
    }

    fun parseCard(source: String, text: String, href: String, heading: String, img: String = ""): Listing? {
        val t0 = text.replace('\u00A0', ' ')
        // EZ zuerst finden und herausschneiden, damit "10/201286.700 km" nicht als km gelesen wird
        val ez = ezRe.find(t0)
        val t = if (ez != null) t0.replaceRange(ez.range, "\n") else t0
        val prices = buildList {
            for (r in listOf(priceAfterEuro, priceBeforeEuro)) for (m in r.findAll(t)) {
                // nur dieselbe Zeile betrachten (Rate "199 € mtl." soll den Hauptpreis nicht verwerfen)
                val ls = t.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
                val le = t.indexOf('\n', m.range.last).let { if (it < 0) t.length else it }
                val ctx = t.substring(maxOf(ls, m.range.first - 12), minOf(le, m.range.last + 16))
                if (monthlyRe.containsMatchIn(ctx)) continue
                val v = num(m.groupValues[1])
                if (v in 500..2_000_000) add(v)
            }
        }
        // Mehrere Preise (z. B. Streichpreis + neuer Preis): der niedrigste ist der aktuelle Angebotspreis.
        val price = prices.minOrNull() ?: return null
        // Größte km-Angabe = Laufleistung (kleinere wären z. B. Reichweite/Entfernung).
        val km = kmRe.findAll(t).map { num(it.groupValues[1]) }.filter { it in 1..1_500_000 }.maxOrNull() ?: 0
        val month = ez?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val year = ez?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val kw = kwRe.find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val title = heading.ifBlank { t.lineSequence().map { it.trim() }.firstOrNull { it.length > 3 && !it.contains('€') } ?: "" }
            .take(120)
        val zip = Regex("""(?:^|[\s,(]|DE-)(\d{5})\s+[A-ZÄÖÜ][a-zäöüß]""").find(t0)?.groupValues?.get(1) ?: ""
        return Listing(source, title, price, km, month, year, kw, href, Equipment.detect("$heading\n$t0"),
            img.takeIf { it.startsWith("http") } ?: "", zip = zip, damage = Damage.detect("$heading\n$t0"))
    }

    fun parse(source: String, raw: String?): List<Listing> =
        decodeJsResult(raw).mapNotNull { r -> parseCard(source, r.text, r.href, r.heading, r.img) }
}
