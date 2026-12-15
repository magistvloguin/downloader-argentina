package ar.downloaderargentina.app

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

private val DIRECT_EXT = setOf("apk", "xapk", "apks", "zip", "rar", "7z", "mp3", "mp4", "mkv", "pdf")

fun isMediafirePage(url: String): Boolean = try {
    val u = URL(url)
    val h = u.host.lowercase()
    (h == "mediafire.com" || h.endsWith(".mediafire.com")) && u.path.startsWith("/file")
} catch (e: Exception) {
    false
}

// Dropbox y Google Drive: se convierte el enlace para compartir en el enlace que baja el archivo.
fun rewriteHost(url: String): String? {
    return try {
        val u = URL(url)
        val h = u.host.lowercase()
        if ((h == "dropbox.com" || h.endsWith(".dropbox.com")) && (u.path.startsWith("/s/") || u.path.startsWith("/scl/"))) {
            val q = (u.query ?: "").split("&").filter { it.isNotBlank() && !it.startsWith("dl=") && !it.startsWith("raw=") }
            url.substringBefore("#").substringBefore("?") + "?" + (q + "dl=1").joinToString("&")
        } else if (h == "drive.google.com") {
            val id = Regex("/file/d/([A-Za-z0-9_-]+)").find(u.path)?.groupValues?.get(1)
                ?: Regex("(?:^|&)id=([A-Za-z0-9_-]+)").find(u.query ?: "")?.groupValues?.get(1)
            if (id != null) "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t" else null
        } else {
            null
        }
    } catch (e: Exception) {
        null
    }
}

// Enlaces que se descargan solos, sin pasar por el navegador.
fun isDirectFile(url: String): Boolean = try {
    isMediafirePage(url) || rewriteHost(url) != null || URL(url).path.substringAfterLast('.', "").lowercase() in DIRECT_EXT
} catch (e: Exception) {
    false
}

fun fileNameFromUrl(url: String): String = try {
    val seg = URLDecoder.decode(URL(url).path.substringAfterLast('/'), "UTF-8")
    if (seg.isBlank()) "archivo" else seg
} catch (e: Exception) {
    "archivo"
}

// MediaFire muestra una página con un botón: acá se busca la dirección real del archivo que lleva ese botón.
suspend fun resolveMediafire(pageUrl: String): Result<String> = withContext(Dispatchers.IO) {
    try {
        val c = URL(pageUrl).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("User-Agent", DESKTOP_UA)
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        c.setRequestProperty("Accept-Language", "es-AR,es;q=0.9,en;q=0.5")
        val raw = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val html = raw.replace("\\/", "/").replace("&amp;", "&").replace("\\u0026", "&")
        var direct = Regex("(?:https?:)?//download[0-9a-z-]*\\.mediafire\\.com/[^\"'\\s<>\\\\]+").find(html)?.value
            ?: Regex("data-scrambled-url=[\"']([^\"']+)[\"']").find(html)?.groupValues?.get(1)?.let {
                String(Base64.decode(it, Base64.DEFAULT))
            }
        if (direct != null && direct.startsWith("//")) direct = "https:" + direct
        if (direct != null && direct.startsWith("http")) {
            Result.success(direct)
        } else {
            Result.failure(Exception("No encontré el enlace de descarga en la página de MediaFire."))
        }
    } catch (e: Exception) {
        Result.failure(Exception("No se pudo abrir la página de MediaFire."))
    }
}

@Composable
private fun Gap(h: Int) {
    Spacer(Modifier.height(h.dp))
}

@Composable
fun DirectScreen(
    url: String,
    expectedSha: String,
    isTv: Boolean,
    downloads: Downloads,
    onBrowser: (String) -> Unit,
    onAutoBrowser: (String) -> Unit,
    onDownloads: () -> Unit,
    onHome: () -> Unit
) {
    val context = LocalContext.current
    var phase by remember { mutableStateOf("resolving") }
    var failMsg by remember { mutableStateOf("") }
    var dlId by remember { mutableStateOf<String?>(null) }
    var autoDone by remember { mutableStateOf(false) }
    var installMsg by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    LaunchedEffect(url) {
        var target = rewriteHost(url) ?: url
        if (isMediafirePage(url)) {
            val r = resolveMediafire(url)
            if (r.isFailure) {
                // Plan B: se abre la página en el navegador de la app y se busca el botón de descarga ahí.
                onAutoBrowser(url)
                return@LaunchedEffect
            }
            target = r.getOrThrow()
        }
        dlId = downloads.start(target, uaFor(target), "", fileNameFromUrl(target), -1L, expectedSha)
        phase = "running"
    }

    val item = downloads.items.firstOrNull { it.id == dlId }

    // Al terminar: si es un APK y el SHA-256 no dio alerta, se abre el instalador de Android (pide tu confirmación).
    LaunchedEffect(item?.state, item?.verified) {
        if (item != null && item.state == DState.DONE && !autoDone && item.verified != 2) {
            autoDone = true
            if (isApk(item.name)) {
                installMsg = installApk(context, File(downloads.dir, item.name))
                    ?: "Se abrió el instalador de Android. Confirmá ahí para instalar la app."
            }
        }
    }
    LaunchedEffect(phase, item?.state) { runCatching { focus.requestFocus() } }

    val big = if (isTv) 30.sp else 22.sp
    val mid = if (isTv) 20.sp else 16.sp
    val btn = if (isTv) 20.sp else 16.sp
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SunLogo(if (isTv) 96.dp else 72.dp)
        Gap(16)
        if (phase == "resolving") {
            Text("Preparando la descarga…", color = Color.White, fontSize = big, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        } else if (phase == "failed") {
            Text("No se pudo preparar la descarga automática", color = Color.White, fontSize = big, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Gap(8)
            Text(failMsg, color = Gold, fontSize = mid, textAlign = TextAlign.Center)
            Gap(16)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FocusButton("Abrir en el navegador", { onBrowser(url) }, Modifier.height(56.dp).focusRequester(focus), btn)
                ToolButton("Volver", true, Modifier.height(56.dp), btn, onHome)
            }
        } else if (item == null) {
            Text("Iniciando la descarga…", color = Color.White, fontSize = big, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        } else {
            Text(item.name, color = Color.White, fontSize = big, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Gap(10)
            when (item.state) {
                DState.RUNNING, DState.PAUSED -> {
                    val frac = if (item.total > 0) (item.done.toFloat() / item.total.toFloat()).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(FieldBg)) {
                        Box(Modifier.fillMaxWidth(frac).height(8.dp).background(Gold))
                    }
                    Gap(10)
                    val pct = if (item.total > 0) "${(frac * 100).toInt()}%" else "…"
                    Text(
                        pct + " · " + fmtBytes(item.speed) + "/s · " + fmtBytes(item.done) +
                            (if (item.total > 0) " de " + fmtBytes(item.total) else ""),
                        color = Muted, fontSize = mid, textAlign = TextAlign.Center
                    )
                    val risk = riskOf(item.name)
                    if (risk != null) {
                        Gap(8)
                        Text(risk, color = Gold, fontSize = mid, textAlign = TextAlign.Center)
                    }
                    Gap(16)
                    ToolButton("Cancelar", true, Modifier.height(56.dp).focusRequester(focus), btn) {
                        downloads.cancel(item.id)
                        onHome()
                    }
                }
                DState.ERROR -> {
                    Text(item.error, color = Gold, fontSize = mid, textAlign = TextAlign.Center)
                    Gap(16)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FocusButton("Reintentar", { downloads.retry(item.id) }, Modifier.height(56.dp).focusRequester(focus), btn)
                        ToolButton("Abrir en el navegador", true, Modifier.height(56.dp), btn) { onBrowser(url) }
                        ToolButton("Volver", true, Modifier.height(56.dp), btn, onHome)
                    }
                }
                DState.DONE -> {
                    if (item.verified == 2) {
                        Text(
                            "ATENCIÓN: el archivo NO coincide con el SHA-256 esperado. Puede estar dañado o alterado. No se instaló.",
                            color = Gold, fontSize = mid, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center
                        )
                    } else if (isApk(item.name)) {
                        Text(installMsg.ifBlank { "Descarga lista. Abriendo el instalador…" }, color = Muted, fontSize = mid, textAlign = TextAlign.Center)
                        if (item.verified == 1) {
                            Gap(6)
                            Text("Verificado: coincide con el SHA-256 del enlace.", color = Celeste, fontSize = mid, textAlign = TextAlign.Center)
                        }
                    } else {
                        Text("Descarga lista.", color = Muted, fontSize = mid, textAlign = TextAlign.Center)
                    }
                    Gap(16)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (item.verified != 2) {
                            if (isApk(item.name)) {
                                FocusButton("Instalar de nuevo", {
                                    installMsg = installApk(context, File(downloads.dir, item.name)) ?: "Se abrió el instalador de Android."
                                }, Modifier.height(56.dp).focusRequester(focus), btn)
                            } else {
                                FocusButton("Abrir", {
                                    installMsg = openFile(context, File(downloads.dir, item.name)) ?: ""
                                }, Modifier.height(56.dp).focusRequester(focus), btn)
                            }
                        }
                        ToolButton("Descargas", true, Modifier.height(56.dp), btn, onDownloads)
                        ToolButton("Inicio", true, Modifier.height(56.dp), btn, onHome)
                    }
                }
            }
        }
    }
}
