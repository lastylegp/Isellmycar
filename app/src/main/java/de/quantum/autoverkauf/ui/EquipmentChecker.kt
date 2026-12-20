package de.quantum.autoverkauf.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import de.quantum.autoverkauf.AppViewModel
import de.quantum.autoverkauf.data.Equipment
import de.quantum.autoverkauf.data.Listing
import de.quantum.autoverkauf.price.ListingParser
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** Aktuelle Version der Detailprüfung (2 = mit Schadenserkennung). */
const val CHECK_VER = 2

/** Fortschritt der Ausstattungsprüfung. */
class CheckState {
    var running by mutableStateOf(false)
    var done by mutableStateOf(0)
    var total by mutableStateOf(0)
    var stop = false
}

/**
 * Öffnet jedes vergleichbare Inserat unsichtbar im Hintergrund, liest die komplette Ausstattungsliste
 * und das Titelbild. Läuft, solange [targets] ungeprüfte Angebote enthält und [active] true ist.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EquipmentChecker(vm: AppViewModel, targets: List<Listing>, trigger: Int, st: CheckState) {
    val ctx = LocalContext.current
    var loading by remember { mutableStateOf(false) }
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = browserUserAgent(settings.userAgentString)
            noRequestedWith(this)
            settings.blockNetworkImage = true // Bilder brauchen wir hier nicht – spart Daten
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) { loading = true }
                override fun onPageFinished(view: WebView?, url: String?) { loading = false }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { st.stop = true; web.stopLoading(); web.destroy() } }
    // 1-px-WebView, damit die Seiten wirklich gerendert werden (Lazy-Loading, JS)
    AndroidView({ web }, Modifier.size(1.dp).alpha(0f))

    suspend fun eval(js: String): String? = suspendCancellableCoroutine { c ->
        web.evaluateJavascript(js) { if (c.isActive) c.resume(it) }
    }

    val todo = targets.filter { (!it.checked || it.checkVer < CHECK_VER || it.image.isBlank() || it.zip.isBlank()) && it.url.isNotBlank() }
    LaunchedEffect(trigger, todo.isEmpty()) {
        if (todo.isEmpty()) return@LaunchedEffect
        st.running = true; st.stop = false; st.done = 0; st.total = todo.size
        try { for (l in todo) {
            if (st.stop) break
            loading = true
            web.loadUrl(l.url)
            withTimeoutOrNull(15_000) { while (loading) delay(200) }
            delay(1200)
            eval("window.scrollTo(0, document.body.scrollHeight/2)")
            delay(600)
            val raw = eval(ListingParser.DETAIL_JS)
            val o = runCatching { JSONObject(JSONTokener(raw).nextValue() as String) }.getOrNull()
            val eq = o?.optString("eq").orEmpty()
            val text = if (eq.length > 200) eq else o?.optString("body").orEmpty()
            val feats = if (text.isNotBlank()) Equipment.detect(text) + l.features else l.features
            val img = o?.optString("img").orEmpty().takeIf { it.startsWith("http") }
            val zip = o?.optString("zip").orEmpty().takeIf { it.length == 5 } ?: l.zip
            val dmg = l.damage + de.quantum.autoverkauf.data.Damage.detect(eq + "\n" + o?.optString("state").orEmpty())
            vm.replaceListing(l.copy(features = feats, image = img ?: l.image, checked = o != null, zip = zip, damage = dmg,
                checkVer = if (o != null) CHECK_VER else l.checkVer))
            st.done++
        } } finally {
            st.running = false
            web.loadUrl("about:blank")
        }
    }
}
