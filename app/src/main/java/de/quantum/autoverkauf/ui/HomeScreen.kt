package de.quantum.autoverkauf.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.fmtEuro
import de.quantum.autoverkauf.data.fmtKm

@Composable
fun HomeScreen(vm: AppViewModel, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val v = vm.vehicle
    val (done, total) = vm.requiredDone()
    val hints = vm.hints()
    val est = remember(v, vm.listings.size) { vm.estimate() }

    Screen("Ich verkaufe mein Auto", onBack = null) { pad ->
        LazyColumn(
            Modifier.padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            item {
                SectionCard("1 · Fahrzeug") {
                    if (v.make.isBlank()) Text("Noch keine Daten eingetragen.")
                    else {
                        Text(v.title(), style = MaterialTheme.typography.titleLarge)
                        Text(
                            listOf(
                                "EZ ${v.regText()}",
                                if (v.mileageKm > 0) fmtKm(v.mileageKm) else null,
                                if (v.powerKw > 0) "${v.powerKw} kW (${(v.powerKw * 1.35962).toInt()} PS)" else null,
                                v.fuel.label, v.gear.label
                            ).filterNotNull().joinToString(" · ")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { go("vehicle") }) { Text(if (v.make.isBlank()) "Daten eingeben" else "Bearbeiten") }
                }
            }
            item {
                SectionCard("2 · Fotos") {
                    Text("$done von $total Pflichtfotos")
                    LinearProgressIndicator(
                        progress = { if (total == 0) 0f else done.toFloat() / total },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                    hints.take(4).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    if (hints.size > 4) Text("… und ${hints.size - 4} weitere", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { go("shots") }) { Text("Foto-Assistent") }
                        vm.nextMissing()?.let { s ->
                            OutlinedButton(onClick = { go("camera/${s.id}") }) { Text("Nächstes Foto") }
                        }
                    }
                }
            }
            item {
                SectionCard("3 · Preis") {
                    if (est == null) {
                        Text("${vm.listings.size} Vergleichsangebote gesammelt – mindestens 3 vergleichbare nötig.")
                    } else {
                        Text("Empfohlener Inseratspreis", style = MaterialTheme.typography.labelMedium)
                        Text(fmtEuro(est.askPrice), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Schmerzgrenze ca. ${fmtEuro(est.floor)} · basiert auf ${est.used.size} Angeboten")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { go("price") }) { Text("Preis ermitteln") }
                }
            }
            item {
                SectionCard("4 · Inserat") {
                    Text("Inseratstext erzeugen und Fotos in der richtigen Reihenfolge (Titelbild zuerst) an mobile.de / AutoScout24 / Kleinanzeigen teilen.")
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { go("ad") }) { Text("Inseratstext") }
                        OutlinedButton(onClick = { sharePhotos(ctx, vm) }) {
                            Icon(Icons.Default.Share, null); Text(" Fotos teilen")
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

fun sharePhotos(ctx: Context, vm: AppViewModel) {
    val uris: List<Uri> = vm.shots.map { vm.photoFile(it.id) }.filter { it.exists() }
        .map { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) }
    if (uris.isEmpty()) {
        Toast.makeText(ctx, "Noch keine Fotos aufgenommen.", Toast.LENGTH_SHORT).show(); return
    }
    val i = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/jpeg"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(i, "Fotos teilen (${uris.size})"))
}
