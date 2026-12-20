package de.quantum.autoverkauf.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.Guide
import de.quantum.autoverkauf.data.Shot
import de.quantum.autoverkauf.photo.PhotoQuality
import de.quantum.autoverkauf.photo.saveJpeg
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs
import kotlin.math.atan2

private data class Review(val file: File, val warnings: List<String>)

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@Suppress("DEPRECATION")
private fun displayRotation(ctx: Context): Int =
    (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

private suspend fun Context.cameraProvider(): ProcessCameraProvider = suspendCoroutine { c ->
    val f = ProcessCameraProvider.getInstance(this)
    f.addListener({ c.resume(f.get()) }, ContextCompat.getMainExecutor(this))
}

private fun Guide.isCar() = this == Guide.CAR_34 || this == Guide.CAR_SIDE || this == Guide.CAR_FRONT

/** Neigung des Geräts relativ zum Horizont in Bildschirmkoordinaten (Grad, 0 = waagerecht). */
@Composable
private fun rememberTilt(): State<Float> {
    val ctx = LocalContext.current
    val tilt = remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val x = e.values[0]; val y = e.values[1]
                val (sx, sy) = when (displayRotation(ctx)) {
                    Surface.ROTATION_90 -> -y to x
                    Surface.ROTATION_180 -> -x to -y
                    Surface.ROTATION_270 -> y to -x
                    else -> x to y
                }
                val deg = Math.toDegrees(atan2(sx.toDouble(), sy.toDouble())).toFloat()
                tilt.floatValue = tilt.floatValue * 0.8f + deg * 0.2f
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (sensor != null) sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }
    return tilt
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun CameraScreen(vm: AppViewModel, startId: String, editMode: Boolean, pickMode: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember(ctx) { ctx.findActivity() }
    var currentId by rememberSaveable { mutableStateOf(startId) }
    val shot: Shot = vm.shots.firstOrNull { it.id == currentId } ?: vm.shots.first()
    val wantLandscape = shot.guide != Guide.DOCUMENT
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    DisposableEffect(wantLandscape) {
        val old = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation =
            if (wantLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose { activity?.requestedOrientation = old }
    }

    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permLauncher.launch(Manifest.permission.CAMERA) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val preview = remember { Preview.Builder().build() }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val tilt = rememberTilt()
    var busy by remember { mutableStateOf(false) }
    var showTip by remember { mutableStateOf(true) }
    var review by remember { mutableStateOf<Review?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val f = File(ctx.cacheDir, "imp_${System.currentTimeMillis()}.jpg")
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } != null
                }.getOrDefault(false)
            }
            if (!ok) { Toast.makeText(ctx, "Bild konnte nicht geladen werden.", Toast.LENGTH_LONG).show(); return@launch }
            val w = withContext(Dispatchers.IO) { PhotoQuality.analyze(f, null, false) }
            review = Review(f, w)
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    LaunchedEffect(Unit) {
        val orig = vm.origFile(startId)
        if (editMode && orig.exists()) {
            val f = File(ctx.cacheDir, "edit_${System.currentTimeMillis()}.jpg")
            withContext(Dispatchers.IO) { orig.copyTo(f, overwrite = true) }
            review = Review(f, vm.warnings[startId] ?: emptyList())
        } else if (pickMode) pick()
    }

    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        val provider = ctx.cameraProvider()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        provider.unbindAll()
        camera = runCatching {
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
        }.getOrNull()
        val r = displayRotation(ctx)
        preview.setTargetRotation(r); imageCapture.setTargetRotation(r)
    }

    // Activity wird bei Drehung nicht neu erzeugt (configChanges) -> Rotation selbst nachführen.
    DisposableEffect(Unit) {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) {}
            override fun onDisplayRemoved(id: Int) {}
            override fun onDisplayChanged(id: Int) {
                val r = displayRotation(ctx)
                preview.setTargetRotation(r); imageCapture.setTargetRotation(r)
            }
        }
        dm.registerDisplayListener(l, null)
        previewView.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                val p = previewView.meteringPointFactory.createPoint(ev.x, ev.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(p).build())
                v.performClick()
            }
            true
        }
        onDispose {
            dm.unregisterDisplayListener(l)
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
        }
    }

    fun capture() {
        if (busy) return
        busy = true
        val f = File(ctx.cacheDir, "cap_${System.currentTimeMillis()}.jpg")
        imageCapture.setTargetRotation(displayRotation(ctx))
        val t = tilt.value
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(f).build(),
            ContextCompat.getMainExecutor(ctx),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(o: ImageCapture.OutputFileResults) {
                    scope.launch {
                        val w = withContext(Dispatchers.IO) { PhotoQuality.analyze(f, t, shot.guide.isCar()) }
                        review = Review(f, w)
                        busy = false
                    }
                }
                override fun onError(e: ImageCaptureException) {
                    busy = false
                    Toast.makeText(ctx, "Aufnahme fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val r = review
        if (r != null) {
            ReviewPane(
                vm, r, shot,
                hasNext = vm.nextMissing(currentId) != null,
                onRetake = { r.file.delete(); review = null },
                onAccept = { next, processed ->
                    val out = File(ctx.cacheDir, "out_${System.currentTimeMillis()}.jpg")
                    if (processed != null) saveJpeg(processed, out) else r.file.copyTo(out, overwrite = true)
                    vm.savePhoto(currentId, out, r.file, r.warnings)
                    out.delete(); r.file.delete()
                    review = null
                    val n = if (next) vm.nextMissing(currentId) else null
                    if (n != null) { currentId = n.id; showTip = true } else onBack()
                }
            )
        } else if (!granted) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Kamerazugriff wird benötigt.", color = Color.White)
                Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) { Text("Erlauben") }
            }
        } else {
            val area: @Composable (Modifier) -> Unit = { m ->
                Box(m) {
                    AndroidView({ previewView }, Modifier.fillMaxSize())
                    GuideOverlay(shot.guide, tilt.value, shot.guide.isCar(), Modifier.fillMaxSize())
                    Column(
                        Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth(0.8f)
                            .background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(10.dp)
                            .clickable { showTip = !showTip }
                    ) {
                        Text(shot.title, color = Color.White, fontWeight = FontWeight.Bold)
                        if (showTip) Text(shot.tip, color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                    if (shot.guide.isCar()) Text(
                        "%.1f°".format(abs(tilt.value)),
                        color = if (abs(tilt.value) < 1.5f) Color(0xFF00E676) else Color(0xFFFF5252),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
                    )
                }
            }
            if (isLandscape) {
                Row(Modifier.fillMaxSize().systemBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        area(Modifier.fillMaxHeight().aspectRatio(4f / 3f, matchHeightConstraintsFirst = true))
                    }
                    Column(
                        Modifier.width(96.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Schließen", tint = Color.White) }
                        TextButton(onClick = { pick() }) { Text("Galerie", color = Color.White) }
                        Shutter(busy) { capture() }
                        IconButton(onClick = { showTip = !showTip }) { Icon(Icons.Default.Info, "Tipp", tint = Color.White) }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().systemBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        area(Modifier.fillMaxWidth().aspectRatio(3f / 4f))
                    }
                    Row(
                        Modifier.fillMaxWidth().height(110.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Schließen", tint = Color.White) }
                        TextButton(onClick = { pick() }) { Text("Galerie", color = Color.White) }
                        Shutter(busy) { capture() }
                        IconButton(onClick = { showTip = !showTip }) { Icon(Icons.Default.Info, "Tipp", tint = Color.White) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Shutter(busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(Color.White)
            .border(5.dp, Color(0xFF9E9E9E), CircleShape).clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { if (busy) CircularProgressIndicator(Modifier.size(32.dp)) }
}

@Composable
private fun GuideOverlay(guide: Guide, tilt: Float, showLevel: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val thin = Color.White.copy(alpha = 0.3f)
        for (i in 1..2) {
            drawLine(thin, Offset(w * i / 3f, 0f), Offset(w * i / 3f, h), 1.dp.toPx())
            drawLine(thin, Offset(0f, h * i / 3f), Offset(w, h * i / 3f), 1.dp.toPx())
        }
        val gc = Color(0xFFFFC107)
        val dash = PathEffect.dashPathEffect(floatArrayOf(24f, 14f))
        fun box(fw: Float, fh: Float, cy: Float) {
            val bw = w * fw; val bh = h * fh
            drawRoundRect(
                gc, topLeft = Offset((w - bw) / 2f, h * cy - bh / 2f), size = Size(bw, bh),
                cornerRadius = CornerRadius(28f), style = Stroke(3.dp.toPx(), pathEffect = dash)
            )
        }
        when (guide) {
            Guide.CAR_34 -> {
                box(0.84f, 0.52f, 0.57f)
                drawLine(gc.copy(alpha = 0.6f), Offset(w * 0.08f, h * 0.83f), Offset(w * 0.92f, h * 0.83f), 2.dp.toPx(), pathEffect = dash)
            }
            Guide.CAR_SIDE -> box(0.90f, 0.38f, 0.58f)
            Guide.CAR_FRONT -> box(0.64f, 0.52f, 0.57f)
            Guide.DETAIL -> { val s = minOf(w, h) * 0.6f; box(s / w, s / h, 0.5f) }
            Guide.DOCUMENT -> box(0.82f, 0.86f, 0.5f)
            Guide.INTERIOR -> {}
        }
        if (showLevel) {
            val ok = abs(tilt) < 1.5f
            val c = if (ok) Color(0xFF00E676) else Color(0xFFFF5252)
            val cx = w / 2f; val cy = h / 2f; val len = w * 0.16f
            drawLine(Color.White.copy(alpha = 0.6f), Offset(cx - len, cy), Offset(cx + len, cy), 2.dp.toPx())
            rotate(tilt, Offset(cx, cy)) {
                drawLine(c, Offset(cx - len, cy), Offset(cx + len, cy), 3.dp.toPx())
            }
        }
    }
}

@Composable
private fun ReviewPane(
    vm: AppViewModel, r: Review, shot: Shot, hasNext: Boolean,
    onRetake: () -> Unit, onAccept: (Boolean, Bitmap?) -> Unit
) {
    val st = rememberAnonState(vm, r.file, shot.guide.isCar())
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun accept(next: Boolean) {
        if (working) return
        working = true
        scope.launch {
            val out = st.render(vm)
            onAccept(next, out)
            out?.recycle()
            working = false
        }
    }

    val panel: @Composable (Modifier) -> Unit = { m ->
        Column(m.background(Color(0xE6000000)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(shot.title, color = Color.White, fontWeight = FontWeight.Bold)
            if (r.warnings.isEmpty()) Text("✓ Belichtung, Schärfe, Ausrichtung ok", color = Color(0xFF00E676),
                style = MaterialTheme.typography.bodySmall)
            else r.warnings.forEach { Text("⚠ $it", color = Color(0xFFFFB74D), style = MaterialTheme.typography.bodySmall) }
            Text(
                if (st.detecting) "Suche Kennzeichen, Umweltplakette, Fremdfahrzeuge …" else st.summary(),
                color = Color.White, style = MaterialTheme.typography.bodySmall
            )
            Text("● Kennzeichen  ● Plakette  ● Fremdfahrzeug  ● Manuell",
                color = Color(0xFFBDBDBD), style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(st.drawMode, { st.drawMode = !st.drawMode; st.preview = null },
                    label = { Text("Bereich markieren") })
                FilterChip(st.preview != null, {
                    if (st.preview != null) st.preview = null
                    else scope.launch { st.preview = st.render(vm)?.asImageBitmap() }
                }, label = { Text("Vorschau") })
            }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onRetake, enabled = !working) { Text("Verwerfen", color = Color.White) }
                Button(onClick = { accept(false) }, enabled = !working && !st.detecting) { Text("Übernehmen") }
            }
            if (hasNext) Button(onClick = { accept(true) }, enabled = !working && !st.detecting) { Text("Übernehmen & nächstes") }
        }
    }

    if (landscape) {
        Row(Modifier.fillMaxSize().systemBarsPadding()) {
            AnonImage(st, Modifier.weight(1f).fillMaxHeight())
            panel(Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState()))
        }
    } else {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            AnonImage(st, Modifier.weight(1f).fillMaxWidth())
            panel(Modifier.fillMaxWidth())
        }
    }
}
