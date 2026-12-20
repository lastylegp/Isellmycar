package de.quantum.autoverkauf.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.FEATURES
import de.quantum.autoverkauf.data.fmtEuro
import de.quantum.autoverkauf.data.fmtKm
import de.quantum.autoverkauf.photo.loadBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun PhotoView(file: File, version: Int, modifier: Modifier) {
    val bmp by produceState<ImageBitmap?>(null, file, version) {
        value = withContext(Dispatchers.IO) { loadBitmap(file, 1600)?.asImageBitmap() }
    }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Vorschau, wie das Inserat aussehen könnte – neutrales Layout, kein Portal-Branding. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ListingPreviewScreen(vm: AppViewModel, onBack: () -> Unit) {
    val v = vm.vehicle
    val est = remember(v, vm.listingsVersion) { vm.estimate() }
    val photos = vm.shots.map { vm.photoFile(it.id) }.filter { vm.photoVersion; it.exists() }
    val ps = (v.powerKw * 1.35962).toInt()

    Screen("Inserat-Vorschau", onBack) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            item {
                if (photos.isEmpty()) {
                    Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(BrandGradient), contentAlignment = Alignment.Center) {
                        Text("Noch keine Fotos", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    val pager = rememberPagerState { photos.size }
                    Box {
                        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(4f / 3f)) { i ->
                            PhotoView(photos[i], vm.photoVersion, Modifier.fillMaxSize())
                        }
                        Text(
                            "${pager.currentPage + 1} / ${photos.size}", color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                                .clip(RoundedCornerShape(50)).background(Color(0x99000000))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(listOf(v.make, v.model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Dein Auto" },
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (v.variant.isNotBlank()) Text(v.variant, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(est?.let { fmtEuro(it.askPrice) } ?: "Preis folgt", style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        if (est != null) Text("  VB", style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (v.regYear > 0) Pill("EZ ${v.regText()}")
                        if (v.mileageKm > 0) Pill(fmtKm(v.mileageKm))
                        if (v.powerKw > 0) Pill("${v.powerKw} kW ($ps PS)")
                        Pill(v.fuel.label); Pill(v.gear.label)
                    }
                }
            }
            item {
                SectionCard("Technische Daten", Modifier.padding(horizontal = 16.dp)) {
                    Fact("Erstzulassung", v.regText())
                    Fact("Kilometerstand", if (v.mileageKm > 0) fmtKm(v.mileageKm) else "–")
                    Fact("Leistung", if (v.powerKw > 0) "${v.powerKw} kW ($ps PS)" else "–")
                    Fact("Kraftstoff", v.fuel.label)
                    Fact("Getriebe", v.gear.label)
                    Fact("HU", if (v.huMonths > 0) "noch ${v.huMonths} Monate" else "fällig")
                    if (v.owners > 0) Fact("Fahrzeughalter", "${v.owners}")
                    Fact("Zustand", v.condition.label)
                }
            }
            val feats = FEATURES.filter { it in v.features }
            if (feats.isNotEmpty()) item {
                SectionCard("Ausstattung", Modifier.padding(16.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        feats.forEach { Pill(it) }
                    }
                }
            }
            item {
                SectionCard("Beschreibung", Modifier.padding(16.dp)) {
                    Text(buildAdText(v, est?.askPrice), style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                Text(
                    "Privatanbieter · Vorschau – die Darstellung im jeweiligen Portal weicht ab.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
                )
            }
        }
    }
}

@Composable
private fun Fact(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}
