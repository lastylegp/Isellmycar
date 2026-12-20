package de.quantum.autoverkauf.ui

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.photo.Region
import de.quantum.autoverkauf.photo.RegionKind
import de.quantum.autoverkauf.photo.loadBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Zustand des Schwärzungs-Editors für ein Foto. */
class AnonState(val src: File, val carShot: Boolean) {
    var bitmap by mutableStateOf<Bitmap?>(null)
    var regions by mutableStateOf<List<Region>>(emptyList())
    var main: RectF? = null
    var detecting by mutableStateOf(true)
    var preview by mutableStateOf<ImageBitmap?>(null)
    var drawMode by mutableStateOf(false)
    private var nextId = 10_000

    fun toggle(id: Int) {
        regions = regions.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        preview = null
    }

    fun addManual(r: RectF) {
        regions = regions + Region(nextId++, RegionKind.MANUAL, r)
        preview = null
    }

    fun summary(): String {
        if (regions.isEmpty()) return "Nichts gefunden. Bei Bedarf Bereich manuell markieren."
        val parts = RegionKind.entries.mapNotNull { k ->
            val l = regions.filter { it.kind == k }
            if (l.isEmpty()) null else "${l.count { it.enabled }}/${l.size} ${k.label}"
        }
        return parts.joinToString(" · ") + " – antippen zum An/Aus"
    }

    suspend fun render(vm: AppViewModel): Bitmap? {
        val b = bitmap ?: return null
        val r = regions; val m = main
        return withContext(Dispatchers.Default) { vm.anonymizer.apply(b, r, m) }
    }
}

@Composable
fun rememberAnonState(vm: AppViewModel, src: File, carShot: Boolean): AnonState {
    val st = remember(src) { AnonState(src, carShot) }
    LaunchedEffect(st) {
        val b = withContext(Dispatchers.IO) { loadBitmap(src, 3200) }
        st.bitmap = b
        if (b != null) {
            val d = withContext(Dispatchers.Default) {
                runCatching { vm.anonymizer.detect(b, carShot) }.getOrNull()
            }
            if (d != null) { st.regions = d.regions; st.main = d.mainCar }
        }
        st.detecting = false
    }
    return st
}

/** Bild mit markierten Bereichen. Tippen schaltet Bereiche an/aus, im Zeichenmodus Rechteck aufziehen. */
@Composable
fun AnonImage(st: AnonState, modifier: Modifier = Modifier) {
    val bmp = st.bitmap
    if (bmp == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val img = remember(bmp) { bmp.asImageBitmap() }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ar = bmp.width.toFloat() / bmp.height
        val boxAr = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else ar
        Box(Modifier.aspectRatio(ar, matchHeightConstraintsFirst = boxAr > ar)) {
            Image(st.preview ?: img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (st.preview == null) {
                Canvas(
                    Modifier.fillMaxSize()
                        .pointerInput(st.drawMode) {
                            if (st.drawMode) {
                                detectDragGestures(
                                    onDragStart = { dragStart = it; dragEnd = it },
                                    onDrag = { ch, _ -> dragEnd = ch.position },
                                    onDragEnd = {
                                        val a = dragStart; val e = dragEnd
                                        if (a != null && e != null && abs(a.x - e.x) > 12 && abs(a.y - e.y) > 12) {
                                            st.addManual(
                                                RectF(
                                                    min(a.x, e.x) / size.width, min(a.y, e.y) / size.height,
                                                    max(a.x, e.x) / size.width, max(a.y, e.y) / size.height
                                                )
                                            )
                                        }
                                        dragStart = null; dragEnd = null
                                    },
                                    onDragCancel = { dragStart = null; dragEnd = null }
                                )
                            } else {
                                detectTapGestures { p ->
                                    val nx = p.x / size.width; val ny = p.y / size.height
                                    st.regions.filter { it.rect.contains(nx, ny) }
                                        .minByOrNull { it.rect.width() * it.rect.height() }
                                        ?.let { st.toggle(it.id) }
                                }
                            }
                        }
                ) {
                    val w = size.width; val h = size.height
                    val dash = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
                    st.regions.forEach { r ->
                        val c = Color(r.kind.argb)
                        val tl = Offset(r.rect.left * w, r.rect.top * h)
                        val sz = Size(r.rect.width() * w, r.rect.height() * h)
                        if (r.enabled) {
                            drawRoundRect(c.copy(alpha = 0.28f), tl, sz, CornerRadius(8f))
                            drawRoundRect(c, tl, sz, CornerRadius(8f), style = Stroke(2.5.dp.toPx()))
                        } else {
                            drawRoundRect(c.copy(alpha = 0.7f), tl, sz, CornerRadius(8f),
                                style = Stroke(1.5.dp.toPx(), pathEffect = dash))
                        }
                    }
                    val a = dragStart; val e = dragEnd
                    if (a != null && e != null) {
                        drawRect(
                            Color(RegionKind.MANUAL.argb), Offset(min(a.x, e.x), min(a.y, e.y)),
                            Size(abs(a.x - e.x), abs(a.y - e.y)), style = Stroke(2.dp.toPx())
                        )
                    }
                }
            }
            if (st.detecting) CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp))
        }
    }
}
