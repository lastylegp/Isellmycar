package de.quantum.autoverkauf.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.price.ListingParser
import de.quantum.autoverkauf.price.Portal
import de.quantum.autoverkauf.price.SearchUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private const val NOT_FOUND_JS =
    "(function(){var t=(document.title+' '+(document.body?document.body.innerText.slice(0,1500):''));" +
    "return /seite nicht gefunden|seite nicht finden|page not found|\\b404\\b/i.test(t);})()"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalScreen(vm: AppViewModel, portal: Portal, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember {
        mutableStateOf("Cookie-Banner bestätigen, ggf. Filter (EZ, km) im Portal anpassen, dann übernehmen.")
    }
    val candidates = remember { SearchUrls.candidates(portal, vm.vehicle, vm.homeGeo()) }
    val startUrl = candidates.first()
    var candIdx by remember { mutableStateOf(0) }
    var finished by remember { mutableStateOf<String?>(null) }

    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = browserUserAgent(settings.userAgentString)
            noRequestedWith(this)
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { loading = true }
                override fun onPageFinished(view: WebView?, url: String?) {
                    loading = false
                    // "Seite nicht gefunden" erkennen -> nächstallgemeinere Such-URL laden
                    view?.evaluateJavascript(NOT_FOUND_JS) { r ->
                        if (r == "true" && candIdx < candidates.size - 1) {
                            candIdx++
                            status = "Seite gab es nicht – versuche allgemeinere Suche (${candIdx + 1}/${candidates.size}) …"
                            view.loadUrl(candidates[candIdx])
                        }
                    }
                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val s = request?.url?.scheme ?: return false
                    return s != "http" && s != "https" // App-Links (intent://, market://) blockieren
                }
            }
            // erst laden, wenn der WebView angehängt und vermessen ist – sonst rechnen Bildergalerien mit Höhe 0
            post { loadUrl(startUrl) }
        }
    }
    DisposableEffect(Unit) {
        onDispose { job?.cancel(); web.stopLoading(); web.destroy() }
    }
    BackHandler { if (web.canGoBack()) web.goBack() else onBack() }

    suspend fun eval(js: String): String? = suspendCancellableCoroutine { c ->
        web.evaluateJavascript(js) { if (c.isActive) c.resume(it) }
    }

    /** Scrollt die Seite durch (Lazy-Loading), liest alle Karten. Liefert (gefunden, neu). */
    suspend fun collectPage(): Pair<Int, Int> {
        for (i in 0 until 10) {
            val end = eval(ListingParser.SCROLL_JS)
            delay(450)
            if (end == "true") break
        }
        val raw = eval(ListingParser.EXTRACT_JS)
        val list = withContext(Dispatchers.Default) { ListingParser.parse(portal.label, raw) }
        return list.size to vm.addListings(list)
    }

    fun single() {
        job = scope.launch {
            val (found, added) = collectPage()
            status = if (found == 0) "Keine Angebote erkannt – Cookie-Banner/Captcha offen oder keine Treffer?"
            else "$found erkannt, $added neu · gesamt ${vm.listings.size}. Weiterblättern und erneut übernehmen."
            if (found > 0) finished = "✓ Seite übernommen – $found erkannt, $added neu, insgesamt ${vm.listings.size}."
            job = null
        }
    }

    fun auto() {
        job = scope.launch {
            var pages = 0; var total = 0; var emptyInRow = 0
            try {
                while (true) {
                    val (found, added) = collectPage()
                    pages++; total += added
                    status = "Seite $pages: $found erkannt, $added neu …"
                    if (found == 0 || pages >= 8) break
                    emptyInRow = if (added == 0) emptyInRow + 1 else 0
                    if (emptyInRow >= 2) break // Seite ändert sich nicht mehr -> Ende der Liste
                    // bevorzugt über die Adresse blättern – zuverlässiger als Klicks
                    val next = ListingParser.nextPageUrl(web.url, pages + 1)
                    if (next != null) web.loadUrl(next)
                    else if (eval(ListingParser.NEXT_JS)?.contains("ok") != true) break
                    delay(1500)
                    var waited = 0
                    while (loading && waited < 15_000) { delay(250); waited += 250 }
                    delay(1500)
                }
                status = "Fertig: $pages Seite(n), $total neue Angebote · gesamt ${vm.listings.size}."
                finished = "✓ ${if (pages >= 8) "8 Seiten" else "Alle $pages Seite(n)"} durchsucht – $total neue Angebote, " +
                        "insgesamt ${vm.listings.size} gesammelt. Die Ausstattung jedes vergleichbaren Autos wird jetzt in der Auswertung geprüft."
            } finally { job = null }
        }
    }

    Screen(portal.label, onBack, actions = {
        IconButton(onClick = { candIdx = 0; web.loadUrl(startUrl) }) { Icon(Icons.Default.Refresh, "Suche neu laden") }
    }, bottomBar = {
        Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)) {
                if (loading || job != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 6.dp))
                val fin = finished
                if (fin != null && job == null) {
                    Text(fin, style = MaterialTheme.typography.bodyMedium, color = BrandTeal,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Button(onClick = onBack, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Zurück zur Auswertung") }
                } else Text(status, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (job == null) {
                        if (finished == null) Button(onClick = { single() }) { Text("Seite übernehmen") }
                        else OutlinedButton(onClick = { finished = null; single() }) { Text("Seite übernehmen") }
                        OutlinedButton(onClick = { finished = null; auto() }) { Text("Auto (8 Seiten)") }
                    } else {
                        OutlinedButton(onClick = { job?.cancel(); job = null; status = "Abgebrochen." }) { Text("Stopp") }
                    }
                }
            }
        }
    }) { pad ->
        AndroidView({ web }, Modifier.padding(pad).fillMaxSize())
    }
}
