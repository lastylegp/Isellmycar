package de.quantum.autoverkauf.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.Vehicle
import de.quantum.autoverkauf.data.fmtEuro
import de.quantum.autoverkauf.data.fmtKm
import de.quantum.autoverkauf.price.Estimate

@Composable
fun HomeScreen(vm: AppViewModel, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val v = vm.vehicle
    val (done, total) = vm.requiredDone()
    val hints = vm.hints()
    val est = remember(v, vm.listingsVersion) { vm.estimate() }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }
        item { Hero(v, est, done, total) }
        item {
            SectionCard("Fahrzeug", step = 1, done = v.isBasicComplete) {
                if (v.make.isBlank()) Text("Daten eingeben oder direkt aus dem Fahrzeugschein übernehmen.",
                    style = MaterialTheme.typography.bodyMedium)
                else Text(
                    listOf(v.fuel.label, v.gear.label, v.condition.label,
                        if (v.features.isNotEmpty()) "${v.features.size} Ausstattungsmerkmale" else null)
                        .filterNotNull().joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (v.make.isNotBlank() && !v.isBasicComplete) Text(
                    "Fehlt: " + v.missingFields().joinToString(", ") + " – ohne das keine Preisermittlung",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { go("vehicle") }) { Text(if (v.make.isBlank()) "Daten eingeben" else "Bearbeiten") }
            }
        }
        item {
            SectionCard("Fotos", step = 2, done = total > 0 && done == total) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$done / $total", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("  Pflichtfotos", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else done.toFloat() / total },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).height(8.dp).clip(RoundedCornerShape(50)),
                    color = BrandTeal, trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                hints.take(3).forEach {
                    Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                }
                if (hints.size > 3) Text("… und ${hints.size - 3} weitere", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { go("shots") }) { Text("Foto-Assistent") }
                    FilledTonalButton(onClick = { go("import") }) { Text("Aus Galerie") }
                }
            }
        }
        item {
            SectionCard("Preis", step = 3, done = est != null) {
                if (est == null) Text(
                    "${vm.listings.size} Vergleichsangebote gesammelt – mindestens 3 vergleichbare nötig.",
                    style = MaterialTheme.typography.bodyMedium
                ) else Text(
                    "Spanne ${fmtEuro(est.p25)} – ${fmtEuro(est.p75)} · ${est.used.size} Vergleichsangebote",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { go("price") }) { Text("Preis ermitteln") }
            }
        }
        item {
            SectionCard("Inserat", step = 4) {
                Text("Text erzeugen, Fotos in Inseratsreihenfolge teilen – liegen auch in Bilder/Ich verkaufe mein Auto.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { go("preview") }) { Text("Inserat-Vorschau ansehen") }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { go("ad") }) { Text("Inseratstext") }
                    FilledTonalButton(onClick = { sharePhotos(ctx, vm) }) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Text("  Fotos teilen")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hero(v: Vehicle, est: Estimate?, done: Int, total: Int) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(BrandGradient).padding(22.dp)) {
        Column {
            Text("ICH VERKAUFE MEIN AUTO", color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(v.title().ifBlank { "Dein Auto" }, color = Color.White,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (v.regYear > 0) Pill("EZ ${v.regText()}", onGradient = true)
                if (v.mileageKm > 0) Pill(fmtKm(v.mileageKm), onGradient = true)
                if (v.powerKw > 0) Pill("${(v.powerKw * 1.35962).toInt()} PS", onGradient = true)
                if (v.make.isNotBlank()) Pill(v.fuel.label, onGradient = true)
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Inseratspreis", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelLarge)
                    Text(est?.let { fmtEuro(it.askPrice) } ?: "–", color = Color.White,
                        style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    est?.let {
                        Text("Schmerzgrenze ${fmtEuro(it.floor)}", color = BrandAmber,
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { if (total == 0) 0f else done.toFloat() / total },
                        modifier = Modifier.size(64.dp), color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.22f), strokeWidth = 6.dp
                    )
                    Text("$done/$total", color = Color.White, style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold)
                }
            }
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
