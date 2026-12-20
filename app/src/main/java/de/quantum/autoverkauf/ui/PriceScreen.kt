package de.quantum.autoverkauf.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.Listing
import de.quantum.autoverkauf.data.fmtEuro
import de.quantum.autoverkauf.data.fmtKm
import de.quantum.autoverkauf.price.Estimate
import de.quantum.autoverkauf.price.Portal
import de.quantum.autoverkauf.price.PriceEstimator

@Composable
fun PriceScreen(vm: AppViewModel, onBack: () -> Unit, openPortal: (Portal) -> Unit, openListing: (Listing) -> Unit) {
    val ctx = LocalContext.current
    val v = vm.vehicle
    val n = vm.listings.size
    val ver = vm.listingsVersion
    val est = remember(v, ver) { vm.estimate() }
    val geoVer = vm.geo.size
    val comps = remember(v, ver, geoVer) { vm.listings.filter { PriceEstimator.isComparable(v, it, vm.distanceOf(it)) }.sortedBy { it.price } }
    LaunchedEffect(ver, v.homeZip) { vm.resolveZips() }
    var confirmClear by remember { mutableStateOf(false) }
    val check = remember { CheckState() }
    var checkRun by remember { mutableStateOf(0) }
    EquipmentChecker(vm, comps, checkRun, check)
    val unchecked = comps.count { (!it.checked || it.checkVer < CHECK_VER) && it.url.isNotBlank() }

    Screen("Preis ermitteln", onBack, actions = {
        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Default.Delete, "Liste leeren") }
    }) { pad ->
        LazyColumn(
            Modifier.padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            if (!v.isBasicComplete) item {
                SectionCard("Fahrzeugdaten fehlen") {
                    Text("Fehlt: " + v.missingFields().joinToString(", ") + ". Ohne diese Angaben kann nicht sinnvoll verglichen werden.")
                }
            }
            item { RadiusCard(vm) }
            item { YearSpanCard(vm) }
            item {
                SectionCard("Vergleichsangebote sammeln") {
                    Text(
                        "Öffnet die Portalsuche mit deinen Daten. Dort ggf. Cookie-Banner bestätigen und Filter nachschärfen, " +
                                "dann „Seite übernehmen“ oder „Auto“ (blättert bis zu 8 Seiten – mehr Angebote = genauere Ausstattungswerte).",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Portal.entries.forEach { p -> Button(onClick = { openPortal(p) }) { Text(p.label) } }
                    }
                    Spacer(Modifier.height(8.dp))
                    val bySrc = vm.listings.groupingBy { it.source }.eachCount()
                    Text(
                        "Gesammelt: $n (" + Portal.entries.joinToString(", ") { "${it.label} ${bySrc[it.label] ?: 0}" } +
                                ") – vergleichbar: ${comps.size}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (comps.isNotEmpty()) item {
                SectionCard("Ausstattung der Vergleichsautos") {
                    when {
                        check.running -> {
                            Text("Prüfe Inserat ${check.done + 1} von ${check.total} – lese komplette Ausstattungsliste …",
                                style = MaterialTheme.typography.bodyMedium)
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { if (check.total == 0) 0f else check.done.toFloat() / check.total },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            )
                            androidx.compose.material3.OutlinedButton(onClick = { check.stop = true }) { Text("Stopp") }
                        }
                        unchecked == 0 -> Text("✓ Alle ${comps.size} vergleichbaren Autos geprüft – Ausstattung abgeglichen, Schäden markiert.",
                            style = MaterialTheme.typography.bodyMedium, color = BrandTeal, fontWeight = FontWeight.SemiBold)
                        else -> {
                            Text("$unchecked von ${comps.size} Inseraten noch nicht im Detail geprüft.", style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { checkRun++ }, modifier = Modifier.padding(top = 8.dp)) { Text("Jetzt prüfen") }
                        }
                    }
                }
            }
            item {
                if (est == null) SectionCard("Noch keine Schätzung") {
                    Text("Mindestens 3 vergleichbare Angebote nötig (EZ ±${v.effYearSpan()} Jahre, km ±${if (v.isClassic) 60 else 40} %, Leistung ±15 %).")
                } else EstimateCard(est, vm.vehicle.mileageKm, vm.vehicle.features.isNotEmpty())
            }
            if (comps.isNotEmpty()) {
                item { Text("Vergleichbare Angebote (${comps.size})", style = MaterialTheme.typography.titleSmall) }
                item {
                    Text("Antippen öffnet das Inserat – so kannst du Zustand und Ausstattung selbst vergleichen.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val dmgCount = comps.count { it.damage.isNotEmpty() }
                if (dmgCount > 0) item {
                    Text("⚠ $dmgCount Angebot(e) mit Schadenshinweis – " +
                            (if (v.condition == de.quantum.autoverkauf.data.Condition.MAENGEL) "werden mitgerechnet (dein Auto hat Mängel)."
                            else "nicht im Preis berücksichtigt."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                items(comps, key = { it.key }) { l -> ListingRow(l, v.features, vm.distanceOf(l)) {
                    if (l.url.isNotBlank()) openListing(l)
                    else android.widget.Toast.makeText(ctx, "Für dieses Angebot wurde kein Link erkannt.", android.widget.Toast.LENGTH_SHORT).show()
                } }
            }
            item {
                Text(
                    "Hinweis: Portalpreise sind Angebotspreise, keine Verkaufspreise – überwiegend von Händlern inkl. " +
                            "Gewährleistung. Privat wird meist etwas darunter verkauft; das ist im empfohlenen Preis berücksichtigt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Alle $n Angebote löschen?") },
        text = { Text("Sinnvoll, wenn du Fahrzeugdaten stark geändert hast.") },
        confirmButton = { TextButton({ vm.clearListings(); confirmClear = false }) { Text("Löschen") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Abbrechen") } }
    )
}

@Composable
private fun EstimateCard(e: Estimate, ownKm: Int, hasFeatures: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(BrandGradient).padding(22.dp)) {
            Column {
                Text("EMPFOHLENER INSERATSPREIS (VB)", color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(fmtEuro(e.askPrice), color = Color.White, style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    HeroStat("Schmerzgrenze", fmtEuro(e.floor))
                    HeroStat("Schnellverkauf", fmtEuro(e.quick))
                    HeroStat("Marktniveau", fmtEuro(e.market))
                }
                Spacer(Modifier.height(10.dp))
                Text("Günstiger als ${100 - e.askPercentile} % der ${e.used.size} Vergleichsangebote",
                    color = BrandAmber, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        SectionCard("Ausstattung im Preis") {
            if (!hasFeatures) Text("Keine Ausstattung eingetragen – trag sie unter Fahrzeugdaten ein, sie fließt in den Preis ein.",
                style = MaterialTheme.typography.bodyMedium)
            else {
                e.equipDetails.forEach { l ->
                    KV(l.name + if (l.market) "  · Markt (${l.n})" else "  · Richtwert",
                        (if (l.euro >= 0) "+ " else "− ") + fmtEuro(kotlin.math.abs(l.euro)))
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                KV("Ausstattung gesamt", "+ ${fmtEuro(e.equipEuro)} (%.1f %%)".format(e.equipOwn * 100))
                Text("„Markt“ = aus den gesammelten Angeboten mit/ohne Merkmal berechnet (Zahl = Angebote mit Merkmal). " +
                        "„Richtwert“ = noch zu wenig Angebote; je mehr du sammelst, desto mehr zählt der Markt.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Vergleichsangebote: Ø %.1f %% Ausstattungswert erkannt – wird herausgerechnet.".format(e.equipAvg * 100),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp))
        }
        SectionCard("Marktdaten") {
            KV("Spanne der Angebote (25–75 %)", "${fmtEuro(e.p25)} – ${fmtEuro(e.p75)}")
            KV("Median", fmtEuro(e.median))
            e.per10kKm?.let { KV("Preiseffekt je 10.000 km", fmtEuro(it)) }
            e.perYear?.let { KV("Preiseffekt je Jahr", fmtEuro(it)) }
            Text(e.method, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            ScatterChart(e, ownKm)
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun KV(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(v, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ScatterChart(e: Estimate, ownKm: Int) {
    val pts = e.used
    val minKm = minOf(pts.minOf { it.km }, ownKm).toFloat()
    val maxKm = maxOf(pts.maxOf { it.km }, ownKm).toFloat()
    val minP = minOf(pts.minOf { it.price }, e.askPrice).toFloat()
    val maxP = maxOf(pts.maxOf { it.price }, e.market).toFloat()
    val dot = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val own = Color(0xFFFF6F00)
    val axis = MaterialTheme.colorScheme.outline
    Column {
        Text("Preis über km-Stand (orange = dein Auto)", style = MaterialTheme.typography.labelMedium)
        Canvas(Modifier.fillMaxWidth().height(180.dp).padding(vertical = 6.dp)) {
            val pad = 6.dp.toPx()
            fun x(km: Float) = pad + (km - minKm) / (maxKm - minKm).coerceAtLeast(1f) * (size.width - 2 * pad)
            fun y(p: Float) = size.height - pad - (p - minP) / (maxP - minP).coerceAtLeast(1f) * (size.height - 2 * pad)
            drawLine(axis, Offset(pad, size.height - pad), Offset(size.width - pad, size.height - pad), 1.dp.toPx())
            drawLine(axis, Offset(pad, pad), Offset(pad, size.height - pad), 1.dp.toPx())
            pts.forEach { drawCircle(dot, 4.dp.toPx(), Offset(x(it.km.toFloat()), y(it.price.toFloat()))) }
            val ox = x(ownKm.toFloat())
            drawLine(own.copy(alpha = 0.5f), Offset(ox, pad), Offset(ox, size.height - pad), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
            drawCircle(own, 7.dp.toPx(), Offset(ox, y(e.askPrice.toFloat())))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(fmtKm(minKm.toInt()), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(fmtKm(maxKm.toInt()), style = MaterialTheme.typography.labelSmall)
        }
        Text("${fmtEuro(minP.toInt())} – ${fmtEuro(maxP.toInt())}", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ListingRow(l: Listing, own: Set<String>, dist: Double?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            NetImage(l.image, Modifier.width(96.dp).height(72.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(l.title.ifBlank { "(ohne Titel)" }, maxLines = 2, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold)
                if (l.damage.isNotEmpty()) Text(
                    "⚠ " + l.damage.joinToString(", "),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.error)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(fmtEuro(l.price), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary)
                Text(
                    listOfNotNull(
                        if (l.regYear > 0) "EZ " + (if (l.regMonth > 0) "%02d/".format(l.regMonth) else "") + l.regYear else null,
                        fmtKm(l.km), if (l.kw > 0) "${l.kw} kW" else null, l.source,
                        dist?.let { "≈ ${it.toInt()} km entfernt" } ?: l.zip.takeIf { it.isNotBlank() }?.let { "PLZ $it" }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (own.isNotEmpty() && l.checked) {
                    val same = own.count { it in l.features }
                    Text("Ausstattung: $same von ${own.size} wie bei dir",
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = if (same * 2 >= own.size) BrandTeal else MaterialTheme.colorScheme.error)
                    val missing = own.filter { it !in l.features }
                    if (missing.isNotEmpty()) Text("fehlt: " + missing.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    val extra = l.features.filter { it !in own }
                    if (extra.isNotEmpty()) Text("zusätzlich: " + extra.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, maxLines = 2)
                } else if (!l.checked) Text("Ausstattung wird geprüft …", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (l.features.isNotEmpty()) Text(
                    l.features.joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary, maxLines = 2
                )
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp))
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RadiusCard(vm: AppViewModel) {
    val v = vm.vehicle
    var zip by remember(v.homeZip) { mutableStateOf(v.homeZip) }
    SectionCard("Umkreis – lokale Marktlage") {
        androidx.compose.material3.OutlinedTextField(
            zip, { z -> zip = z.filter { it.isDigit() }.take(5); if (zip.length == 5 || zip.isEmpty()) vm.updateVehicle(v.copy(homeZip = zip)) },
            label = { Text("Deine PLZ") }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            supportingText = {
                Text(when {
                    zip.length != 5 -> "Für Entfernung und Umkreis-Suche"
                    vm.homeGeo() == null -> "Ort wird ermittelt …"
                    else -> "✓ Ort gefunden"
                })
            },
            modifier = Modifier.fillMaxWidth()
        )
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(50, 100, 200, 0).forEach { r ->
                androidx.compose.material3.FilterChip(v.radiusKm == r, { vm.updateVehicle(v.copy(radiusKm = r)) },
                    label = { Text(if (r == 0) "Bundesweit" else "$r km") }, enabled = r == 0 || zip.length == 5)
            }
        }
        Text(
            if (v.radiusKm > 0) "Portalsuche und Preis nur mit Autos im Umkreis von ${v.radiusKm} km. Nach Änderung neu sammeln."
            else "Bundesweit – Entfernung wird je Angebot angezeigt.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun YearSpanCard(vm: AppViewModel) {
    val v = vm.vehicle
    SectionCard("Baujahr-Spanne") {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 1, 2, 3, 5, 10, 15).forEach { s ->
                val auto = if (v.ageYears >= 25) 5 else 2
                androidx.compose.material3.FilterChip(v.yearSpan == s, { vm.updateVehicle(v.copy(yearSpan = s)) },
                    label = { Text(if (s == 0) "Auto (±$auto)" else "±$s J.") })
            }
        }
        Text(
            (if (v.regYear > 0) "Vergleich mit EZ ${v.regYear - v.effYearSpan()}–${v.regYear + v.effYearSpan()}. " else "") +
                (if (v.isClassic) "Oldtimer: km-Stand zählt weniger (±60 %). " else "") +
                "Für seltene Fahrzeuge/Oldtimer größere Spanne wählen – das Alter wird im Preis herausgerechnet. Nach Änderung neu sammeln.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
