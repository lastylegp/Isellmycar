package de.quantum.autoverkauf

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import de.quantum.autoverkauf.photo.GalleryExport
import de.quantum.autoverkauf.photo.PhotoQuality
import de.quantum.autoverkauf.photo.loadBitmap
import de.quantum.autoverkauf.photo.saveJpeg
import de.quantum.autoverkauf.data.Guide
import kotlinx.coroutines.withContext
import de.quantum.autoverkauf.data.Condition
import de.quantum.autoverkauf.data.Listing
import de.quantum.autoverkauf.data.Shot
import de.quantum.autoverkauf.data.ShotCatalog
import de.quantum.autoverkauf.data.Store
import de.quantum.autoverkauf.data.Vehicle
import de.quantum.autoverkauf.photo.Anonymizer
import de.quantum.autoverkauf.price.Estimate
import de.quantum.autoverkauf.price.PriceEstimator
import java.io.File

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val photoDir = File(app.filesDir, "photos").apply { mkdirs() }
    private val origDir = File(app.filesDir, "originals").apply { mkdirs() }

    /** On-device Erkennung (Kennzeichen, Plakette, Fremdfahrzeuge). Lazy, da Modell-Init etwas dauert. */
    val anonymizer by lazy { Anonymizer(app) }

    var vehicle by mutableStateOf(store.loadVehicle())
        private set
    val listings = mutableStateListOf<Listing>().apply { addAll(store.loadListings()) }
    /** Wird bei jeder Änderung der Angebote erhöht (auch bei Detail-Updates gleicher Anzahl). */
    var listingsVersion by mutableIntStateOf(0)
        private set
    var warnings by mutableStateOf(store.loadWarnings())
        private set
    /** Wird bei jeder Foto-Änderung erhöht, damit Compose Datei-Status/Thumbnails neu liest. */
    var photoVersion by mutableIntStateOf(0)
        private set

    val shots: List<Shot> get() = ShotCatalog.shotsFor(vehicle)

    /** Pflichtfotos, die der Nutzer bewusst übersprungen hat (z. B. nur ein Schlüssel vorhanden). */
    var skipped by mutableStateOf(store.loadSkipped())
        private set

    fun isSkipped(id: String) = id in skipped

    fun setSkipped(id: String, skip: Boolean) {
        skipped = if (skip) skipped + id else skipped - id
        store.saveSkipped(skipped)
    }

    /** Fehlt noch und zählt: Pflicht, nicht übersprungen, kein Foto. */
    fun isOpen(s: Shot) = s.required && !isSkipped(s.id) && !hasPhoto(s.id)

    fun updateVehicle(v: Vehicle) {
        vehicle = v
        store.saveVehicle(v)
    }

    fun photoFile(id: String) = File(photoDir, "$id.jpg")

    fun hasPhoto(id: String): Boolean {
        photoVersion // State-Read -> Recomposition bei Änderungen
        return photoFile(id).exists()
    }

    /** Unbearbeitetes Original (für erneutes Bearbeiten). Liegt außerhalb von photos/ und wird nie geteilt. */
    fun origFile(id: String) = File(origDir, "$id.jpg")

    fun savePhoto(id: String, processed: File, original: File?, w: List<String>) {
        processed.copyTo(photoFile(id), overwrite = true)
        if (original != null && original != processed) original.copyTo(origFile(id), overwrite = true)
        exportToGallery(id)
        warnings = warnings + (id to w)
        store.saveWarnings(warnings)
        photoVersion++
    }

    fun deletePhoto(id: String) {
        galleryName(id)?.let { n -> viewModelScope.launch(Dispatchers.IO) { runCatching { GalleryExport.remove(getApplication(), n) } } }
        photoFile(id).delete()
        origFile(id).delete()
        warnings = warnings - id
        store.saveWarnings(warnings)
        photoVersion++
    }

    private fun galleryName(id: String): String? {
        val list = shots
        val i = list.indexOfFirst { it.id == id }
        return if (i < 0) null else GalleryExport.fileName(i, list[i].title)
    }

    /** Bearbeitetes Foto nach Bilder/Ich verkaufe mein Auto kopieren (nummeriert). */
    fun exportToGallery(id: String) {
        val n = galleryName(id) ?: return
        val f = photoFile(id)
        viewModelScope.launch(Dispatchers.IO) { runCatching { GalleryExport.export(getApplication(), f, n) } }
    }

    /** Import ohne Editor: Erkennung + Schwärzung automatisch (später über „Schwärzen“ nachbearbeitbar). */
    suspend fun autoProcess(id: String, src: File) {
        val shot = shots.firstOrNull { it.id == id } ?: return
        val car = shot.guide == Guide.CAR_34 || shot.guide == Guide.CAR_SIDE || shot.guide == Guide.CAR_FRONT
        val tmp = File(getApplication<Application>().cacheDir, "auto_$id.jpg")
        val w = withContext(Dispatchers.Default) {
            val bmp = loadBitmap(src, 3200) ?: return@withContext null
            val det = runCatching { anonymizer.detect(bmp, car) }.getOrNull()
            val out = if (det != null && det.regions.isNotEmpty()) anonymizer.apply(bmp, det.regions, det.mainCar) else bmp
            saveJpeg(out, tmp)
            if (out !== bmp) out.recycle()
            bmp.recycle()
            PhotoQuality.analyze(src, null, false)
        } ?: return
        savePhoto(id, tmp, src, w)
        tmp.delete()
    }

    /** Alle vorhandenen Fotos neu exportieren (z. B. nach Änderung der Reihenfolge). */
    fun exportAll() = shots.filter { photoFile(it.id).exists() }.forEach { exportToGallery(it.id) }

    fun requiredDone(): Pair<Int, Int> {
        val req = shots.filter { it.required && !isSkipped(it.id) }
        return req.count { hasPhoto(it.id) } to req.size
    }

    fun nextMissing(exclude: String? = null): Shot? =
        shots.firstOrNull { it.id != exclude && isOpen(it) }

    /** Konkrete Hinweise, was noch fehlt oder verbessert werden sollte. */
    fun hints(): List<String> {
        val out = mutableListOf<String>()
        val s = shots
        if (!hasPhoto("front34l") && !isSkipped("front34l")) out += "Titelbild (Front ¾) fehlt – das entscheidet, ob jemand dein Inserat anklickt."
        s.filter { it.id != "front34l" && isOpen(it) }.forEach { out += "Fehlt: ${it.title}" }
        s.filter { hasPhoto(it.id) && !warnings[it.id].isNullOrEmpty() }.forEach {
            out += "${it.title}: ${warnings[it.id]!!.first()} Neu aufnehmen?"
        }
        val v = vehicle
        if (!v.isBasicComplete) out += "Fahrzeugdaten unvollständig – Marke, Modell, EZ und km eintragen."
        if (v.features.isEmpty()) out += "Ausstattung eintragen – dann schlage ich passende Detailfotos vor (Navi, AHK, Leder …)."
        if ((v.condition == Condition.GEBRAUCHT || v.condition == Condition.MAENGEL) && v.defects.isEmpty())
            out += "Zustand „${v.condition.label}“, aber keine Mängel eingetragen – Macken einzeln eintragen, dann bekommst du je eine Foto-Aufgabe."
        val optionalOpen = s.count { !it.required && !hasPhoto(it.id) }
        if (optionalOpen > 0 && s.none { isOpen(it) })
            out += "Pflicht erledigt 👍 – noch $optionalOpen optionale Fotos möglich (mehr Fotos = mehr Vertrauen)."
        return out
    }

    fun addListings(new: List<Listing>): Int {
        val keys = listings.map { it.key }.toHashSet()
        val add = new.filter { keys.add(it.key) }
        listings.addAll(add)
        store.saveListings(listings)
        listingsVersion++
        return add.size
    }

    /** Angebot nach Detailprüfung ersetzen (gleicher Schlüssel). */
    fun replaceListing(updated: Listing) {
        val i = listings.indexOfFirst { it.key == updated.key }
        if (i >= 0) { listings[i] = updated; store.saveListings(listings); listingsVersion++ }
    }

    fun clearListings() {
        listings.clear()
        store.saveListings(listings)
        listingsVersion++
    }

    fun estimate(): Estimate? = PriceEstimator.estimate(vehicle, listings) { distanceOf(it) }

    // ---- Umkreis: PLZ -> Koordinaten (Android-Geocoder, gecacht)
    var geo by mutableStateOf(store.loadGeo())
        private set

    fun homeGeo(): Pair<Double, Double>? = vehicle.homeZip.takeIf { it.length == 5 }?.let { geo[it] }

    fun distanceOf(l: Listing): Double? {
        val h = homeGeo() ?: return null
        val g = geo[l.zip] ?: return null
        return de.quantum.autoverkauf.data.distanceKm(h, g)
    }

    /** Fehlende PLZ auflösen (eigene + Anbieter). */
    suspend fun resolveZips() {
        val need = (listOf(vehicle.homeZip) + listings.map { it.zip }).filter { it.length == 5 && it !in geo }.distinct()
        if (need.isEmpty() || !android.location.Geocoder.isPresent()) return
        val g = android.location.Geocoder(getApplication(), java.util.Locale.GERMANY)
        val found = withContext(Dispatchers.IO) {
            need.mapNotNull { z ->
                runCatching {
                    @Suppress("DEPRECATION")
                    g.getFromLocationName("$z, Deutschland", 1)?.firstOrNull()?.let { z to (it.latitude to it.longitude) }
                }.getOrNull()
            }.toMap()
        }
        if (found.isNotEmpty()) {
            geo = geo + found
            store.saveGeo(geo)
            listingsVersion++
        }
    }
}
