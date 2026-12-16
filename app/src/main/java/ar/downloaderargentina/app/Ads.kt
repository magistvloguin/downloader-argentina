package ar.downloaderargentina.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class AdItem(val id: Long, val title: String, val description: String, val url: String, val image: String, val priority: Int)

data class AdSpace(
    val enabled: Boolean,
    val fallback: Boolean,
    val fbTitle: String,
    val fbText: String,
    val interval: Int,
    val ads: List<AdItem>
)

data class AdsConfig(val spaces: Map<String, AdSpace>)

// Pide al servidor los anuncios vigentes para este tipo de dispositivo.
suspend fun fetchAds(isTv: Boolean): AdsConfig? = withContext(Dispatchers.IO) {
    try {
        val c = URL("$API_BASE/api/ads?device=" + (if (isTv) "tv" else "mobile")).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "DownloaderArgentina")
        if (c.responseCode !in 200..299) {
            c.disconnect()
            return@withContext null
        }
        val text = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val root = JSONObject(text).getJSONObject("spaces")
        val map = HashMap<String, AdSpace>()
        for (key in root.keys()) {
            val o = root.getJSONObject(key)
            val arr = o.getJSONArray("ads")
            val list = ArrayList<AdItem>()
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                val url = a.optString("url")
                val safeUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else ""
                list.add(AdItem(a.getLong("id"), a.optString("title"), a.optString("description"), safeUrl, a.optString("image"), a.optInt("priority", 5)))
            }
            map[key] = AdSpace(
                o.optBoolean("enabled", true), o.optBoolean("fallback", false),
                o.optString("fbTitle"), o.optString("fbText"), o.optInt("interval", 10), list
            )
        }
        AdsConfig(map)
    } catch (e: Exception) {
        null
    }
}

// Cuenta impresiones y clics y los manda juntos cada tanto (para no gastar el límite gratuito del servidor).
object AdTracker {
    private val imp = ConcurrentHashMap<Long, Int>()
    private val clk = ConcurrentHashMap<Long, Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun impression(id: Long) {
        imp.merge(id, 1) { a, b -> a + b }
        schedule(30000L)
    }

    fun click(id: Long) {
        clk.merge(id, 1) { a, b -> a + b }
        schedule(1000L)
    }

    @Synchronized
    private fun schedule(waitMs: Long) {
        if (job?.isActive == true) return
        job = scope.launch {
            delay(waitMs)
            flush()
        }
    }

    private fun flush() {
        val i = HashMap<Long, Int>(imp)
        val c = HashMap<Long, Int>(clk)
        imp.clear()
        clk.clear()
        val ids = HashSet<Long>()
        ids.addAll(i.keys)
        ids.addAll(c.keys)
        if (ids.isEmpty()) return
        val arr = JSONArray()
        for (id in ids) arr.put(JSONObject().put("id", id).put("i", i[id] ?: 0).put("c", c[id] ?: 0))
        val body = JSONObject().put("events", arr).toString()
        try {
            val conn = URL("$API_BASE/api/ads/events").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray()) }
            conn.responseCode
            conn.disconnect()
        } catch (e: Exception) {
            // Si no hay conexión, esas cuentas se pierden: no es grave.
        }
    }
}

suspend fun loadAdBitmap(context: Context, path: String): Bitmap? = withContext(Dispatchers.IO) {
    try {
        val dir = File(context.cacheDir, "ads")
        dir.mkdirs()
        val f = File(dir, "ad_" + path.filter { it.isDigit() } + ".img")
        if (!f.exists() || f.length() == 0L) {
            val c = URL(API_BASE + path).openConnection() as HttpURLConnection
            c.connectTimeout = 10000
            c.readTimeout = 15000
            if (c.responseCode !in 200..299) {
                c.disconnect()
                return@withContext null
            }
            c.inputStream.use { input -> f.outputStream().use { out -> input.copyTo(out) } }
            c.disconnect()
        }
        BitmapFactory.decodeFile(f.path)
    } catch (e: Exception) {
        null
    }
}

@Composable
fun AdImage(path: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, path) { value = loadAdBitmap(ctx, path)?.asImageBitmap() }
    val b = bmp
    if (b != null) Image(bitmap = b, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

@Composable
private fun AdFallback(title: String, text: String, k: Float, heightDp: Float) {
    Column(
        Modifier.fillMaxWidth().height((heightDp * k).dp).border(2.dp, LineC, RoundedCornerShape(18.dp)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = Muted, fontSize = (20f * k).sp, fontWeight = FontWeight.ExtraBold)
        Text(text, color = Muted, fontSize = (15f * k).sp)
    }
}

// Un espacio publicitario: muestra el anuncio de mayor prioridad (rotando si hay varios), o la alternativa, o nada.
@Composable
fun AdSlot(
    config: AdsConfig?,
    key: String,
    defaultFallback: Boolean,
    k: Float,
    heightDp: Float,
    onAd: (String) -> Unit
) {
    val space = config?.spaces?.get(key)
    if (space != null && !space.enabled) return
    val top = space?.ads?.maxOfOrNull { it.priority }
    val tier = if (space == null || top == null) emptyList() else space.ads.filter { it.priority == top }
    if (tier.isEmpty()) {
        val show = if (space == null) defaultFallback else space.fallback
        if (show) {
            AdFallback(
                space?.fbTitle?.ifBlank { "Espacio publicitario" } ?: "Espacio publicitario",
                space?.fbText?.ifBlank { "Tu publicidad acá" } ?: "Tu publicidad acá",
                k, heightDp
            )
        }
        return
    }
    val ids = tier.joinToString(",") { it.id.toString() }
    var idx by remember(ids) { mutableStateOf(0) }
    LaunchedEffect(ids) {
        if (tier.size > 1) {
            while (true) {
                delay(maxOf(3, space?.interval ?: 10) * 1000L)
                idx = (idx + 1) % tier.size
            }
        }
    }
    val ad = tier[idx % tier.size]
    LaunchedEffect(ad.id) { AdTracker.impression(ad.id) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val clickable = ad.url.isNotBlank()
    Box(
        Modifier
            .fillMaxWidth()
            .height((heightDp * k).dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(Panel)
            .border(if (focused) 4.dp else 2.dp, if (focused) Gold else LineC, shape)
            .then(
                if (clickable) {
                    Modifier.clickable {
                        AdTracker.click(ad.id)
                        onAd(ad.url)
                    }
                } else {
                    Modifier
                }
            )
    ) {
        if (ad.image.isNotBlank()) {
            AdImage(ad.image, Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.fillMaxSize().padding((12f * k).dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(ad.title, color = Color.White, fontSize = (22f * k).sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (ad.description.isNotBlank()) {
                    Text(ad.description, color = Muted, fontSize = (16f * k).sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
