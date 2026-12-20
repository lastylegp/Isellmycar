package de.quantum.autoverkauf.photo

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Legt die bearbeiteten Fotos zusätzlich öffentlich in Bilder/Ich verkaufe mein Auto ab,
 * nummeriert in Inseratsreihenfolge (01_Titelbild…), damit sie in jeder App/jedem Portal hochladbar sind.
 */
object GalleryExport {
    const val FOLDER = "Ich verkaufe mein Auto"

    fun fileName(index: Int, title: String): String {
        val t = title.replace(Regex("[^\\p{L}\\p{N}]+"), "_").trim('_').take(48)
        return "%02d_%s.jpg".format(index + 1, t)
    }

    /** Suffix ohne Nummer – damit alte Einträge desselben Motivs gefunden werden, auch wenn sich die Nummer ändert. */
    private fun suffix(name: String) = name.substringAfter('_')

    fun export(ctx: Context, src: File, name: String) {
        remove(ctx, name)
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return
            r.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } }
            cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0)
            r.update(uri, cv, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER)
            dir.mkdirs()
            val f = File(dir, name)
            src.copyTo(f, overwrite = true)
            MediaScannerConnection.scanFile(ctx, arrayOf(f.path), arrayOf("image/jpeg"), null)
        }
    }

    /** Entfernt den Galerie-Eintrag desselben Motivs (egal mit welcher Nummer). */
    fun remove(ctx: Context, name: String) {
        val sfx = suffix(name)
        if (Build.VERSION.SDK_INT >= 29) {
            val r = ctx.contentResolver
            val proj = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME)
            val sel = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("${Environment.DIRECTORY_PICTURES}/$FOLDER%", "%\\_$sfx")
            runCatching {
                r.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, "$sel ESCAPE '\\'", args, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val n = c.getString(1)
                        if (n.length >= 3 && n[0].isDigit() && n[1].isDigit() && n.substring(3) == sfx) {
                            runCatching {
                                r.delete(android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), null, null)
                            }
                        }
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER)
            dir.listFiles()?.filter { it.name.length >= 3 && it.name.substring(3) == sfx }?.forEach { it.delete() }
        }
    }
}
