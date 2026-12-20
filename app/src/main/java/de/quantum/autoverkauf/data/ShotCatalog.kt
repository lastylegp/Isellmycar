package de.quantum.autoverkauf.data

enum class Category(val label: String) {
    AUSSEN("Außen"), INNEN("Innenraum"), RAEDER("Räder & Reifen"), TECHNIK("Technik"),
    AUSSTATTUNG("Ausstattung"), DOKUMENTE("Unterlagen"), MAENGEL("Mängel – ehrlich zeigen")
}

/** Art der Einblendung im Sucher. */
enum class Guide { CAR_34, CAR_SIDE, CAR_FRONT, INTERIOR, DETAIL, DOCUMENT }

data class Shot(
    val id: String,
    val cat: Category,
    val title: String,
    val tip: String,
    val guide: Guide,
    val required: Boolean = true
)

object ShotCatalog {

    val generalTips = listOf(
        "Licht: bewölkter Tag oder die Stunde vor Sonnenuntergang. Keine pralle Mittagssonne – harte Schatten und Spiegelungen.",
        "Auto gewaschen, Felgen sauber, innen gesaugt, Fußmatten sauber, alles Private raus (Ladekabel, Handyhalter, Duftbaum).",
        "Ruhiger Hintergrund: leerer Parkplatz, Industriegebiet am Sonntag. Keine anderen Autos, Mülltonnen, Menschen.",
        "Alle Außenfotos am selben Ort und zur selben Zeit – wirkt wie vom Profi.",
        "Querformat. Nicht nah ran mit Weitwinkel (verzerrt), lieber zwei Schritte zurück.",
        "Kennzeichen abdecken oder später unkenntlich machen.",
        "Mängel offen zeigen: schafft Vertrauen und spart Diskussionen bei der Besichtigung."
    )

    private val base = listOf(
        // Außen
        Shot("front34l", Category.AUSSEN, "Titelbild: Front ¾ links",
            "Das wichtigste Foto – entscheidet, ob jemand klickt. Aus ca. 1,5 Fahrzeuglängen, Kamera auf Scheinwerferhöhe (60–80 cm), Vorderräder leicht zur Kamera eingeschlagen. Ganzes Auto im Rahmen, rundum etwas Luft.",
            Guide.CAR_34),
        Shot("front", Category.AUSSEN, "Front gerade",
            "Mittig vor dem Auto, Kamera auf Scheinwerferhöhe. Kennzeichen abdecken.", Guide.CAR_FRONT),
        Shot("side_l", Category.AUSSEN, "Seite links komplett",
            "Exakt seitlich, Kamera auf Türgriffhöhe. Weit genug weg, damit das Auto nicht verzerrt.", Guide.CAR_SIDE),
        Shot("rear34r", Category.AUSSEN, "Heck ¾ rechts",
            "Diagonal von hinten rechts, gleiche Höhe und Distanz wie das Titelbild.", Guide.CAR_34),
        Shot("rear", Category.AUSSEN, "Heck gerade",
            "Mittig hinter dem Auto. Kennzeichen abdecken.", Guide.CAR_FRONT),
        Shot("side_r", Category.AUSSEN, "Seite rechts komplett",
            "Exakt seitlich von rechts – Käufer suchen hier nach Parkremplern.", Guide.CAR_SIDE),
        // Innen
        Shot("cockpit", Category.INNEN, "Cockpit (durch die Fahrertür)",
            "Tür ganz auf, aus der Hocke leicht schräg: Lenkrad, Armaturen, Mittelkonsole. Sitz zurück, Lenkrad gerade.",
            Guide.INTERIOR),
        Shot("odo", Category.INNEN, "Tacho mit km-Stand",
            "Zündung an, km-Stand gut lesbar, KEINE Warnleuchten. Belegt die Laufleistung im Inserat.", Guide.DETAIL),
        Shot("dash_rear", Category.INNEN, "Armaturenbrett von hinten",
            "Von der Rückbank-Mitte nach vorn: zeigt Raumgefühl und Zustand.", Guide.INTERIOR),
        Shot("seats_front", Category.INNEN, "Vordersitze (Fahrersitz-Wange!)",
            "Die Einstiegswange des Fahrersitzes ist das Erste, worauf Käufer achten. Ehrlich und hell zeigen.",
            Guide.INTERIOR),
        Shot("seats_rear", Category.INNEN, "Rückbank",
            "Tür hinten auf, Sitzfläche und Rückenlehnen ganz im Bild.", Guide.INTERIOR),
        Shot("center", Category.INNEN, "Mittelkonsole / Schalthebel",
            "Abgegriffene Knöpfe zeigen die Nutzung – sauber machen, dann fotografieren.", Guide.DETAIL, required = false),
        Shot("headliner", Category.INNEN, "Dachhimmel",
            "Flecken oder hängender Himmel? Kurz zeigen.", Guide.INTERIOR, required = false),
        Shot("trunk", Category.INNEN, "Kofferraum offen",
            "Leer räumen, Laderaumabdeckung drin. Von hinten mittig.", Guide.INTERIOR),
        Shot("trunk_floor", Category.INNEN, "Reserverad-Mulde / Pannenset",
            "Boden hochklappen: trocken, kein Rost – nimmt Käufern eine Sorge.", Guide.DETAIL, required = false),
        // Räder
        Shot("wheel", Category.RAEDER, "Rad vorne (Felge + Reifen)",
            "Ventil nach unten, Felge sauber, aus Nabenhöhe fotografieren.", Guide.DETAIL),
        Shot("tread", Category.RAEDER, "Reifenprofil",
            "Profiltiefenmesser oder 1-€-Münze ins Profil – zeigt, dass keine neuen Reifen fällig sind.", Guide.DETAIL, required = false),
        Shot("dot", Category.RAEDER, "DOT-Nummer (Reifenalter)",
            "4-stellige DOT-Zahl an der Reifenflanke (z. B. 2321 = KW 23/2021).", Guide.DETAIL, required = false),
        // Technik
        Shot("engine", Category.TECHNIK, "Motorraum",
            "Sauber, aber nicht frisch dampfgestrahlt (wirkt verdächtig). Von vorn, Haube ganz offen.", Guide.INTERIOR),
        Shot("service_display", Category.TECHNIK, "Service-Anzeige / Bordcomputer",
            "Nächster Service / Ölwechsel fällig in … – keine Fehlermeldungen.", Guide.DETAIL, required = false),
        // Unterlagen
        Shot("keys", Category.DOKUMENTE, "Alle Schlüssel",
            "Alle vorhandenen Schlüssel nebeneinander – Zweitschlüssel ist ein Kaufargument.", Guide.DETAIL),
        Shot("hu", Category.DOKUMENTE, "HU-/TÜV-Bericht",
            "Name, Adresse und FIN schwärzen. Zeigt Mängelfreiheit.", Guide.DOCUMENT, required = false),
        Shot("invoices", Category.DOKUMENTE, "Rechnungen größerer Arbeiten",
            "Zahnriemen, Kupplung, Bremsen … Persönliche Daten schwärzen.", Guide.DOCUMENT, required = false)
    )

    private val featureShots = mapOf(
        "Navi" to Shot("f_navi", Category.AUSSTATTUNG, "Navi / Infotainment an",
            "Display an, Karte sichtbar. Ohne Spiegelung leicht schräg fotografieren.", Guide.DETAIL),
        "Rückfahrkamera" to Shot("f_cam", Category.AUSSTATTUNG, "Rückfahrkamera-Bild im Display",
            "Rückwärtsgang rein (Bremse treten), Kamerabild im Display fotografieren.", Guide.DETAIL),
        "Leder" to Shot("f_leder", Category.AUSSTATTUNG, "Lederausstattung Detail",
            "Nahaufnahme Sitzfläche + Naht. Vorher mit Lederpflege behandeln.", Guide.DETAIL),
        "Panoramadach" to Shot("f_pano", Category.AUSSTATTUNG, "Panoramadach von innen",
            "Rollo auf, vom Rücksitz nach oben/vorn fotografieren.", Guide.INTERIOR),
        "Schiebedach" to Shot("f_sd", Category.AUSSTATTUNG, "Schiebedach",
            "Offen von außen oder innen – zeigt, dass es funktioniert.", Guide.DETAIL),
        "Anhängerkupplung" to Shot("f_ahk", Category.AUSSTATTUNG, "Anhängerkupplung",
            "Ausgeklappt/montiert, mit Steckdose im Bild.", Guide.DETAIL),
        "Standheizung" to Shot("f_sh", Category.AUSSTATTUNG, "Standheizung (Bedienteil/Fernbedienung)",
            "Bedienteil oder Fernbedienung – beweist die Ausstattung.", Guide.DETAIL),
        "Xenon/LED" to Shot("f_light", Category.AUSSTATTUNG, "Scheinwerfer an",
            "Licht ein, Scheinwerfer schräg von vorn – am besten in der Dämmerung.", Guide.DETAIL),
        "Winterräder extra" to Shot("f_winter", Category.AUSSTATTUNG, "Zweiter Radsatz",
            "Alle vier Räder nebeneinander + ein Profilfoto.", Guide.DETAIL),
        "Sportpaket" to Shot("f_sport", Category.AUSSTATTUNG, "Sportpaket-Details",
            "Lenkrad, Schürze, Emblem, Sportsitze – was das Paket ausmacht.", Guide.DETAIL),
        "Head-up-Display" to Shot("f_hud", Category.AUSSTATTUNG, "Head-up-Display",
            "Aus Fahrerperspektive mit eingeblendeter Anzeige.", Guide.INTERIOR),
        "Scheckheft" to Shot("f_sheft", Category.DOKUMENTE, "Serviceheft mit Stempeln",
            "Aufgeschlagen, Stempel lesbar. Stärkster Preis-Treiber im Privatverkauf.", Guide.DOCUMENT)
    )

    fun defectId(text: String) = "defect_" + text.trim().lowercase().hashCode().toUInt().toString(16)

    fun shotsFor(v: Vehicle): List<Shot> {
        val feats = FEATURES.filter { it in v.features }.mapNotNull { featureShots[it] }
        val defects = v.defects.filter { it.isNotBlank() }.distinctBy { defectId(it) }.map { d ->
            Shot(defectId(d), Category.MAENGEL, "Mangel: ${d.trim()}",
                "Nahaufnahme + ein zweites Foto mit etwas Abstand, damit man sieht, WO am Auto der Mangel ist.",
                Guide.DETAIL)
        }
        return base + feats + defects
    }
}
