package de.quantum.autoverkauf.price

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
    var im=box.querySelector('img')||card.querySelector('img'), is='';
    if(im){ is=im.currentSrc||im.src||im.getAttribute('data-src')||''; if(is.indexOf('data:')===0) is=''; }
    out.push({t:t, h:h, n:hd?hd.innerText:'', i:is});
  });
  return JSON.stringify(out);
})()
"""

    /** Klickt auf "nächste Seite", falls vorhanden. Liefert "ok" oder "none". */
    const val NEXT_JS = """
(function(){
  var s=['a[rel=next]','[aria-label*="nächste" i]','[aria-label*="Weiter" i]','[aria-label*="next" i]',
         '[data-testid*="next" i]','[data-testid*="pagination-forward" i]'];
  for(var i=0;i<s.length;i++){
    var l=document.querySelectorAll(s[i]);
    for(var j=0;j<l.length;j++){
      var e=l[j];
      if(e.disabled||e.getAttribute('aria-disabled')==='true') continue;
      if(e.offsetParent===null) continue;
      e.click(); return 'ok';
    }
  }
  return 'none';
})()
"""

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
        return Listing(source, title, price, km, month, year, kw, href, Equipment.detect("$heading\n$t0"),
            img.takeIf { it.startsWith("http") } ?: "")
    }

    fun parse(source: String, raw: String?): List<Listing> =
        decodeJsResult(raw).mapNotNull { r -> parseCard(source, r.text, r.href, r.heading, r.img) }
}
