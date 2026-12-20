package de.quantum.autoverkauf

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import de.quantum.autoverkauf.data.Condition
import de.quantum.autoverkauf.data.Listing
import de.quantum.autoverkauf.data.Shot
import de.quantum.autoverkauf.data.ShotCatalog
import de.quantum.autoverkauf.data.Store
import de.quantum.autoverkauf.data.Vehicle
import de.quantum.autoverkauf.price.Estimate
import de.quantum.autoverkauf.price.PriceEstimator
import java.io.File

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val photoDir = File(app.filesDir, "photos").apply { mkdirs() }

    var vehicle by mutableStateOf(store.loadVehicle())
        private set
    val listings = mutableStateListOf<Listing>().apply { addAll(store.loadListings()) }
    var warnings by mutableStateOf(store.loadWarnings())
        private set
    /** Wird bei jeder Foto-Änderung erhöht, damit Compose Datei-Status/Thumbnails neu liest. */
    var photoVersion by mutableIntStateOf(0)
        private set

    val shots: List<Shot> get() = ShotCatalog.shotsFor(vehicle)

    fun updateVehicle(v: Vehicle) {
        vehicle = v
        store.saveVehicle(v)
    }

    fun photoFile(id: String) = File(photoDir, "$id.jpg")

    fun hasPhoto(id: String): Boolean {
        photoVersion // State-Read -> Recomposition bei Änderungen
        return photoFile(id).exists()
    }

    fun savePhoto(id: String, tmp: File, w: List<String>) {
        tmp.copyTo(photoFile(id), overwrite = true)
        warnings = warnings + (id to w)
        store.saveWarnings(warnings)
        photoVersion++
    }

    fun deletePhoto(id: String) {
        photoFile(id).delete()
        warnings = warnings - id
        store.saveWarnings(warnings)
        photoVersion++
    }

    fun requiredDone(): Pair<Int, Int> {
        val req = shots.filter { it.required }
        return req.count { hasPhoto(it.id) } to req.size
    }

    fun nextMissing(exclude: String? = null): Shot? =
        shots.firstOrNull { it.required && it.id != exclude && !hasPhoto(it.id) }

    /** Konkrete Hinweise, was noch fehlt oder verbessert werden sollte. */
    fun hints(): List<String> {
        val out = mutableListOf<String>()
        val s = shots
        if (!hasPhoto("front34l")) out += "Titelbild (Front ¾) fehlt – das entscheidet, ob jemand dein Inserat anklickt."
        s.filter { it.required && it.id != "front34l" && !hasPhoto(it.id) }.forEach { out += "Fehlt: ${it.title}" }
        s.filter { hasPhoto(it.id) && !warnings[it.id].isNullOrEmpty() }.forEach {
            out += "${it.title}: ${warnings[it.id]!!.first()} Neu aufnehmen?"
        }
        val v = vehicle
        if (!v.isBasicComplete) out += "Fahrzeugdaten unvollständig – Marke, Modell, EZ und km eintragen."
        if (v.features.isEmpty()) out += "Ausstattung eintragen – dann schlage ich passende Detailfotos vor (Navi, AHK, Leder …)."
        if ((v.condition == Condition.GEBRAUCHT || v.condition == Condition.MAENGEL) && v.defects.isEmpty())
            out += "Zustand „${v.condition.label}“, aber keine Mängel eingetragen – Macken einzeln eintragen, dann bekommst du je eine Foto-Aufgabe."
        val optionalOpen = s.count { !it.required && !hasPhoto(it.id) }
        if (optionalOpen > 0 && s.none { it.required && !hasPhoto(it.id) })
            out += "Pflicht erledigt 👍 – noch $optionalOpen optionale Fotos möglich (mehr Fotos = mehr Vertrauen)."
        return out
    }

    fun addListings(new: List<Listing>): Int {
        val keys = listings.map { it.key }.toHashSet()
        val add = new.filter { keys.add(it.key) }
        listings.addAll(add)
        store.saveListings(listings)
        return add.size
    }

    fun clearListings() {
        listings.clear()
        store.saveListings(listings)
    }

    fun estimate(): Estimate? = PriceEstimator.estimate(vehicle, listings)
}
