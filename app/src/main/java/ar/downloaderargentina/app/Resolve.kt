package ar.downloaderargentina.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

data class Resolved(val url: String, val title: String, val sha256: String)

// Pregunta al servidor a qué enlace corresponde un código numérico.
suspend fun resolveCode(code: String): Result<Resolved> = withContext(Dispatchers.IO) {
    try {
        val c = URL("$API_BASE/api/c/$code").openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "DownloaderArgentina/0.5")
        val status = c.responseCode
        val stream = if (status in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        val j = JSONObject(text)
        if (j.optBoolean("ok")) {
            val url = j.getString("url")
            if (!(url.startsWith("https://") || url.startsWith("http://"))) {
                Result.failure(Exception("El código apunta a una dirección no permitida."))
            } else {
                Result.success(Resolved(url, j.optString("title"), j.optString("sha256")))
            }
        } else {
            Result.failure(Exception(j.optString("error", "Código no encontrado.")))
        }
    } catch (e: UnknownHostException) {
        Result.failure(Exception("No hay conexión. Revisá tu internet."))
    } catch (e: Exception) {
        Result.failure(Exception("No se pudo consultar el código. Probá de nuevo."))
    }
}

@Composable
fun ResolveScreen(code: String, onFound: (Resolved) -> Unit, onBack: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(code) {
        if (code.length < 3 || code.length > 9) {
            error = "Los códigos tienen entre 3 y 9 números."
        } else {
            val r = resolveCode(code)
            r.onSuccess { onFound(it) }
            r.onFailure { error = it.message ?: "No se pudo consultar el código." }
        }
    }
    LaunchedEffect(error) {
        if (error != null) runCatching { focus.requestFocus() }
    }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val e = error
        if (e == null) {
            SunLogo(96.dp)
            Spacer16()
            Text("Buscando el código $code…", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        } else {
            Text("Código $code", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer16()
            Text(e, color = Gold, fontSize = 20.sp, textAlign = TextAlign.Center)
            Spacer16()
            FocusButton("Volver", onBack, Modifier.height(56.dp).focusRequester(focus), 20.sp)
        }
    }
}

@Composable
private fun Spacer16() {
    androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
}
