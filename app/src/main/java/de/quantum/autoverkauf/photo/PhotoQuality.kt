package de.quantum.autoverkauf.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.abs
import kotlin.math.max

fun loadBitmap(file: File, maxPx: Int): Bitmap? {
    if (!file.exists()) return null
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, o)
    if (o.outWidth <= 0) return null
    var s = 1
    while (max(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2
    val b = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
    val rot = when (runCatching {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (rot == 0f) return b
    val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
    if (r !== b) b.recycle()
    return r
}

/** Einfache Bildprüfung: Helligkeit, Überbelichtung, Schärfe (Laplace-Varianz), Neigung. */
object PhotoQuality {

    fun analyze(file: File, tiltDeg: Float?, checkTilt: Boolean): List<String> {
        val bmp = loadBitmap(file, 480) ?: return emptyList()
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val g = IntArray(px.size) {
            val c = px[it]
            (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
        }
        var sum = 0L; var hi = 0; var lo = 0
        for (v in g) { sum += v; if (v >= 250) hi++; if (v <= 8) lo++ }
        val mean = sum.toDouble() / g.size

        var ls = 0.0; var ls2 = 0.0; var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val l = (g[i - 1] + g[i + 1] + g[i - w] + g[i + w] - 4 * g[i]).toDouble()
            ls += l; ls2 += l * l; n++
        }
        val lapVar = if (n > 0) ls2 / n - (ls / n) * (ls / n) else 0.0

        val out = mutableListOf<String>()
        if (mean < 70) out += "Zu dunkel – mehr Licht oder anderen Standort wählen."
        if (mean > 200) out += "Zu hell / überstrahlt."
        if (hi * 100.0 / g.size > 12) out += "Große überbelichtete Flächen (Gegenlicht/Spiegelung?)."
        if (lo * 100.0 / g.size > 25) out += "Große schwarze Flächen – Details saufen ab."
        if (lapVar < 35) out += "Unscharf oder verwackelt – ruhig halten, antippen zum Fokussieren."
        if (checkTilt && tiltDeg != null && abs(tiltDeg) > 3f)
            out += "Kamera schief (%.1f°) – Auto wirkt gekippt.".format(abs(tiltDeg))
        return out
    }
}
