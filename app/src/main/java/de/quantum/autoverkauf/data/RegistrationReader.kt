package de.quantum.autoverkauf.data

import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import de.quantum.autoverkauf.photo.loadBitmap
import java.io.File
import kotlin.math.abs

/** Werte aus der Zulassungsbescheinigung Teil I. Nur Fahrzeugdaten – Halter, Adresse, FIN werden ignoriert. */
data class RegData(
    val make: String? = null,
    val model: String? = null,
    val regMonth: Int? = null,
    val regYear: Int? = null,
    val kw: Int? = null,
    val fuel: Fuel? = null
) {
    fun isEmpty() = make == null && model == null && regYear == null && kw == null && fuel == null
}

object RegistrationReader {

    private val MAKES = listOf(
        "MERCEDES-BENZ", "MERCEDES", "VOLKSWAGEN", "VW", "BMW", "AUDI", "OPEL", "FORD", "SKODA", "SEAT", "CUPRA",
        "RENAULT", "PEUGEOT", "CITROEN", "DACIA", "FIAT", "TOYOTA", "HYUNDAI", "KIA", "MAZDA", "NISSAN", "HONDA",
        "VOLVO", "PORSCHE", "MINI", "SMART", "SUZUKI", "MITSUBISHI", "SUBARU", "TESLA", "JEEP", "ALFA ROMEO",
        "LAND ROVER", "JAGUAR", "LEXUS", "DS", "MG", "BYD", "LANCIA", "CHEVROLET", "SSANGYONG", "POLESTAR", "CUPRA"
    )
    private val ABBR = setOf("BMW", "VW", "MG", "DS", "BYD", "KIA")

    private data class L(val text: String, val box: Rect) {
        val cy get() = box.centerY()
        val h get() = box.height().coerceAtLeast(1)
    }

    fun read(file: File): RegData? {
        val bmp = loadBitmap(file, 2400) ?: return null
        val res: Text = runCatching {
            Tasks.await(TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(bmp, 0)))
        }.getOrNull() ?: return null
        bmp.recycle()
        val lines = res.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { L(l.text.trim(), it) } }
        return parse(lines, res.text)
    }

    private fun valueFor(lines: List<L>, label: Regex): String? {
        for (l in lines) {
            val m = label.find(l.text) ?: continue
            if (m.range.first != 0) continue
            val rest = l.text.substring(m.range.last + 1).trim().trimStart(':', '.', ' ')
            if (rest.length >= 2) return rest
            lines.filter { it !== l && abs(it.cy - l.cy) < 0.6f * l.h && it.box.left > l.box.right - 4 }
                .minByOrNull { it.box.left - l.box.right }?.let { return it.text }
            lines.filter { it.box.top > l.box.top + l.h / 2 && abs(it.box.left - l.box.left) < 3 * l.h }
                .minByOrNull { it.box.top }?.let { return it.text }
        }
        return null
    }

    private fun prettyMake(s: String): String {
        val u = s.uppercase()
        return when {
            u.startsWith("MERCEDES") -> "Mercedes-Benz"
            u == "VOLKSWAGEN" -> "VW"
            u in ABBR -> u
            else -> u.split(" ", "-").joinToString(" ") { it.lowercase().replaceFirstChar { c -> c.uppercase() } }
        }
    }

    private fun prettyModel(s: String): String {
        val t = s.trim().replace(Regex("\\s{2,}"), " ")
        // Reine Buchstaben-Namen (GOLF, PASSAT) schön schreiben, Typcodes (320D, A 180) lassen
        return if (t.length > 3 && t.all { it.isLetter() || it == ' ' || it == '-' })
            t.lowercase().split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        else t
    }

    private fun parse(lines: List<L>, full: String): RegData {
        val up = full.uppercase()

        // Marke: Feld D.1, sonst bekannte Marke im Text
        val d1 = valueFor(lines, Regex("^D\\s?[.,]?\\s?1(?![0-9])"))
        val make = (d1?.let { v -> MAKES.firstOrNull { v.uppercase().contains(it) } ?: v.takeIf { it.length in 2..20 } }
            ?: MAKES.firstOrNull { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(up) })?.let { prettyMake(it) }

        // Handelsbezeichnung: Feld D.3
        val model = valueFor(lines, Regex("^D\\s?[.,]?\\s?3(?![0-9])"))
            ?.takeIf { it.length in 1..30 && !it.contains("Handelsbez", true) }?.let { prettyModel(it) }

        // Fallback Modell: Typcodes/Modellnamen im Text (D.3 wird oft schlecht gelesen)
        val modelFb = model ?: guessModel(up, make)

        // Erstzulassung: Feld B, sonst frühestes Datum im Dokument
        val dateRe = Regex("(\\d{2})\\.(\\d{2})\\.((?:19|20)\\d{2})")
        val bVal = valueFor(lines, Regex("^B(?=\\s|$|:)"))
        val ez = (bVal?.let { dateRe.find(it) } ?: dateRe.findAll(full).minByOrNull { m ->
            m.groupValues[3].toInt() * 10000 + m.groupValues[2].toInt() * 100 + m.groupValues[1].toInt()
        })
        val month = ez?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it in 1..12 }
        val year = ez?.groupValues?.get(3)?.toIntOrNull()

        // Leistung: P.2 "kW/Nenndrehzahl", z. B. 135/4000
        val kw = Regex("(?<!\\d)(\\d{2,3})\\s*/\\s*(\\d{4})(?!\\d)").findAll(full)
            .firstOrNull { it.groupValues[2].toInt() in 1000..9500 && it.groupValues[1].toInt() in 20..800 }
            ?.groupValues?.get(1)?.toInt()

        // Kraftstoff: P.3
        val p3 = (valueFor(lines, Regex("^P\\s?[.,]?\\s?3(?![0-9])")) ?: "").uppercase() + " " + up
        val fuel = when {
            Regex("HYBR.{0,8}DIESEL|DIESEL.{0,4}/\\s*E").containsMatchIn(p3) -> Fuel.HYBRID_D
            Regex("HYBR|BENZIN.{0,4}/\\s*E").containsMatchIn(p3) -> Fuel.HYBRID_B
            p3.contains("DIESEL") -> Fuel.DIESEL
            Regex("FL[ÜU]SSIGGAS|LPG").containsMatchIn(p3) -> Fuel.LPG
            Regex("ERDGAS|CNG").containsMatchIn(p3) -> Fuel.CNG
            p3.contains("BENZIN") || p3.contains("SUPER") -> Fuel.BENZIN
            p3.contains("ELEKTR") -> Fuel.ELEKTRO
            else -> null
        }
        return RegData(make, modelFb, month, year, kw, fuel)
    }

    private val MODEL_NAMES = listOf(
        "GOLF", "PASSAT", "POLO", "TIGUAN", "TOURAN", "SHARAN", "TOUAREG", "T-ROC", "T-CROSS", "UP", "ARTEON", "CADDY",
        "ASTRA", "CORSA", "INSIGNIA", "ZAFIRA", "MOKKA", "MERIVA", "VECTRA", "GRANDLAND", "CROSSLAND",
        "FOCUS", "FIESTA", "MONDEO", "KUGA", "PUMA", "C-MAX", "S-MAX", "GALAXY", "TRANSIT",
        "OCTAVIA", "FABIA", "SUPERB", "KODIAQ", "KAROQ", "YETI", "LEON", "IBIZA", "ATECA", "ALHAMBRA",
        "CLIO", "MEGANE", "SCENIC", "CAPTUR", "KADJAR", "TWINGO", "SANDERO", "DUSTER", "LOGAN",
        "YARIS", "COROLLA", "AURIS", "RAV4", "AYGO", "CIVIC", "JAZZ", "CR-V", "QASHQAI", "MICRA", "JUKE",
        "I10", "I20", "I30", "TUCSON", "SANTA FE", "CEED", "SPORTAGE", "PICANTO", "RIO", "SORENTO",
        "MAZDA2", "MAZDA3", "MAZDA6", "CX-5", "CX-3", "MX-5", "SWIFT", "VITARA", "PANDA", "PUNTO", "TIPO", "500",
        "COOPER", "FORTWO", "FORFOUR", "CAYENNE", "MACAN", "BOXSTER", "PANAMERA", "MODEL 3", "MODEL Y",
        "XC60", "XC90", "XC40", "V40", "V60", "V70", "V90", "S60", "S90"
    )

    private fun guessModel(up: String, make: String?): String? {
        val m = make?.uppercase() ?: ""
        if (m.startsWith("BMW")) {
            Regex("\\b([1-8]\\d{2}(?:XD|XI|SI|CI|CD|I|D|E))\\b").find(up)?.let { return it.groupValues[1].lowercase().replaceFirstChar { c -> c.uppercase() } }
            Regex("\\b([XZM][1-8])\\b").find(up)?.let { return it.groupValues[1] }
        }
        if (m.startsWith("MERCEDES")) {
            Regex("\\b([ABCEGSV]|CL[AKS]|GL[ABCEKS]|ML|SL[CK]?)\\s?(\\d{3})\\b").find(up)?.let { return "${it.groupValues[1]} ${it.groupValues[2]}" }
        }
        if (m == "AUDI") Regex("\\b(A[1-8]|Q[2-8]|TT|RS\\s?\\d|S[1-8])\\b").find(up)?.let { return it.groupValues[1] }
        return MODEL_NAMES.firstOrNull { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(up) }
            ?.let { prettyModel(it) }
    }
}
