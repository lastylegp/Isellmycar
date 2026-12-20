package de.quantum.autoverkauf.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persistenz über SharedPreferences (JSON). Fotos liegen als Dateien in filesDir/photos. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("autoverkauf", Context.MODE_PRIVATE)

    fun loadVehicle(): Vehicle = p.getString("vehicle", null)
        ?.let { runCatching { vehicleFromJson(JSONObject(it)) }.getOrNull() } ?: Vehicle()

    fun saveVehicle(v: Vehicle) = p.edit().putString("vehicle", vehicleToJson(v).toString()).apply()

    fun loadListings(): List<Listing> = p.getString("listings", null)?.let { s ->
        runCatching {
            val a = JSONArray(s)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Listing(
                    o.optString("src"), o.optString("t"), o.optInt("p"), o.optInt("km"),
                    o.optInt("m"), o.optInt("y"), o.optInt("kw"), o.optString("u"),
                    o.optJSONArray("f")?.let { f -> (0 until f.length()).map { f.getString(it) }.toSet() } ?: emptySet(),
                    o.optString("i"), o.optBoolean("c"), o.optString("z"),
                    o.optJSONArray("d")?.let { d -> (0 until d.length()).map { d.getString(it) }.toSet() } ?: emptySet(),
                    o.optInt("cv")
                )
            }
        }.getOrNull()
    } ?: emptyList()

    fun saveListings(l: List<Listing>) {
        val a = JSONArray()
        l.forEach {
            a.put(
                JSONObject().put("src", it.source).put("t", it.title).put("p", it.price).put("km", it.km)
                    .put("m", it.regMonth).put("y", it.regYear).put("kw", it.kw).put("u", it.url)
                    .put("f", JSONArray(it.features.toList())).put("i", it.image).put("c", it.checked).put("z", it.zip).put("d", JSONArray(it.damage.toList())).put("cv", it.checkVer)
            )
        }
        p.edit().putString("listings", a.toString()).apply()
    }

    fun loadWarnings(): Map<String, List<String>> = p.getString("warnings", null)?.let { s ->
        runCatching {
            val o = JSONObject(s)
            o.keys().asSequence().associateWith { k ->
                val a = o.getJSONArray(k); (0 until a.length()).map { a.getString(it) }
            }
        }.getOrNull()
    } ?: emptyMap()

    fun saveWarnings(w: Map<String, List<String>>) {
        val o = JSONObject()
        w.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        p.edit().putString("warnings", o.toString()).apply()
    }

    /** Geokoordinaten je PLZ (Cache) */
    fun loadGeo(): Map<String, Pair<Double, Double>> = p.getString("geo", null)?.let { s ->
        runCatching {
            val o = JSONObject(s)
            o.keys().asSequence().associateWith { k -> val a = o.getJSONArray(k); a.getDouble(0) to a.getDouble(1) }
        }.getOrNull()
    } ?: emptyMap()

    fun saveGeo(g: Map<String, Pair<Double, Double>>) {
        val o = JSONObject()
        g.forEach { (k, v) -> o.put(k, JSONArray().put(v.first).put(v.second)) }
        p.edit().putString("geo", o.toString()).apply()
    }

    fun loadSkipped(): Set<String> = p.getString("skipped", null)?.let { s ->
        runCatching { val a = JSONArray(s); (0 until a.length()).map { a.getString(it) }.toSet() }.getOrNull()
    } ?: emptySet()

    fun saveSkipped(s: Set<String>) = p.edit().putString("skipped", JSONArray(s.toList()).toString()).apply()

    private fun vehicleToJson(v: Vehicle) = JSONObject()
        .put("make", v.make).put("model", v.model).put("variant", v.variant)
        .put("regMonth", v.regMonth).put("regYear", v.regYear).put("km", v.mileageKm).put("kw", v.powerKw)
        .put("fuel", v.fuel.name).put("gear", v.gear.name).put("cond", v.condition.name)
        .put("hu", v.huMonths).put("owners", v.owners)
        .put("features", JSONArray(v.features.toList())).put("defects", JSONArray(v.defects))
        .put("notes", v.notes).put("zip", v.homeZip).put("radius", v.radiusKm).put("yspan", v.yearSpan)

    private fun vehicleFromJson(o: JSONObject): Vehicle {
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        return Vehicle(
            make = o.optString("make"), model = o.optString("model"), variant = o.optString("variant"),
            regMonth = o.optInt("regMonth"), regYear = o.optInt("regYear"),
            mileageKm = o.optInt("km"), powerKw = o.optInt("kw"),
            fuel = runCatching { Fuel.valueOf(o.optString("fuel")) }.getOrDefault(Fuel.BENZIN),
            gear = runCatching { Gear.valueOf(o.optString("gear")) }.getOrDefault(Gear.MANUELL),
            condition = runCatching { Condition.valueOf(o.optString("cond")) }.getOrDefault(Condition.GUT),
            huMonths = o.optInt("hu", 24), owners = o.optInt("owners"),
            features = arr("features").toSet(), defects = arr("defects"), notes = o.optString("notes"),
            homeZip = o.optString("zip"), radiusKm = o.optInt("radius"), yearSpan = o.optInt("yspan")
        )
    }
}
