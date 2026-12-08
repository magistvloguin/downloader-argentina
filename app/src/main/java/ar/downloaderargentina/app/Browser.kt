package ar.downloaderargentina.app

import android.annotation.SuppressLint
import android.graphics.Bitmap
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(startUrl: String, isTv: Boolean, onExit: () -> Unit) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var address by remember { mutableStateOf(startUrl) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }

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
                    loading = false
                    if (url != null) address = url
                    canBack = view?.canGoBack() ?: false
                    canForward = view?.canGoForward() ?: false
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
    LaunchedEffect(Unit) {
        web.loadUrl(startUrl)
        if (isTv) runCatching { focus.requestFocus() }
    }
    BackHandler { if (web.canGoBack()) web.goBack() else onExit() }

    val irA = {
        web.loadUrl(resolveInput(address) ?: searchUrl(address.trim()))
        focusManager.clearFocus()
        web.requestFocus()
        Unit
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val k = if (isTv) maxWidth.value / 1280f else minOf(maxWidth.value / 390f, 1.6f)
        val ts = ((if (isTv) 20f else 14f) * k).sp
        Column(Modifier.fillMaxSize()) {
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
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((8f * k).dp)
                ) {
                    UrlField(address, { address = it }, irA, Modifier.weight(1f).height((56f * k).dp).focusRequester(focus), ts)
                    FocusButton("IR", irA, Modifier.width((90f * k).dp).height((56f * k).dp), ts)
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
            AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
        }
    }
}
