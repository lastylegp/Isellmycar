package de.quantum.autoverkauf.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Mehrere Galeriefotos auf einmal: jedem Bild ein Motiv zuordnen, dann automatisch prüfen + schwärzen. */
@Composable
fun BatchImportScreen(vm: AppViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var assign by remember { mutableStateOf<List<String?>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    val shots = vm.shots

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(40)) { uris ->
        if (uris.isEmpty()) { if (files.isEmpty()) onBack(); return@rememberLauncherForActivityResult }
        loading = true
        scope.launch {
            val stamp = System.currentTimeMillis()
            val fs = withContext(Dispatchers.IO) {
                uris.mapIndexedNotNull { i, u ->
                    val f = File(ctx.cacheDir, "bimp_${stamp}_$i.jpg")
                    runCatching {
                        ctx.contentResolver.openInputStream(u)?.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                        f.takeIf { it.length() > 0 }
                    }.getOrNull()
                }
            }
            // Vorschlag: fehlende Motive der Reihe nach, Pflicht zuerst
            val free = shots.filter { !vm.hasPhoto(it.id) && !vm.isSkipped(it.id) }.sortedBy { if (it.required) 0 else 1 }
            files = files + fs
            assign = assign + fs.indices.map { i -> free.getOrNull(assign.size + i)?.id }
            loading = false
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    LaunchedEffect(Unit) { pick() }

    val used = assign.filterNotNull()
    val dupes = used.groupingBy { it }.eachCount().filter { it.value > 1 }.keys

    Screen("Fotos importieren (${files.size})", onBack = { if (!running) onBack() }, bottomBar = {
        Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
                if (running) {
                    Text("Verarbeite ${progress + 1} von ${used.size} – Kennzeichen, Plakette, Fremdfahrzeuge …",
                        style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = { if (used.isEmpty()) 0f else progress.toFloat() / used.size },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    )
                } else {
                    if (dupes.isNotEmpty()) Text("Doppelt zugeordnet – nur das letzte Bild wird verwendet.",
                        color = Color(0xFFE65100), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pick() }) { Text("Weitere wählen") }
                        Button(onClick = {
                            running = true; progress = 0
                            scope.launch {
                                files.forEachIndexed { i, f ->
                                    val id = assign.getOrNull(i) ?: return@forEachIndexed
                                    runCatching { vm.autoProcess(id, f) }
                                    progress++
                                }
                                files.forEach { it.delete() }
                                Toast.makeText(ctx, "$progress Fotos importiert und geschwärzt", Toast.LENGTH_LONG).show()
                                running = false
                                onBack()
                            }
                        }, enabled = used.isNotEmpty() && !loading) { Text("Importieren (${used.size})") }
                    }
                }
            }
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            item {
                Text(
                    "Ordne jedes Bild einem Motiv zu. Vorgeschlagen sind die noch fehlenden Motive. " +
                            "Kennzeichen, Plakette und Fremdfahrzeuge werden automatisch entfernt – " +
                            "nachbearbeiten kannst du jedes Foto später über „Schwärzen“.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            itemsIndexed(files, key = { _, f -> f.path }) { i, f ->
                var open by remember { mutableStateOf(false) }
                val sel = assign.getOrNull(i)
                val selShot = shots.firstOrNull { it.id == sel }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumb(f, 0, 84.dp, 320)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Box {
                            OutlinedButton(onClick = { open = true }, enabled = !running) {
                                Text(selShot?.title ?: "Nicht verwenden", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            DropdownMenu(open, { open = false }) {
                                DropdownMenuItem(text = { Text("Nicht verwenden") }, onClick = {
                                    assign = assign.toMutableList().also { it[i] = null }; open = false
                                })
                                shots.forEach { s ->
                                    val mark = when {
                                        vm.hasPhoto(s.id) -> "  ✓ vorhanden"
                                        s.id in used && s.id != sel -> "  • zugeordnet"
                                        else -> ""
                                    }
                                    DropdownMenuItem(text = { Text(s.title + mark) }, onClick = {
                                        assign = assign.toMutableList().also { it[i] = s.id }; open = false
                                    })
                                }
                            }
                        }
                        when {
                            sel != null && sel in dupes -> Text("doppelt", color = Color(0xFFE65100), style = MaterialTheme.typography.labelSmall)
                            sel != null && vm.hasPhoto(sel) -> Text("ersetzt vorhandenes Foto", color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(start = 112.dp))
            }
        }
    }
}
