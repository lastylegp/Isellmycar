package de.quantum.autoverkauf.price

import android.net.Uri
import de.quantum.autoverkauf.data.Fuel
import de.quantum.autoverkauf.data.Gear
import de.quantum.autoverkauf.data.Vehicle
import kotlin.math.roundToInt

enum class Portal(val label: String) { MOBILE("mobile.de"), AS24("AutoScout24") }

/**
 * Baut Einstiegs-URLs für die Portalsuche. Die App filtert die übernommenen Angebote zusätzlich selbst
 * (EZ ±2 J., km ±40 %, kW ±15 %), deshalb reicht es, wenn das Portal grob richtig vorfiltert.
 * Passt Marke/Modell nicht zum Portal-Schema, im WebView einfach selbst Marke/Modell wählen.
 */
object SearchUrls {

    private val makeAlias = mapOf(
        "vw" to "volkswagen", "mercedes" to "mercedes-benz", "mercedes benz" to "mercedes-benz", "mb" to "mercedes-benz",
        "alfa" to "alfa-romeo", "alfa romeo" to "alfa-romeo", "land rover" to "land-rover", "range rover" to "land-rover",
        "citroen" to "citroen", "citroën" to "citroen", "skoda" to "skoda", "škoda" to "skoda", "mini" to "mini"
    )

    fun slug(s: String): String = s.trim().lowercase()
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace("ë", "e").replace("é", "e").replace("è", "e").replace("š", "s")
        .replace(Regex("[^a-z0-9]+"), "-").trim('-')

    fun makeSlug(make: String): String = makeAlias[make.trim().lowercase()] ?: slug(make)

    /** Portale führen Basismodelle: "320i"/"320d" -> "320", "C 200 CDI" -> "c-200". */
    fun modelSlug(model: String): String {
        val m = model.trim()
        Regex("^(\\d{3})[a-zA-Z]{0,3}$").find(m)?.let { return it.groupValues[1] }
        val parts = m.split(Regex("\\s+"))
        val cut = parts.takeWhile { p -> !p.uppercase().matches(Regex("CDI|TDI|TSI|TFSI|HDI|DCI|CRDI|D|I|E|AMG|LINE|TOURING|AVANT|KOMBI")) }
        return slug(cut.joinToString(" ").ifBlank { m })
    }

    fun url(p: Portal, v: Vehicle, home: Pair<Double, Double>? = null) = candidates(p, v, home).first()

    /** Belegte mobile.de-Marken-IDs (Parameter ms=ID;;;). Andere Marken laufen über die Modellseite. */
    private val MOBILE_MAKE_IDS = mapOf(
        "bmw" to 3500, "volkswagen" to 25200, "mercedes-benz" to 17200, "audi" to 1900, "opel" to 19000, "ford" to 9000
    )

    /** mobile.de-Suche mit echten Filtern (EZ, km, kW, Kraftstoff). Modellseiten ignorieren Filter! */
    private fun mobileSearch(v: Vehicle, makeId: Int, home: Pair<Double, Double>?): String {
        val b = Uri.parse("https://suchen.mobile.de/fahrzeuge/search.html").buildUpon()
            .appendQueryParameter("isSearchRequest", "true")
            .appendQueryParameter("s", "Car").appendQueryParameter("vc", "Car")
            .appendQueryParameter("dam", "false")
            .appendQueryParameter("ms", "$makeId;;;")
        if (v.radiusKm > 0 && home != null) {
            b.appendQueryParameter("ll", "%.6f,%.6f".format(java.util.Locale.US, home.first, home.second))
            b.appendQueryParameter("rd", v.radiusKm.toString())
            b.appendQueryParameter("cn", "DE")
        }
        if (v.regYear > 0) b.appendQueryParameter("fr", "${v.regYear - v.searchYearSpan()}:${v.regYear + v.searchYearSpan()}")
        if (v.mileageKm > 0) {
            val tol = v.kmTol(search = true)
            b.appendQueryParameter("ml", "${maxOf(0, (v.mileageKm - tol).roundToInt())}:${(v.mileageKm + tol).roundToInt()}")
        }
        if (v.powerKw > 0) b.appendQueryParameter("pw", "${(v.powerKw * 0.9).roundToInt()}:${(v.powerKw * 1.1).roundToInt()}")
        when (v.fuel) {
            Fuel.BENZIN -> "PETROL"; Fuel.DIESEL -> "DIESEL"; Fuel.ELEKTRO -> "ELECTRICITY"; Fuel.LPG -> "LPG"; Fuel.CNG -> "CNG"
            Fuel.HYBRID_B -> "HYBRID"; Fuel.HYBRID_D -> "HYBRID_DIESEL"
        }.let { b.appendQueryParameter("ft", it) }
        return b.build().toString()
    }

    /** Einstiegs-URLs vom genauesten zum allgemeinsten – bei "Seite nicht gefunden" wird die nächste geladen. */
    fun candidates(p: Portal, v: Vehicle, home: Pair<Double, Double>? = null): List<String> = when (p) {
        Portal.MOBILE -> {
            val make = if (v.make.isNotBlank()) makeSlug(v.make) else ""
            val model = if (v.model.isNotBlank()) modelSlug(v.model) else ""
            val fuel = when (v.fuel) { Fuel.BENZIN -> "benzin"; Fuel.DIESEL -> "diesel"; else -> "" }
            val base = "https://suchen.mobile.de/auto/"
            listOfNotNull(
                MOBILE_MAKE_IDS[make]?.let { mobileSearch(v, it, home) },
                if (make.isNotEmpty() && model.isNotEmpty() && fuel.isNotEmpty()) "$base$make-$model-$fuel.html" else null,
                if (make.isNotEmpty() && model.isNotEmpty()) "$base$make-$model.html" else null,
                if (make.isNotEmpty() && fuel.isNotEmpty()) "$base$make-$fuel.html" else null,
                if (make.isNotEmpty()) "$base$make.html" else null,
                "https://suchen.mobile.de/fahrzeuge/search.html?vc=Car"
            ).distinct()
        }
        Portal.AS24 -> {
            val make = if (v.make.isNotBlank()) makeSlug(v.make) else ""
            val model = if (v.model.isNotBlank()) modelSlug(v.model) else ""
            listOfNotNull(
                if (make.isNotEmpty() && model.isNotEmpty()) autoscout(v, "/$make/$model", home) else null,
                if (make.isNotEmpty()) autoscout(v, "/$make", home) else null,
                autoscout(v, "", home),
                "https://www.autoscout24.de/lst"
            ).distinct()
        }
    }

    fun mobile(v: Vehicle) = candidates(Portal.MOBILE, v).first()

    private fun autoscout(v: Vehicle, path: String, home: Pair<Double, Double>? = null): String {
        val b = Uri.parse("https://www.autoscout24.de/lst$path").buildUpon()
            .appendQueryParameter("atype", "C")
            .appendQueryParameter("cy", "D")
        if (v.radiusKm > 0 && v.homeZip.length == 5) {
            b.appendQueryParameter("zip", v.homeZip)
            b.appendQueryParameter("zipr", v.radiusKm.toString())
            home?.let {
                b.appendQueryParameter("lat", "%.5f".format(java.util.Locale.US, it.first))
                b.appendQueryParameter("lon", "%.5f".format(java.util.Locale.US, it.second))
            }
        }
        if (v.regYear > 0) {
            b.appendQueryParameter("fregfrom", (v.regYear - v.searchYearSpan()).toString())
            b.appendQueryParameter("fregto", (v.regYear + v.searchYearSpan()).toString())
        }
        if (v.mileageKm > 0) {
            val tol = v.kmTol(search = true)
            b.appendQueryParameter("kmfrom", maxOf(0, (v.mileageKm - tol).roundToInt()).toString())
            b.appendQueryParameter("kmto", (v.mileageKm + tol).roundToInt().toString())
        }
        if (v.powerKw > 0) {
            b.appendQueryParameter("powertype", "kw")
            b.appendQueryParameter("powerfrom", (v.powerKw * 0.9).roundToInt().toString())
            b.appendQueryParameter("powerto", (v.powerKw * 1.1).roundToInt().toString())
        }
        b.appendQueryParameter(
            "fuel", when (v.fuel) {
                Fuel.BENZIN -> "B"; Fuel.DIESEL -> "D"; Fuel.ELEKTRO -> "E"
                Fuel.HYBRID_B -> "2"; Fuel.HYBRID_D -> "3"; Fuel.LPG -> "L"; Fuel.CNG -> "C"
            }
        )
        b.appendQueryParameter("gear", if (v.gear == Gear.AUTOMATIK) "A" else "M")
        return b.build().toString()
    }
}
