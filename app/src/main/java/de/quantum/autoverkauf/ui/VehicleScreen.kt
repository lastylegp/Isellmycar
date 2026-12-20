package de.quantum.autoverkauf.ui

import androidx.activity.compose.BackHandler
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
                notes = notes.trim()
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
            OutlinedTextField(make, { make = it }, label = { Text("Marke (z. B. BMW, VW)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it }, label = { Text("Modell (z. B. 320, Golf)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
