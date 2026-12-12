package ar.downloaderargentina.app

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Las versiones nuevas las publica GitHub automáticamente en esta dirección.
const val UPDATE_BASE = "https://github.com/magistvloguin/downloader-argentina/releases/download/latest"

data class UpdateInfo(val versionCode: Long, val versionName: String, val url: String, val sha256: String)

// Devuelve los datos de la versión nueva, o null si ya tenés la última (o si no hay conexión).
suspend fun checkUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
    try {
        val c = URL("$UPDATE_BASE/update.json").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "DownloaderArgentina")
        if (c.responseCode !in 200..299) {
            c.disconnect()
            return@withContext null
        }
        val text = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val j = JSONObject(text)
        val remote = j.getLong("versionCode")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val local = PackageInfoCompat.getLongVersionCode(info)
        if (remote > local) {
            UpdateInfo(remote, j.optString("versionName"), UPDATE_BASE + "/" + j.optString("apk", "DownloaderArgentina.apk"), j.optString("sha256"))
        } else {
            null
        }
    } catch (e: Exception) {
        null
    }
}

@Composable
fun UpdateBanner(update: UpdateInfo, k: Float, isTv: Boolean, onUpdate: () -> Unit, onLater: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(update.versionCode) { runCatching { focus.requestFocus() } }
    val ts = ((if (isTv) 20f else 14f) * k).sp
    Row(
        Modifier.fillMaxWidth().border(2.dp, Gold, RoundedCornerShape(16.dp)).padding((10f * k).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((10f * k).dp)
    ) {
        Text(
            "Hay una versión nueva: " + update.versionName,
            color = Color.White,
            fontSize = ts,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f)
        )
        FocusButton("Actualizar", onUpdate, Modifier.height((46f * k).dp).focusRequester(focus), ts)
        ToolButton("Más tarde", true, Modifier.height((46f * k).dp), ts, onLater)
    }
}
