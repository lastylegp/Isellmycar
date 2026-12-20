package de.quantum.autoverkauf.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.FEATURES
import de.quantum.autoverkauf.data.Vehicle
import de.quantum.autoverkauf.data.fmtEuro
import de.quantum.autoverkauf.data.fmtKm

fun buildAdText(v: Vehicle, price: Int?): String = buildString {
    appendLine(v.title().ifBlank { "Fahrzeug" })
    appendLine(
        listOfNotNull(
            "EZ ${v.regText()}",
            if (v.mileageKm > 0) fmtKm(v.mileageKm) else null,
            if (v.powerKw > 0) "${v.powerKw} kW (${(v.powerKw * 1.35962).toInt()} PS)" else null,
            v.fuel.label, v.gear.label
        ).joinToString(" · ")
    )
    val extra = listOfNotNull(
        if (v.huMonths > 0) "HU noch ${v.huMonths} Monate" else null,
        if (v.owners > 0) "${v.owners}. Hand" else null
    )
    if (extra.isNotEmpty()) appendLine(extra.joinToString(" · "))
    price?.let { appendLine("Preis: ${fmtEuro(it)} VB") }
    appendLine()
    val feats = FEATURES.filter { it in v.features }
    if (feats.isNotEmpty()) {
        appendLine("Ausstattung:")
        feats.forEach { appendLine("– $it") }
        appendLine()
    }
    appendLine("Zustand: ${v.condition.label} – ${v.condition.hint}.")
    if (v.defects.isEmpty()) appendLine("Keine bekannten Mängel.")
    else {
        appendLine("Bekannte Mängel (siehe Fotos):")
        v.defects.forEach { appendLine("– $it") }
    }
    if (v.notes.isNotBlank()) { appendLine(); appendLine(v.notes) }
    appendLine()
    appendLine("Besichtigung und Probefahrt nach Absprache.")
    append("Privatverkauf unter Ausschluss jeglicher Sachmängelhaftung.")
}

@Composable
fun AdTextScreen(vm: AppViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var text by rememberSaveable { mutableStateOf(buildAdText(vm.vehicle, vm.estimate()?.askPrice)) }

    fun share() {
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        ctx.startActivity(Intent.createChooser(i, "Inseratstext teilen"))
    }

    Screen("Inseratstext", onBack, actions = {
        IconButton(onClick = { share() }) { Icon(Icons.Default.Share, "Teilen") }
    }) { pad ->
        Column(
            Modifier.padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 14)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    clip.setText(AnnotatedString(text))
                    Toast.makeText(ctx, "Kopiert", Toast.LENGTH_SHORT).show()
                }) { Text("Kopieren") }
                OutlinedButton(onClick = { text = buildAdText(vm.vehicle, vm.estimate()?.askPrice) }) { Text("Neu erzeugen") }
            }
        }
    }
}
