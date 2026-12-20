package de.quantum.autoverkauf.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Done
import android.widget.Toast
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.ShotCatalog

@Composable
fun ShotListScreen(
    vm: AppViewModel, onBack: () -> Unit,
    onShot: (String) -> Unit, onEdit: (String) -> Unit, onPick: (String) -> Unit,
    onImport: () -> Unit
) {
    val ctx = LocalContext.current
    val shots = vm.shots
    val hints = vm.hints()
    var showTips by remember { mutableStateOf(false) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    val (done, total) = vm.requiredDone()

    Screen("Fotos  $done/$total", onBack, actions = {
        IconButton(onClick = { showTips = true }) { Icon(Icons.Default.Info, "Tipps") }
        IconButton(onClick = onImport) { Icon(Icons.Default.Add, "Mehrere aus Galerie importieren") }
        IconButton(onClick = {
            vm.exportAll()
            Toast.makeText(ctx, "Gespeichert in Bilder/Ich verkaufe mein Auto", Toast.LENGTH_SHORT).show()
        }) { Icon(Icons.Default.Done, "In Galerie speichern") }
        IconButton(onClick = { sharePhotos(ctx, vm) }) { Icon(Icons.Default.Share, "Teilen") }
    }) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            if (hints.isNotEmpty()) item {
                SectionCard("Was noch fehlt", Modifier.padding(16.dp)) {
                    hints.take(8).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    if (hints.size > 8) Text("… und ${hints.size - 8} weitere")
                }
            }
            shots.groupBy { it.cat }.forEach { (cat, list) ->
                item {
                    Text(
                        cat.label, style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
                    )
                }
                items(list, key = { it.id }) { s ->
                    val has = vm.hasPhoto(s.id)
                    val warn = has && !vm.warnings[s.id].isNullOrEmpty()
                    Row(
                        Modifier.fillMaxWidth().clickable { onShot(s.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Thumb(vm.photoFile(s.id), vm.photoVersion, 64.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                s.title + when {
                                    vm.isSkipped(s.id) && !has -> "  (übersprungen)"
                                    s.required -> ""
                                    else -> "  (optional)"
                                },
                                fontWeight = if (s.required && !vm.isSkipped(s.id)) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (vm.isSkipped(s.id) && !has) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified
                            )
                            Text(
                                if (warn) vm.warnings[s.id]!!.joinToString(" ") else s.tip,
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = if (warn) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val skip = vm.isSkipped(s.id)
                        when {
                            !has -> Box {
                                var menu by remember { mutableStateOf(false) }
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Optionen") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text("Fotografieren") }, onClick = { menu = false; onShot(s.id) })
                                    DropdownMenuItem(text = { Text("Aus Galerie") }, onClick = { menu = false; onPick(s.id) })
                                    if (s.required) DropdownMenuItem(
                                        text = { Text(if (skip) "Doch aufnehmen" else "Überspringen (gibt es nicht)") },
                                        onClick = { menu = false; vm.setSkipped(s.id, !skip) })
                                }
                            }
                            warn -> IconButton(onClick = { deleteId = s.id }) { Icon(Icons.Default.Warning, "Warnung", tint = Color(0xFFE65100)) }
                            has -> IconButton(onClick = { deleteId = s.id }) { Icon(Icons.Default.CheckCircle, "Erledigt", tint = Color(0xFF2E7D32)) }
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 92.dp))
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showTips) AlertDialog(
        onDismissRequest = { showTips = false },
        confirmButton = { TextButton({ showTips = false }) { Text("OK") } },
        title = { Text("So werden die Fotos gut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ShotCatalog.generalTips.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    )

    deleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(shots.firstOrNull { it.id == id }?.title ?: "Foto") },
            text = { Text(vm.warnings[id]?.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: "Foto ist aufgenommen.") },
            confirmButton = {
                Row {
                    if (vm.origFile(id).exists()) TextButton({ deleteId = null; onEdit(id) }) { Text("Schwärzen") }
                    TextButton({ deleteId = null; onPick(id) }) { Text("Galerie") }
                    TextButton({ deleteId = null; onShot(id) }) { Text("Neu") }
                }
            },
            dismissButton = { TextButton({ vm.deletePhoto(id); deleteId = null }) { Text("Löschen") } }
        )
    }
}
