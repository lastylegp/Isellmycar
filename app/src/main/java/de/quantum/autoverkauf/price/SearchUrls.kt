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

    fun url(p: Portal, v: Vehicle) = when (p) {
        Portal.MOBILE -> mobile(v)
        Portal.AS24 -> autoscout(v)
    }

    fun mobile(v: Vehicle): String {
        if (v.make.isBlank()) return "https://suchen.mobile.de/fahrzeuge/search.html?vc=Car"
        val parts = mutableListOf(makeSlug(v.make))
        if (v.model.isNotBlank()) parts += slug(v.model)
        when (v.fuel) {
            Fuel.BENZIN -> parts += "benzin"
            Fuel.DIESEL -> parts += "diesel"
            else -> {}
        }
        return "https://suchen.mobile.de/auto/${parts.joinToString("-")}.html"
    }

    fun autoscout(v: Vehicle): String {
        val path = buildString {
            append("https://www.autoscout24.de/lst")
            if (v.make.isNotBlank()) {
                append("/").append(makeSlug(v.make))
                if (v.model.isNotBlank()) append("/").append(slug(v.model))
            }
        }
        val b = Uri.parse(path).buildUpon()
            .appendQueryParameter("atype", "C")
            .appendQueryParameter("cy", "D")
            .appendQueryParameter("damaged_listing", "exclude")
            .appendQueryParameter("ustate", "N,U")
            .appendQueryParameter("sort", "standard")
            .appendQueryParameter("desc", "0")
        if (v.regYear > 0) {
            b.appendQueryParameter("fregfrom", (v.regYear - 1).toString())
            b.appendQueryParameter("fregto", (v.regYear + 1).toString())
        }
        if (v.mileageKm > 0) {
            val tol = maxOf(30_000.0, v.mileageKm * 0.35)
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
