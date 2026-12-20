package de.quantum.autoverkauf.price

import de.quantum.autoverkauf.data.Equipment
import de.quantum.autoverkauf.data.Listing
import de.quantum.autoverkauf.data.Vehicle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class Estimate(
    val used: List<Listing>,
    val market: Int,      // geschätztes Angebotsniveau für exakt dieses Auto
    val askPrice: Int,    // empfohlener Inseratspreis (privat)
    val floor: Int,       // Verhandlungs-Untergrenze
    val quick: Int,       // Schnellverkauf
    val p25: Int, val median: Int, val p75: Int,
    val method: String,
    val per10kKm: Int?,   // Preisänderung je 10.000 km (negativ)
    val perYear: Int?,    // Preisänderung je Jahr Alter (negativ)
    val askPercentile: Int,
    val equipOwn: Double,          // Ausstattungsaufschlag eigenes Auto (wirksam)
    val equipAvg: Double,          // Ø erkannter Aufschlag der Vergleichsangebote
    val equipEuro: Int,            // Effekt der Ausstattung in €
    val equipDetails: List<Pair<String, Int>> // Merkmal -> € (eigenes Auto)
)

object PriceEstimator {

    fun isComparable(v: Vehicle, l: Listing): Boolean {
        if (l.price <= 0 || l.km <= 0 || l.regYear <= 0) return false
        if (v.regYear > 0 && abs(l.regYear - v.regYear) > 2) return false
        if (v.mileageKm > 0) {
            val tol = max(30_000.0, v.mileageKm * 0.4)
            if (abs(l.km - v.mileageKm) > tol) return false
        }
        if (v.powerKw > 0 && l.kw > 0 && abs(l.kw - v.powerKw) > max(10.0, v.powerKw * 0.15)) return false
        return true
    }

    private fun pct(sorted: List<Int>, q: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val pos = q * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
    }

    private fun huFactor(months: Int) = when {
        months <= 0 -> 0.92
        months < 6 -> 0.96
        months < 12 -> 0.98
        else -> 1.0
    }

    private fun round100(x: Double) = (x / 100.0).roundToInt() * 100
    private fun round10(x: Double) = (x / 10.0).roundToInt() * 10
    private fun nice(x: Double): Int {
        val h = round100(x)
        return if (h >= 2000) h - 10 else h
    }

    /** OLS: price = a + b*(km/10000) + c*age. Liefert (a,b,c) oder null. */
    private fun ols(l: List<Listing>): DoubleArray? {
        val m = Array(3) { DoubleArray(4) }
        for (x in l) {
            val r = doubleArrayOf(1.0, x.km / 10_000.0, x.ageYears)
            for (i in 0..2) {
                for (j in 0..2) m[i][j] += r[i] * r[j]
                m[i][3] += r[i] * x.price
            }
        }
        for (c in 0..2) {
            var piv = c
            for (r in c + 1..2) if (abs(m[r][c]) > abs(m[piv][c])) piv = r
            if (abs(m[piv][c]) < 1e-9) return null
            val tmp = m[c]; m[c] = m[piv]; m[piv] = tmp
            for (r in 0..2) if (r != c) {
                val f = m[r][c] / m[c][c]
                for (k in c..3) m[r][k] -= f * m[c][k]
            }
        }
        return DoubleArray(3) { m[it][3] / m[it][it] }
    }

    fun estimate(v: Vehicle, all: List<Listing>): Estimate? {
        val comps = all.filter { isComparable(v, it) }
        if (comps.size < 3) return null
        val ps = comps.map { it.price }.sorted()
        val q1 = pct(ps, 0.25); val q3 = pct(ps, 0.75); val iqr = q3 - q1
        val used = comps.filter { it.price >= q1 - 1.5 * iqr && it.price <= q3 + 1.5 * iqr }
        if (used.size < 3) return null
        val up = used.map { it.price }.sorted()
        // Ausstattung herausrechnen: Preise auf Grundausstattung normieren
        val norm = used.map { it.copy(price = (it.price / (1.0 + Equipment.premium(it.features))).roundToInt()) }
        val np = norm.map { it.price }.sorted()
        val equipAvg = used.map { Equipment.premium(it.features) }.average()
        // Inseratstexte zeigen nur Highlights -> eigene Ausstattung nur zu 70 % ansetzen (Erkennungslücke ausgleichen)
        val ownRaw = Equipment.premium(v.features)

        val vKm = if (v.mileageKm > 0) v.mileageKm else used.map { it.km }.average().toInt()
        val vAge = if (v.regYear > 0) v.ageYears else used.map { it.ageYears }.average()

        var est: Double? = null
        var method = ""
        var b10k: Int? = null
        var bYear: Int? = null
        val ownEq = ownRaw * 0.7
        if (norm.size >= 8) {
            val c = ols(norm)
            if (c != null && c[1] <= 0 && c[2] <= 0) {
                est = c[0] + c[1] * vKm / 10_000.0 + c[2] * vAge
                method = "Regression (km + Alter + Ausstattung) über ${used.size} Angebote"
                b10k = c[1].roundToInt(); bYear = c[2].roundToInt()
            }
        }
        if (est == null) {
            // gewichteter Mittelwert der ähnlichsten Angebote
            val near = norm.map { l ->
                val d = abs(l.km - vKm) / 20_000.0 + abs(l.ageYears - vAge) / 1.0 +
                        (if (v.powerKw > 0 && l.kw > 0) abs(l.kw - v.powerKw) / 20.0 else 0.0)
                l to 1.0 / (1.0 + d)
            }.sortedByDescending { it.second }.take(7)
            est = near.sumOf { it.first.price * it.second } / near.sumOf { it.second }
            method = "Ähnlichste ${near.size} von ${used.size} Angeboten (gewichtet, ausstattungsbereinigt)"
        }
        val base = est.coerceIn(pct(np, 0.05), pct(np, 0.95))
        val clamped = base * (1.0 + ownEq)
        val f = v.condition.factor * huFactor(v.huMonths)
        val market = round100(clamped)
        // Angebote sind überwiegend Händlerpreise inkl. Gewährleistung -> privat etwas darunter ansetzen.
        val ask = nice(clamped * f * 0.97)
        val floor = round100(clamped * f * 0.90)
        val quick = round100(minOf(pct(up, 0.25), clamped * 0.88) * f)
        val askPct = (up.count { it <= ask } * 100.0 / up.size).roundToInt()
        return Estimate(
            used, market, ask, floor, quick,
            round100(pct(up, 0.25)), round100(pct(up, 0.5)), round100(pct(up, 0.75)),
            method, b10k, bYear, askPct,
            ownEq, equipAvg, round10(base * ownEq),
            v.features.mapNotNull { f -> Equipment.table[f]?.let { f to round10(base * it.first * 0.7) } }
                .sortedByDescending { it.second }
        )
    }
}
