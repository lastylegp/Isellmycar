package de.quantum.autoverkauf.data

import java.time.LocalDate

enum class Fuel(val label: String) {
    BENZIN("Benzin"), DIESEL("Diesel"), HYBRID_B("Hybrid (Benzin)"), HYBRID_D("Hybrid (Diesel)"),
    ELEKTRO("Elektro"), LPG("Autogas (LPG)"), CNG("Erdgas (CNG)")
}

enum class Gear(val label: String) { MANUELL("Schaltgetriebe"), AUTOMATIK("Automatik") }

enum class Condition(val label: String, val factor: Double, val hint: String) {
    SEHR_GUT("Sehr gut", 1.04, "gepflegt, kaum Gebrauchsspuren"),
    GUT("Gut", 1.00, "normale, altersgerechte Gebrauchsspuren"),
    GEBRAUCHT("Gebraucht", 0.93, "deutliche Gebrauchsspuren, kleinere Macken"),
    MAENGEL("Mit Mängeln", 0.82, "technische Mängel / Reparaturbedarf")
}

/** Ausstattungsmerkmale, die im Formular angeboten werden. Einige erzeugen eigene Foto-Aufgaben. */
val FEATURES = listOf(
    "Navi", "Rückfahrkamera", "Einparkhilfe", "Leder", "Sitzheizung", "Klimaautomatik", "Tempomat",
    "Xenon/LED", "Panoramadach", "Schiebedach", "Anhängerkupplung", "Standheizung", "Alufelgen",
    "Winterräder extra", "Sportpaket", "Head-up-Display", "Scheckheft", "Nichtraucher"
)

fun ageYears(month: Int, year: Int): Double {
    if (year <= 0) return 0.0
    val now = LocalDate.now()
    val m = if (month in 1..12) month else 6
    return (now.year + (now.monthValue - 0.5) / 12.0) - (year + (m - 0.5) / 12.0)
}

data class Vehicle(
    val make: String = "",
    val model: String = "",
    val variant: String = "",
    val regMonth: Int = 0,
    val regYear: Int = 0,
    val mileageKm: Int = 0,
    val powerKw: Int = 0,
    val fuel: Fuel = Fuel.BENZIN,
    val gear: Gear = Gear.MANUELL,
    val condition: Condition = Condition.GUT,
    val huMonths: Int = 24,
    val owners: Int = 0,
    val features: Set<String> = emptySet(),
    val defects: List<String> = emptyList(),
    val notes: String = "",
    /** Wohnort für Umkreissuche; radiusKm 0 = bundesweit */
    val homeZip: String = "",
    val radiusKm: Int = 0,
    /** EZ-Spanne ± Jahre für den Vergleich; 0 = automatisch (±2, ab 25 Jahren ±5) */
    val yearSpan: Int = 0
) {
    /** Oldtimer-Alter (H-Kennzeichen-fähig) – km-Stand zählt dann weniger */
    val isClassic get() = ageYears >= 30
    fun effYearSpan() = if (yearSpan > 0) yearSpan else if (ageYears >= 25) 5 else 2
    /** Portalsuche: bei Standard ±1 (Vergleich ±2), sonst volle Spanne */
    fun searchYearSpan() = effYearSpan().let { if (yearSpan == 0 && it == 2) 1 else it }
    fun kmTol(search: Boolean): Double =
        if (isClassic) maxOf(50_000.0, mileageKm * (if (search) 0.55 else 0.6))
        else maxOf(30_000.0, mileageKm * (if (search) 0.35 else 0.4))
    val isBasicComplete get() = missingFields().isEmpty()
    fun missingFields(): List<String> = listOfNotNull(
        if (make.isBlank()) "Marke" else null,
        if (model.isBlank()) "Modell" else null,
        if (regYear <= 1900) "Erstzulassung" else null,
        if (mileageKm <= 0) "km-Stand" else null
    )
    val ageYears get() = ageYears(regMonth, regYear)
    fun title() = listOf(make, model, variant).filter { it.isNotBlank() }.joinToString(" ")
    fun regText() = if (regYear > 0) (if (regMonth in 1..12) "%02d/%d".format(regMonth, regYear) else "$regYear") else "–"
}

data class Listing(
    val source: String,
    val title: String,
    val price: Int,
    val km: Int,
    val regMonth: Int,
    val regYear: Int,
    val kw: Int,
    val url: String,
    val features: Set<String> = emptySet(),
    val image: String = "",
    /** true = Inserat wurde geöffnet und die komplette Ausstattungsliste gelesen */
    val checked: Boolean = false,
    /** PLZ des Anbieters (aus der Trefferkarte) */
    val zip: String = "",
    /** erkannte Schadens-/Mängelhinweise */
    val damage: Set<String> = emptySet(),
    /** Version der Detailprüfung (bei neuen Prüfungen hochzählen -> alte Angebote werden nachgeprüft) */
    val checkVer: Int = 0
) {
    val ageYears get() = ageYears(regMonth, regYear)
    /**
     * Eindeutiger Schlüssel. mobile.de nutzt für alle Inserate dieselbe Seite details.html?id=…,
     * daher die Inserats-ID behalten; sonst Pfad ohne Tracking-Parameter.
     */
    val key: String get() {
        if (url.isBlank()) return "$source|$price|$km|$regMonth/$regYear"
        val id = Regex("[?&](?:id|listingId|adId)=([A-Za-z0-9-]+)").find(url)?.groupValues?.get(1)
        val path = url.substringBefore('?').substringBefore('#')
        return if (id != null) "$path#$id" else path
    }
}

fun fmtEuro(v: Int) = "%,d €".format(v).replace(',', '.')
fun fmtKm(v: Int) = "%,d km".format(v).replace(',', '.')

/** Luftlinie in km (Haversine). */
fun distanceKm(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
    val r = 6371.0
    val dLat = Math.toRadians(b.first - a.first); val dLon = Math.toRadians(b.second - a.second)
    val h = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(a.first)) * Math.cos(Math.toRadians(b.first)) * Math.sin(dLon / 2).let { it * it }
    return 2 * r * Math.asin(Math.sqrt(h))
}
