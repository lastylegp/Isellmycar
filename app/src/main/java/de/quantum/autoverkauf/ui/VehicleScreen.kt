package de.quantum.autoverkauf.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import de.quantum.autoverkauf.data.RegData
import de.quantum.autoverkauf.data.RegistrationReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.Condition
import de.quantum.autoverkauf.data.FEATURES
import de.quantum.autoverkauf.data.Fuel
import de.quantum.autoverkauf.data.Gear
import de.quantum.autoverkauf.data.Vehicle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VehicleScreen(vm: AppViewModel, onBack: () -> Unit) {
    val v0 = vm.vehicle
    fun n(i: Int) = if (i > 0) i.toString() else ""
    var make by rememberSaveable { mutableStateOf(v0.make) }
    var model by rememberSaveable { mutableStateOf(v0.model) }
    var variant by rememberSaveable { mutableStateOf(v0.variant) }
    var regM by rememberSaveable { mutableStateOf(n(v0.regMonth)) }
    var regY by rememberSaveable { mutableStateOf(n(v0.regYear)) }
    var km by rememberSaveable { mutableStateOf(n(v0.mileageKm)) }
    var kw by rememberSaveable { mutableStateOf(n(v0.powerKw)) }
    var hu by rememberSaveable { mutableStateOf(v0.huMonths.toString()) }
    var owners by rememberSaveable { mutableStateOf(n(v0.owners)) }
    var fuel by rememberSaveable { mutableStateOf(v0.fuel) }
    var gear by rememberSaveable { mutableStateOf(v0.gear) }
    var cond by rememberSaveable { mutableStateOf(v0.condition) }
    var featsRaw by rememberSaveable { mutableStateOf(v0.features.joinToString("|")) }
    val feats = featsRaw.split("|").filter { it.isNotEmpty() }.toSet()
    var defects by rememberSaveable { mutableStateOf(v0.defects.joinToString("\n")) }
    var notes by rememberSaveable { mutableStateOf(v0.notes) }

    fun digits(s: String) = s.filter { it.isDigit() }

    // ---- Fahrzeugschein (ZB I) per Texterkennung
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<RegData?>(null) }
    val camFile = remember { File(ctx.cacheDir, "zb1_cam.jpg") }
    val camUri = remember { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", camFile) }

    fun runOcr(f: File) {
        scanning = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { RegistrationReader.read(f) }.getOrNull() }
            f.delete() // nur die temporäre Kopie in der App – nie das Galeriefoto
            scanning = false
            if (r == null || r.isEmpty()) Toast.makeText(ctx, "Nichts erkannt – Schein flach, hell und scharf fotografieren.", Toast.LENGTH_LONG).show()
            else found = r
        }
    }
    val takePic = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) runOcr(camFile) }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { g -> if (g) takePic.launch(camUri) }
    val pickReg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val f = File(ctx.cacheDir, "zb1_imp.jpg")
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } != null }
                    .getOrDefault(false)
            }
            if (ok) runOcr(f)
        }
    }
    fun save() {
        vm.updateVehicle(
            Vehicle(
                make = make.trim(), model = model.trim(), variant = variant.trim(),
                regMonth = regM.toIntOrNull()?.takeIf { it in 1..12 } ?: 0,
                regYear = regY.toIntOrNull() ?: 0,
                mileageKm = km.toIntOrNull() ?: 0, powerKw = kw.toIntOrNull() ?: 0,
                fuel = fuel, gear = gear, condition = cond,
                huMonths = hu.toIntOrNull() ?: 0, owners = owners.toIntOrNull() ?: 0,
                features = feats,
                defects = defects.lines().map { it.trim() }.filter { it.isNotEmpty() },
                notes = notes.trim(),
                homeZip = vm.vehicle.homeZip, radiusKm = vm.vehicle.radiusKm, yearSpan = vm.vehicle.yearSpan
            )
        )
    }
    val saveAndBack = { save(); onBack() }
    BackHandler(onBack = saveAndBack)

    Screen("Fahrzeugdaten", onBack = saveAndBack, actions = {
        IconButton(onClick = saveAndBack) { Icon(Icons.Default.Check, "Speichern") }
    }) { pad ->
        Column(
            Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionCard("Aus Fahrzeugschein übernehmen") {
                Text("Liest Marke (D.1), Handelsname (D.3), Erstzulassung (B), kW (P.2) und Kraftstoff (P.3). " +
                        "Halter, Adresse und FIN werden ignoriert.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { camPerm.launch(Manifest.permission.CAMERA) }, enabled = !scanning) { Text("Fotografieren") }
                    OutlinedButton(onClick = {
                        pickReg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, enabled = !scanning) { Text("Aus Galerie") }
                }
                if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            OutlinedTextField(make, { make = it }, label = { Text("Marke (z. B. BMW, VW)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it }, label = { Text("Modell (z. B. 320i, Golf)") }, singleLine = true,
                isError = make.isNotBlank() && model.isBlank(),
                supportingText = { if (make.isNotBlank() && model.isBlank()) Text("Pflicht für die Preisermittlung") },
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(variant, { variant = it }, label = { Text("Variante (z. B. d Touring M Sport)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(regM, { regM = digits(it).take(2) }, label = { Text("EZ Monat") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(regY, { regY = digits(it).take(4) }, label = { Text("EZ Jahr") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(km, { km = digits(it).take(7) }, label = { Text("km-Stand") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(kw, { kw = digits(it).take(4) }, label = { Text("Leistung kW") }, singleLine = true,
                    supportingText = { kw.toIntOrNull()?.let { Text("= ${(it * 1.35962).toInt()} PS") } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hu, { hu = digits(it).take(2) }, label = { Text("HU noch (Monate)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(owners, { owners = digits(it).take(2) }, label = { Text("Vorbesitzer") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }

            Label("Kraftstoff")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Fuel.entries.forEach { f -> FilterChip(fuel == f, { fuel = f }, label = { Text(f.label) }) }
            }
            Label("Getriebe")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Gear.entries.forEach { g -> FilterChip(gear == g, { gear = g }, label = { Text(g.label) }) }
            }
            Label("Zustand")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Condition.entries.forEach { c -> FilterChip(cond == c, { cond = c }, label = { Text(c.label) }) }
            }
            Text(cond.hint, style = MaterialTheme.typography.bodySmall)

            Label("Ausstattung (erzeugt passende Foto-Aufgaben)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FEATURES.forEach { f ->
                    FilterChip(f in feats, { featsRaw = (if (f in feats) feats - f else feats + f).joinToString("|") }, label = { Text(f) })
                }
            }

            OutlinedTextField(defects, { defects = it }, label = { Text("Mängel / Macken – eine pro Zeile") },
                placeholder = { Text("Kratzer Stoßstange hinten links\nSteinschlag Frontscheibe") },
                minLines = 3, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text("Sonstiges fürs Inserat") },
                minLines = 2, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(24.dp))
        }
    }

    found?.let { r ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text("Erkannt im Fahrzeugschein") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Marke: " + (r.make ?: "nicht erkannt"), color = if (r.make == null) MaterialTheme.colorScheme.error else Color.Unspecified)
                    Text("Modell: " + (r.model ?: "nicht erkannt – bitte selbst eintragen"),
                        color = if (r.model == null) MaterialTheme.colorScheme.error else Color.Unspecified)
                    r.regYear?.let { y -> Text("Erstzulassung: " + (r.regMonth?.let { "%02d/".format(it) } ?: "") + y) }
                    r.kw?.let { Text("Leistung: $it kW (${(it * 1.35962).toInt()} PS)") }
                    r.fuel?.let { Text("Kraftstoff: ${it.label}") }
                    Text("km-Stand und Getriebe stehen nicht im Schein – bitte selbst eintragen.",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton({
                    r.make?.let { make = it }; r.model?.let { model = it }
                    r.regMonth?.let { regM = it.toString() }; r.regYear?.let { regY = it.toString() }
                    r.kw?.let { kw = it.toString() }; r.fuel?.let { fuel = it }
                    found = null
                }) { Text("Übernehmen") }
            },
            dismissButton = { TextButton({ found = null }) { Text("Verwerfen") } }
        )
    }
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
