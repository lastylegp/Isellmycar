package de.quantum.autoverkauf.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val imgCache = LruCache<String, ImageBitmap>(80)
private val imgErrors = HashMap<String, String>()

/** Normale Chrome-Kennung statt WebView ("; wv", "Version/4.0") – manche Portale verstecken sonst Bilder/Galerien. */
/** WebView schickt sonst "X-Requested-With: <Paketname>" mit – manche Bild-CDNs blocken das. */
fun noRequestedWith(w: WebView) {
    runCatching {
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
            androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(w.settings, emptySet())
    }
}

fun browserUserAgent(ua: String): String =
    ua.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+\\s*"), "")

/** Vorschaubild eines Vergleichsangebots (aus dem Inserat übernommen). */
@Composable
fun NetImage(url: String, modifier: Modifier) {
    val bmp by produceState<ImageBitmap?>(imgCache.get(url), url) {
        if (value == null && url.isNotBlank()) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 8000; c.readTimeout = 8000
                    c.instanceFollowRedirects = true
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
                    c.setRequestProperty("Accept", "image/webp,image/jpeg,image/png,*/*")
                    c.setRequestProperty("Referer", if (url.contains("autoscout24")) "https://www.autoscout24.de/" else "https://suchen.mobile.de/")
                    val code = c.responseCode
                    if (code !in 200..299) { imgErrors[url] = "HTTP $code"; return@runCatching null }
                    val bytes = c.inputStream.use { it.readBytes() }
                    val bmp = if (android.os.Build.VERSION.SDK_INT >= 28)
                        runCatching {
                            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))) { d, info, _ ->
                                val w = info.size.width; if (w > 640) d.setTargetSampleSize(w / 640)
                            }
                        }.getOrNull()
                    else null
                    (bmp ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size))?.asImageBitmap()
                        ?: run { imgErrors[url] = "Format (${c.contentType})"; null }
                }.onFailure { imgErrors[url] = it.javaClass.simpleName }.getOrNull()
            }?.also { imgCache.put(url, it) }
        }
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🚗", style = MaterialTheme.typography.titleLarge)
                Text(if (url.isBlank()) "kein Bild-Link" else imgErrors[url] ?: "",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
    }
}

/** Einzelnes Vergleichsinserat in der App ansehen. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ListingViewScreen(url: String, title: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = browserUserAgent(settings.userAgentString)
            noRequestedWith(this)
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) { loading = true }
                override fun onPageFinished(view: WebView?, url: String?) { loading = false }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val s = request?.url?.scheme ?: return false
                    return s != "http" && s != "https"
                }
            }
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            post { loadUrl(url) } // erst nach dem Anhängen laden (Bildergalerie braucht echte Größe)
        }
    }
    DisposableEffect(Unit) { onDispose { web.stopLoading(); web.destroy() } }
    BackHandler { if (web.canGoBack()) web.goBack() else onBack() }

    Screen(title.ifBlank { "Vergleichsangebot" }, onBack, actions = {
        TextButton(onClick = {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        }) { Text("Browser") }
        IconButton(onClick = {
            val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, url) }
            ctx.startActivity(Intent.createChooser(i, "Link teilen"))
        }) { Icon(Icons.Default.Share, "Link teilen") }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView({ web }, Modifier.fillMaxSize())
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}
