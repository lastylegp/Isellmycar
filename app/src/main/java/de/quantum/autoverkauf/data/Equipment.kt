package de.quantum.autoverkauf.data

/**
 * Ausstattungs-Erkennung in Inseratstexten + typischer Marktwert-Aufschlag je Merkmal (Anteil am Preis).
 * Die Werte sind Erfahrungswerte für Gebrauchtwagen; sie wirken nur relativ zu den Vergleichsangeboten.
 */
object Equipment {

    /** Merkmal -> (Aufschlag, Suchmuster). Namen identisch mit FEATURES. */
    val table: Map<String, Pair<Double, Regex>> = linkedMapOf(
        "Navi" to (0.015 to rx("NAVI|NAVIGATION|COMAND|MMI\\s*PLUS|PROFESSIONAL")),
        "Rückfahrkamera" to (0.010 to rx("R[ÜU]CKFAHRKAMERA|KAMERA|\\bRFK\\b|CAMERA|\\b360\\b")),
        "Einparkhilfe" to (0.005 to rx("\\bPDC\\b|EINPARK|PARKTRONIC|PARKPILOT|PARKASSIST")),
        "Leder" to (0.020 to rx("LEDER|LEATHER|NAPPA|DAKOTA|VERNASCA")),
        "Sitzheizung" to (0.005 to rx("\\bSHZ\\b|SITZHEIZ")),
        "Klimaautomatik" to (0.005 to rx("KLIMAAUTOMATIK|CLIMATRONIC|\\d-ZONEN|\\bKLIMAAUT")),
        "Tempomat" to (0.005 to rx("TEMPOMAT|\\bACC\\b|\\bGRA\\b|DISTRONIC")),
        "Xenon/LED" to (0.015 to rx("XENON|MATRIX|LASERLICHT|\\bLED\\b|LED-SCHEINW|VOLL-LED")),
        "Panoramadach" to (0.025 to rx("PANORAMA|\\bPANO\\b")),
        "Schiebedach" to (0.010 to rx("SCHIEBEDACH|\\bSD\\b|GLASDACH")),
        "Anhängerkupplung" to (0.015 to rx("\\bAHK\\b|ANH[ÄA]NGERKUPPLUNG")),
        "Standheizung" to (0.020 to rx("STANDHEIZ")),
        "Alufelgen" to (0.005 to rx("\\bALU\\b|ALUFELG|LM-FELG|\\bLMF\\b|LEICHTMETALL")),
        "Winterräder extra" to (0.015 to rx("WINTERR[ÄA]DER|WINTERREIFEN AUF|8-?FACH")),
        "Sportpaket" to (0.040 to rx("M[ -]?SPORT|M-PAKET|S[ -]LINE|\\bAMG\\b|R[ -]LINE|ST[ -]LINE|\\bGTI\\b|\\bOPC\\b|\\bRS\\b|SPORTPAKET")),
        "Head-up-Display" to (0.010 to rx("HEAD[ -]?UP|\\bHUD\\b")),
        "Scheckheft" to (0.030 to rx("SCHECKHEFT|SERVICEHEFT|LÜCKENLOS")),
        "Nichtraucher" to (0.010 to rx("NICHTRAUCHER"))
    )

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    fun detect(text: String): Set<String> =
        table.filter { (_, v) -> v.second.containsMatchIn(text) }.keys

    /** Summe der Aufschläge, gedeckelt. */
    fun premium(features: Set<String>): Double =
        features.sumOf { table[it]?.first ?: 0.0 }.coerceAtMost(0.25)
}
