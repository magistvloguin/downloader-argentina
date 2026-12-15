package ar.downloaderargentina.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
fun ToolButton(label: String, enabled: Boolean, modifier: Modifier, size: TextUnit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .border(if (focused) 3.dp else 0.dp, if (focused) Gold else Color.Transparent, shape),
        shape = shape,
        contentPadding = PaddingValues(horizontal = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Panel,
            contentColor = Color.White,
            disabledContainerColor = FieldBg,
            disabledContentColor = LineC
        )
    ) {
        Text(label, fontSize = size, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

data class Tool(val label: String, val enabled: Boolean, val action: () -> Unit)

// Lee de la página de MediaFire (ya cargada) la dirección real del botón de descarga.
private const val GRAB_JS = "(function(){var b=document.getElementById('downloadButton');" +
    "if(!b){var a=document.querySelector(\"a[href*='download'][href*='mediafire.com']\");return a?a.href:'';}" +
    "var s=b.getAttribute('data-scrambled-url');if(s){try{return atob(s);}catch(e){}}" +
    "var h=b.getAttribute('href')||'';return h.indexOf('http')===0?h:'';})()"


data class PendingDownload(
    val url: String,
    val userAgent: String,
    val contentDisposition: String?,
    val mime: String?,
    val length: Long
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    startUrl: String,
    expectedSha: String,
    autoGrab: Boolean,
    isTv: Boolean,
    store: Store,
    downloads: Downloads,
    onExit: () -> Unit,
    onFavorites: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onDirect: (String) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var address by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var fullscreen by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingDownload?>(null) }
    var notice by remember { mutableStateOf("") }
    var shaUsed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // Prueba varias veces (la página tarda en armarse) hasta encontrar el enlace real del archivo.
    fun grabLink(view: WebView, intento: Int) {
        view.evaluateJavascript(GRAB_JS) { r ->
            val s = (r ?: "").trim('"').replace("\\/", "/").replace("\\u0026", "&")
            if (s.startsWith("http")) {
                onDirect(s)
            } else if (intento < 5) {
                view.postDelayed({ grabLink(view, intento + 1) }, 1500L)
            } else {
                notice = "No pude iniciar la descarga sola. Tocá el botón Download de la página."
            }
        }
    }

    val web = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    loading = true
                    if (url != null) address = url
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (autoGrab && view != null && url != null && isMediafirePage(url)) {
                        grabLink(view, 0)
                    }
                    loading = false
                    if (url != null) address = url
                    canBack = view?.canGoBack() ?: false
                    canForward = view?.canGoForward() ?: false
                    val t = view?.title ?: ""
                    pageTitle = t
                    if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                        store.addHistory(t, url)
                    }
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    if (url != null) address = url
                    canBack = view?.canGoBack() ?: false
                    canForward = view?.canGoForward() ?: false
                }

                // Solo se abren direcciones http y https; cualquier otra se ignora.
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val scheme = request?.url?.scheme ?: return false
                    return scheme != "http" && scheme != "https"
                }

                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    val u = url ?: return false
                    return !(u.startsWith("http://") || u.startsWith("https://"))
                }
            }
            setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
                pending = PendingDownload(url ?: "", userAgent ?: "", contentDisposition, mimeType, contentLength)
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            web.stopLoading()
            web.destroy()
        }
    }

    // Pantalla completa: oculta las barras del sistema (en celulares y tablets).
    val activity = context as? Activity
    DisposableEffect(fullscreen) {
        val w = activity?.window
        if (w != null) {
            val c = WindowCompat.getInsetsController(w, w.decorView)
            if (fullscreen) {
                c.hide(WindowInsetsCompat.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                c.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (w != null) WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(Unit) {
        web.loadUrl(startUrl)
        if (isTv) runCatching { focus.requestFocus() }
    }
    BackHandler {
        if (fullscreen) {
            fullscreen = false
        } else if (web.canGoBack()) {
            web.goBack()
        } else {
            onExit()
        }
    }

    val irA = {
        val destino = resolveInput(address) ?: searchUrl(address.trim())
        if (isDirectFile(destino)) onDirect(destino) else web.loadUrl(destino)
        focusManager.clearFocus()
        web.requestFocus()
        Unit
    }

    val saved = store.favorites.any { it.url == address }
    val canSave = address.startsWith("http://") || address.startsWith("https://")
    val tools = listOf(
        Tool(if (saved) "Quitar" else "Guardar", canSave) {
            val f = store.favorites.firstOrNull { it.url == address }
            if (f != null) store.removeFavorite(f) else store.addFavorite(pageTitle, address)
        },
        Tool("Favoritos", true) { onFavorites() },
        Tool("Historial", true) { onHistory() },
        Tool("Descargas", true) { onDownloads() },
        Tool("Zoom -", true) { web.zoomOut() },
        Tool("Zoom +", true) { web.zoomIn() },
        Tool("Completa", true) { fullscreen = true }
    )

    val p = pending
    if (p != null) {
        val name = URLUtil.guessFileName(p.url, p.contentDisposition, p.mime)
        val risk = riskOf(name)
        val host = runCatching { android.net.Uri.parse(p.url).host }.getOrNull() ?: ""
        val okScheme = p.url.startsWith("http://") || p.url.startsWith("https://")
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = Muted,
            title = { Text("¿Descargar este archivo?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(name, color = Color.White, fontWeight = FontWeight.ExtraBold)
                    Text("Tamaño: " + (if (p.length > 0) fmtBytes(p.length) else "desconocido"))
                    if (host.isNotBlank()) Text("Desde: $host")
                    if (!okScheme) Text("Este tipo de descarga no es compatible.", color = Gold)
                    if (p.url.startsWith("http://")) Text("Conexión no segura (http).", color = Gold)
                    if (risk != null) Text(risk, color = Gold)
                }
            },
            confirmButton = {
                if (okScheme) {
                    FocusButton("Descargar", {
                        val exp = if (shaUsed) "" else expectedSha
                        shaUsed = true
                        downloads.start(p.url, p.userAgent, CookieManager.getInstance().getCookie(p.url) ?: "", name, p.length, exp)
                        pending = null
                        notice = "Descarga iniciada. Mirala en Descargas."
                    }, Modifier.height(52.dp), 18.sp)
                }
            },
            dismissButton = { ToolButton("Cancelar", true, Modifier.height(52.dp), 18.sp) { pending = null } }
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val k = if (isTv) maxWidth.value / 1280f else minOf(maxWidth.value / 390f, 1.6f)
        val ts = ((if (isTv) 20f else 14f) * k).sp
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                if (!fullscreen) {
                    Column(
                        Modifier.padding(horizontal = (12f * k).dp, vertical = (8f * k).dp),
                        verticalArrangement = Arrangement.spacedBy((8f * k).dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                            ToolButton("Inicio", true, Modifier.weight(1f).height((46f * k).dp), ts) { onExit() }
                            ToolButton("Atrás", canBack, Modifier.weight(1f).height((46f * k).dp), ts) { web.goBack() }
                            ToolButton("Adelante", canForward, Modifier.weight(1f).height((46f * k).dp), ts) { web.goForward() }
                            ToolButton("Recargar", true, Modifier.weight(1f).height((46f * k).dp), ts) { web.reload() }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                            UrlField(address, { address = it }, irA, Modifier.weight(1f).height((56f * k).dp).focusRequester(focus), ts)
                            FocusButton("IR", irA, Modifier.width((90f * k).dp).height((56f * k).dp), ts)
                        }
                        tools.chunked(if (isTv) 7 else 4).forEach { fila ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                                fila.forEach { t ->
                                    ToolButton(t.label, t.enabled, Modifier.weight(1f).height((46f * k).dp), ts, t.action)
                                }
                            }
                        }
                        if (notice.isNotBlank()) {
                            Text(notice, color = Gold, fontSize = ((if (isTv) 18f else 13f) * k).sp)
                        }
                        if (address.startsWith("http://")) {
                            Text("Conexión no segura (http)", color = Gold, fontSize = ((if (isTv) 16f else 12f) * k).sp)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(Panel)) {
                        if (loading) {
                            Box(Modifier.fillMaxWidth(progress / 100f).height(3.dp).background(Gold))
                        }
                    }
                }
                AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
            }
            if (fullscreen) {
                ToolButton(
                    "Salir de pantalla completa", true,
                    Modifier.align(Alignment.TopEnd).padding(8.dp).height(40.dp), 13.sp
                ) { fullscreen = false }
            }
        }
    }
}
