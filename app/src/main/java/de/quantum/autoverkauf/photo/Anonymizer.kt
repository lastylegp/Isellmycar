package de.quantum.autoverkauf.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class RegionKind(val label: String, val argb: Long) {
    PLATE("Kennzeichen", 0xFFFF1744),
    STICKER("Umweltplakette", 0xFF00E676),
    VEHICLE("Fremdfahrzeug", 0xFF2979FF),
    MANUAL("Manuell", 0xFFFFC400)
}

/** rect ist normalisiert (0..1) bezogen auf das Bild. */
data class Region(val id: Int, val kind: RegionKind, val rect: RectF, val enabled: Boolean = true)

data class Detection(val regions: List<Region>, val mainCar: RectF?)

/**
 * Alles on-device:
 *  - Fahrzeuge: MediaPipe ObjectDetector (EfficientDet-Lite2, COCO car/truck/bus/motorcycle)
 *  - Kennzeichen: ML Kit Texterkennung + Muster DE/EU, Fallback helle Rechteck-Blobs im unteren Fahrzeugbereich
 *  - Umweltplakette: runde grüne Blobs im Fahrzeugbereich
 * Kennzeichen/Plakette werden extrem verpixelt+weichgezeichnet, Fremdfahrzeuge aus der Umgebung aufgefüllt.
 */
class Anonymizer(private val ctx: Context) {

    companion object {
        const val MODEL = "efficientdet_lite2.tflite"
        private val VEHICLES = setOf("car", "truck", "bus", "motorcycle")
        private val DE = Regex("^[A-ZÄÖÜ]{1,3}[A-Z]{1,2}[0-9]{1,4}[EH]?$")
    }

    private val detector: ObjectDetector? by lazy {
        runCatching {
            ObjectDetector.createFromOptions(
                ctx,
                ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
                    .setRunningMode(RunningMode.IMAGE)
                    .setMaxResults(25)
                    .setScoreThreshold(0.30f)
                    .build()
            )
        }.getOrNull()
    }
    private val ocr by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    // ---------------------------------------------------------------- Erkennung

    fun detect(src: Bitmap, carShot: Boolean): Detection {
        val work = scaleMax(src, 1280)
        val W = work.width.toFloat(); val H = work.height.toFloat()
        var id = 0
        val regions = mutableListOf<Region>()

        val vehicles: List<RectF> = detector?.let { d ->
            runCatching { d.detect(BitmapImageBuilder(work).build()).detections() }.getOrDefault(emptyList())
                .filter { it.categories().firstOrNull()?.categoryName() in VEHICLES }
                .map { val b = it.boundingBox(); clamp01(RectF(b.left / W, b.top / H, b.right / W, b.bottom / H)) }
        } ?: emptyList()

        val main = vehicles.maxByOrNull { r ->
            area(r) * (1f - hypot(r.centerX() - 0.5f, r.centerY() - 0.5f))
        }

        if (carShot && main != null) {
            vehicles.filter { it !== main }.forEach { v ->
                val inside = interArea(v, main) / max(area(v), 1e-6f)
                if (inside < 0.6f && area(v) > 0.002f) regions += Region(id++, RegionKind.VEHICLE, expand(v, 0.04f, 0.04f))
            }
        }

        val plates = mergeRects(ocrPlates(work))
        plates.forEach { regions += Region(id++, RegionKind.PLATE, it) }

        val grid = HsvGrid(work, 640)
        if (main != null && plates.none { RectF.intersects(it, main) }) {
            grid.findPlate(main)?.let { regions += Region(id++, RegionKind.PLATE, it) }
        }
        grid.findStickers(main).forEach { regions += Region(id++, RegionKind.STICKER, it) }

        if (work !== src) work.recycle()
        return Detection(regions, main)
    }

    private fun isPlate(raw: String): Boolean {
        val up = raw.uppercase()
        val t = up.replace(Regex("[^A-Z0-9ÄÖÜ]"), "")
        if (DE.matches(t)) return true
        if (t.startsWith("D") && t.length >= 5 && DE.matches(t.drop(1))) return true // EU-Streifen "D" mitgelesen
        val groups = up.split(Regex("[\\s\\-·•:]+")).filter { it.isNotEmpty() }
        val letters = t.count { it.isLetter() }; val digits = t.count { it.isDigit() }
        return t.length in 5..9 && letters >= 1 && digits >= 1 && groups.size in 2..4 &&
                groups.all { g -> g.length <= 4 && g.all { it.isLetterOrDigit() } }
    }

    private fun ocrPlates(bmp: Bitmap): List<RectF> {
        val res = runCatching { Tasks.await(ocr.process(InputImage.fromBitmap(bmp, 0))) }.getOrNull() ?: return emptyList()
        val W = bmp.width.toFloat(); val H = bmp.height.toFloat()
        data class L(val text: String, val box: Rect)
        val lines = res.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { L(l.text, it) } }
            .sortedBy { it.box.left }
        // Zeilen auf gleicher Höhe zusammenfügen (Siegel/Plaketten trennen den Text oft)
        val cands = lines.toMutableList()
        for (i in lines.indices) {
            var cur = lines[i]
            for (j in i + 1 until lines.size) {
                val n = lines[j]
                val h = (cur.box.height() + n.box.height()) / 2f
                if (abs(cur.box.centerY() - n.box.centerY()) < 0.5f * h && n.box.left - cur.box.right < 3f * h) {
                    cur = L(cur.text + " " + n.text, Rect(cur.box).apply { union(n.box) })
                    cands += cur
                }
            }
        }
        return cands.filter { it.box.width() >= 1.6f * it.box.height() && isPlate(it.text) }.map { c ->
            val b = c.box; val w = b.width().toFloat(); val h = b.height().toFloat()
            clamp01(
                RectF(
                    (b.left - 0.28f * w - 0.6f * h) / W, (b.top - 0.55f * h) / H,
                    (b.right + 0.10f * w + 0.3f * h) / W, (b.bottom + 0.55f * h) / H
                )
            )
        }
    }

    private class HsvGrid(src: Bitmap, maxSide: Int) {
        val w: Int; val h: Int
        val hue: FloatArray; val sat: FloatArray; val v: FloatArray

        init {
            val s = min(1f, maxSide.toFloat() / max(src.width, src.height))
            val b = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).roundToInt().coerceAtLeast(1),
                (src.height * s).roundToInt().coerceAtLeast(1), true) else src
            w = b.width; h = b.height
            val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
            if (b !== src) b.recycle()
            hue = FloatArray(px.size); sat = FloatArray(px.size); v = FloatArray(px.size)
            val tmp = FloatArray(3)
            for (i in px.indices) {
                Color.RGBToHSV((px[i] shr 16) and 255, (px[i] shr 8) and 255, px[i] and 255, tmp)
                hue[i] = tmp[0]; sat[i] = tmp[1]; v[i] = tmp[2]
            }
        }

        data class Comp(val x0: Int, val y0: Int, val x1: Int, val y1: Int, val n: Int) {
            val bw get() = x1 - x0 + 1
            val bh get() = y1 - y0 + 1
            val fill get() = n.toFloat() / (bw * bh)
        }

        fun roi(r: RectF) = Rect(
            (r.left * w).toInt().coerceIn(0, w - 1), (r.top * h).toInt().coerceIn(0, h - 1),
            (r.right * w).toInt().coerceIn(1, w), (r.bottom * h).toInt().coerceIn(1, h)
        )

        fun components(roi: Rect, test: (Int) -> Boolean): List<Comp> {
            val seen = BooleanArray(w * h)
            val q = IntArray(w * h)
            val out = mutableListOf<Comp>()
            for (y in roi.top until roi.bottom) for (x in roi.left until roi.right) {
                val i = y * w + x
                if (seen[i] || !test(i)) continue
                var head = 0; var tail = 0
                q[tail++] = i; seen[i] = true
                var x0 = x; var x1 = x; var y0 = y; var y1 = y
                while (head < tail) {
                    val c = q[head++]; val cx = c % w; val cy = c / w
                    if (cx < x0) x0 = cx; if (cx > x1) x1 = cx; if (cy < y0) y0 = cy; if (cy > y1) y1 = cy
                    if (cx > roi.left) { val nb = c - 1; if (!seen[nb] && test(nb)) { seen[nb] = true; q[tail++] = nb } }
                    if (cx < roi.right - 1) { val nb = c + 1; if (!seen[nb] && test(nb)) { seen[nb] = true; q[tail++] = nb } }
                    if (cy > roi.top) { val nb = c - w; if (!seen[nb] && test(nb)) { seen[nb] = true; q[tail++] = nb } }
                    if (cy < roi.bottom - 1) { val nb = c + w; if (!seen[nb] && test(nb)) { seen[nb] = true; q[tail++] = nb } }
                }
                out += Comp(x0, y0, x1, y1, tail)
            }
            return out
        }

        fun toNorm(c: Comp, grow: Float) = clamp01(
            RectF(
                (c.x0 - c.bw * grow) / w, (c.y0 - c.bh * grow) / h,
                (c.x1 + 1 + c.bw * grow) / w, (c.y1 + 1 + c.bh * grow) / h
            )
        )

        /** Helles (weiß/gelb) Rechteck mit dunklem Text im unteren Teil des Fahrzeugs. */
        fun findPlate(car: RectF): RectF? {
            val lower = RectF(car.left, car.top + car.height() * 0.45f, car.right, car.bottom)
            val r = roi(lower)
            val carW = r.width().toFloat()
            val comps = components(r) { i ->
                (sat[i] < 0.25f && v[i] > 0.62f) || (hue[i] in 40f..62f && sat[i] > 0.45f && v[i] > 0.55f)
            }
            return comps.filter { c ->
                val ar = c.bw.toFloat() / c.bh
                ar in 2.0f..6.5f && c.fill >= 0.5f && c.bw >= carW * 0.06f && c.bw <= carW * 0.5f && c.bh >= 3 &&
                        darkRatio(c) in 0.04f..0.5f
            }.maxByOrNull { c -> c.fill * (1f - abs(c.bw.toFloat() / c.bh - 4.5f) / 4.5f) }?.let { toNorm(it, 0.15f) }
        }

        private fun darkRatio(c: Comp): Float {
            var d = 0
            for (y in c.y0..c.y1) for (x in c.x0..c.x1) if (v[y * w + x] < 0.35f) d++
            return d.toFloat() / (c.bw * c.bh)
        }

        /** Runde grüne Plakette – bevorzugt im oberen Fahrzeugbereich (Windschutzscheibe). */
        fun findStickers(car: RectF?): List<RectF> {
            val area = car?.let { RectF(it.left, it.top, it.right, it.top + it.height() * 0.65f) } ?: RectF(0f, 0f, 1f, 1f)
            val maxD = if (car != null) 0.08f else 0.35f
            return components(roi(area)) { i -> hue[i] in 75f..165f && sat[i] > 0.35f && v[i] > 0.25f }
                .filter { c ->
                    val ar = c.bw.toFloat() / c.bh
                    val d = max(c.bw, c.bh).toFloat() / w
                    c.bw >= 3 && c.bh >= 3 && ar in 0.7f..1.43f && c.fill in 0.55f..0.95f && d in 0.006f..maxD
                }
                .sortedByDescending { it.n }.take(3).map { toNorm(it, 0.2f) }
        }
    }

    // ---------------------------------------------------------------- Anwenden

    fun apply(src: Bitmap, regions: List<Region>, main: RectF?): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val W = out.width; val H = out.height
        val mainPx = main?.let { toPx(it, W, H) }
        val active = regions.filter { it.enabled }
        active.filter { it.kind == RegionKind.VEHICLE }.forEach { fillRegion(out, toPx(it.rect, W, H), mainPx) }
        active.filter { it.kind == RegionKind.MANUAL }.forEach {
            val px = toPx(it.rect, W, H)
            blurRegion(out, px, max(4, px.width() / 25), max(2, min(px.width(), px.height()) / 8))
        }
        active.filter { it.kind == RegionKind.PLATE || it.kind == RegionKind.STICKER }.forEach {
            val px = toPx(it.rect, W, H)
            blurRegion(out, px, 6, max(2, min(px.width(), px.height()) / 6))
        }
        return out
    }

    private fun downsample(src: Bitmap, tw: Int, th: Int): Bitmap {
        var b = src
        while (b.width / 2 >= tw && b.height / 2 >= th) {
            val n = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src) b.recycle()
            b = n
        }
        val n = Bitmap.createScaledBitmap(b, tw, th, true)
        if (b !== src && b !== n) b.recycle()
        return n
    }

    private fun blurRegion(out: Bitmap, r: Rect, targetW: Int, feather: Int) {
        val rr = Rect(r)
        if (!rr.intersect(0, 0, out.width, out.height) || rr.width() < 2 || rr.height() < 2) return
        val w = rr.width(); val h = rr.height()
        val crop = Bitmap.createBitmap(out, rr.left, rr.top, w, h)
        val sw = targetW.coerceIn(1, w); val sh = max(1, (sw.toLong() * h / w).toInt())
        val small = downsample(crop, sw, sh)
        val mid = Bitmap.createScaledBitmap(small, max(sw, w / 6), max(sh, h / 6), true)
        val patch = Bitmap.createScaledBitmap(mid, w, h, true)
        blend(out, rr, patch) { gx, gy ->
            val d = min(min(gx - rr.left, rr.right - 1 - gx), min(gy - rr.top, rr.bottom - 1 - gy))
            min(1f, (d + 1f) / max(1, feather))
        }
        crop.recycle(); small.recycle(); mid.recycle(); patch.recycle()
    }

    /** Fremdfahrzeug aus der Umgebung auffüllen (Diffusion auf kleiner Auflösung), Hauptfahrzeug bleibt unberührt. */
    private fun fillRegion(out: Bitmap, r: Rect, exclude: Rect?) {
        val margin = (max(r.width(), r.height()) * 0.12f).toInt().coerceAtLeast(4)
        val ctxR = Rect(r.left - margin, r.top - margin, r.right + margin, r.bottom + margin)
        if (!ctxR.intersect(0, 0, out.width, out.height)) return
        val cw = ctxR.width(); val ch = ctxR.height()
        if (cw < 4 || ch < 4) return
        val s = min(1f, 96f / max(cw, ch))
        val sw = max(8, (cw * s).roundToInt()); val sh = max(8, (ch * s).roundToInt())
        val crop = Bitmap.createBitmap(out, ctxR.left, ctxR.top, cw, ch)
        val small = downsample(crop, sw, sh)
        val px = IntArray(sw * sh); small.getPixels(px, 0, sw, 0, 0, sw, sh)
        val unknown = BooleanArray(px.size)
        for (y in 0 until sh) for (x in 0 until sw) {
            val gx = ctxR.left + ((x + 0.5f) / sw * cw).toInt()
            val gy = ctxR.top + ((y + 0.5f) / sh * ch).toInt()
            unknown[y * sw + x] = r.contains(gx, gy) && (exclude == null || !exclude.contains(gx, gy))
        }
        val R = FloatArray(px.size) { ((px[it] shr 16) and 255).toFloat() }
        val G = FloatArray(px.size) { ((px[it] shr 8) and 255).toFloat() }
        val B = FloatArray(px.size) { (px[it] and 255).toFloat() }
        var kr = 0f; var kg = 0f; var kb = 0f; var kn = 0
        for (i in px.indices) if (!unknown[i]) { kr += R[i]; kg += G[i]; kb += B[i]; kn++ }
        if (kn == 0) { blurRegion(out, r, max(4, r.width() / 25), margin); return }
        for (i in px.indices) if (unknown[i]) { R[i] = kr / kn; G[i] = kg / kn; B[i] = kb / kn }
        repeat(400) {
            for (y in 0 until sh) for (x in 0 until sw) {
                val i = y * sw + x
                if (!unknown[i]) continue
                val l = if (x > 0) i - 1 else i; val rt = if (x < sw - 1) i + 1 else i
                val u = if (y > 0) i - sw else i; val d = if (y < sh - 1) i + sw else i
                R[i] = (R[l] + R[rt] + R[u] + R[d]) * 0.25f
                G[i] = (G[l] + G[rt] + G[u] + G[d]) * 0.25f
                B[i] = (B[l] + B[rt] + B[u] + B[d]) * 0.25f
            }
        }
        val rnd = Random(42)
        for (i in px.indices) {
            val n = if (unknown[i]) rnd.nextInt(-4, 5) else 0
            px[i] = Color.rgb(
                (R[i] + n).roundToInt().coerceIn(0, 255), (G[i] + n).roundToInt().coerceIn(0, 255),
                (B[i] + n).roundToInt().coerceIn(0, 255)
            )
        }
        small.setPixels(px, 0, sw, 0, 0, sw, sh)
        val patch = Bitmap.createScaledBitmap(small, cw, ch, true)
        val feather = max(3, margin / 2)
        blend(out, ctxR, patch) { gx, gy ->
            val dx = max(max(r.left - gx, gx - (r.right - 1)), 0)
            val dy = max(max(r.top - gy, gy - (r.bottom - 1)), 0)
            var a = 1f - max(dx, dy).toFloat() / feather
            if (exclude != null) {
                val ex = max(max(exclude.left - gx, gx - (exclude.right - 1)), 0)
                val ey = max(max(exclude.top - gy, gy - (exclude.bottom - 1)), 0)
                a *= min(1f, max(ex, ey).toFloat() / feather)
            }
            a
        }
        crop.recycle(); small.recycle(); patch.recycle()
    }

    private inline fun blend(out: Bitmap, area: Rect, patch: Bitmap, alpha: (Int, Int) -> Float) {
        val w = area.width(); val h = area.height()
        val o = IntArray(w * h); out.getPixels(o, 0, w, area.left, area.top, w, h)
        val p = IntArray(w * h); patch.getPixels(p, 0, w, 0, 0, w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val a = alpha(area.left + x, area.top + y).coerceIn(0f, 1f)
            if (a <= 0f) continue
            val i = y * w + x
            val c0 = o[i]; val c1 = p[i]; val ia = 1f - a
            val r = (((c0 shr 16) and 255) * ia + ((c1 shr 16) and 255) * a).toInt()
            val g = (((c0 shr 8) and 255) * ia + ((c1 shr 8) and 255) * a).toInt()
            val b = ((c0 and 255) * ia + (c1 and 255) * a).toInt()
            o[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        out.setPixels(o, 0, w, area.left, area.top, w, h)
    }

    // ---------------------------------------------------------------- Helfer
}

private fun scaleMax(b: Bitmap, maxSide: Int): Bitmap {
    val src = if (b.config != Bitmap.Config.ARGB_8888) b.copy(Bitmap.Config.ARGB_8888, false) else b
    val s = maxSide.toFloat() / max(src.width, src.height)
    if (s >= 1f) return src
    return Bitmap.createScaledBitmap(src, (src.width * s).roundToInt(), (src.height * s).roundToInt(), true)
}

private fun area(r: RectF) = max(0f, r.width()) * max(0f, r.height())
private fun interArea(a: RectF, b: RectF): Float {
    val r = RectF(a)
    return if (r.intersect(b)) area(r) else 0f
}
private fun clamp01(r: RectF) = RectF(r.left.coerceIn(0f, 1f), r.top.coerceIn(0f, 1f), r.right.coerceIn(0f, 1f), r.bottom.coerceIn(0f, 1f))
private fun expand(r: RectF, fx: Float, fy: Float) =
    clamp01(RectF(r.left - r.width() * fx, r.top - r.height() * fy, r.right + r.width() * fx, r.bottom + r.height() * fy))

private fun mergeRects(list: List<RectF>): List<RectF> {
    val out = mutableListOf<RectF>()
    for (r in list) {
        val hit = out.firstOrNull { o -> interArea(o, r) / max(1e-6f, min(area(o), area(r))) > 0.3f }
        if (hit != null) hit.union(r) else out += RectF(r)
    }
    return out
}

fun toPx(r: RectF, w: Int, h: Int) = Rect(
    (r.left * w).toInt().coerceIn(0, w), (r.top * h).toInt().coerceIn(0, h),
    (r.right * w).toInt().coerceIn(0, w), (r.bottom * h).toInt().coerceIn(0, h)
)

fun saveJpeg(b: Bitmap, f: File, quality: Int = 92) {
    FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }
}
