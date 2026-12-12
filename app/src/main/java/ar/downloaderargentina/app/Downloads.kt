package ar.downloaderargentina.app

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class DState { RUNNING, PAUSED, DONE, ERROR }

data class DItem(
    val id: String,
    val name: String,
    val url: String,
    val userAgent: String,
    val cookie: String,
    val total: Long,
    val done: Long,
    val state: DState,
    val error: String,
    val sha256: String,
    val time: Long,
    val speed: Long = 0L,
    val expected: String = "",
    val verified: Int = 0
)

fun sha256Of(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

// Gestor de descargas: baja los archivos a la carpeta propia de la app (sin pedir permisos de almacenamiento).
class Downloads private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("downloader_argentina", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val conns = ConcurrentHashMap<String, HttpURLConnection>()
    private val wanted = ConcurrentHashMap<String, String>()

    var items by mutableStateOf(load())
        private set

    val dir: File
        get() {
            val d = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(app.filesDir, "downloads")
            d.mkdirs()
            return d
        }

    companion object {
        @Volatile
        private var instance: Downloads? = null

        fun get(context: Context): Downloads =
            instance ?: synchronized(this) {
                instance ?: Downloads(context).also { instance = it }
            }
    }

    private fun load(): List<DItem> {
        val raw = prefs.getString("dl", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val st = try { DState.valueOf(o.optString("s")) } catch (e: Exception) { DState.ERROR }
                DItem(
                    id = o.optString("i"),
                    name = o.optString("n"),
                    url = o.optString("u"),
                    userAgent = o.optString("a"),
                    cookie = "",
                    total = o.optLong("t"),
                    done = o.optLong("d"),
                    state = if (st == DState.RUNNING) DState.PAUSED else st,
                    error = o.optString("e"),
                    sha256 = o.optString("h"),
                    time = o.optLong("m"),
                    expected = o.optString("x"),
                    verified = o.optInt("v")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject().put("i", it.id).put("n", it.name).put("u", it.url).put("a", it.userAgent)
                    .put("t", it.total).put("d", it.done).put("s", it.state.name).put("e", it.error)
                    .put("h", it.sha256).put("m", it.time).put("x", it.expected).put("v", it.verified)
            )
        }
        prefs.edit().putString("dl", arr.toString()).apply()
    }

    @Synchronized
    private fun update(id: String, persist: Boolean = true, f: (DItem) -> DItem) {
        items = items.map { if (it.id == id) f(it) else it }
        if (persist) save()
    }

    private fun uniqueName(raw: String): String {
        val clean = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimStart('.').ifBlank { "archivo" }
        val dot = clean.lastIndexOf('.')
        val base = if (dot > 0) clean.substring(0, dot) else clean
        val ext = if (dot > 0) clean.substring(dot) else ""
        var n = 0
        var candidate = clean
        while (File(dir, candidate).exists() || File(dir, "$candidate.part").exists() || items.any { it.name == candidate }) {
            n++
            candidate = "$base ($n)$ext"
        }
        return candidate
    }

    fun start(url: String, userAgent: String, cookie: String, suggestedName: String, total: Long, expected: String = ""): String {
        val name = uniqueName(suggestedName)
        val id = System.currentTimeMillis().toString() + "-" + (0..999).random()
        val item = DItem(id, name, url, userAgent, cookie, total, 0L, DState.RUNNING, "", "", System.currentTimeMillis(), expected = expected)
        synchronized(this) {
            items = listOf(item) + items
            save()
        }
        launch(id)
        return id
    }

    private fun launch(id: String) {
        wanted[id] = "run"
        jobs[id]?.cancel()
        update(id) { it.copy(state = DState.RUNNING, error = "", speed = 0L) }
        jobs[id] = scope.launch {
            try {
                download(id)
            } catch (e: Exception) {
                fail(id, e)
            }
        }
    }

    fun pause(id: String) {
        wanted[id] = "pause"
        scope.launch { conns[id]?.disconnect() }
    }

    fun resume(id: String) = launch(id)

    fun retry(id: String) = launch(id)

    fun cancel(id: String) {
        val name = items.firstOrNull { it.id == id }?.name
        wanted[id] = "cancel"
        synchronized(this) {
            items = items.filter { it.id != id }
            save()
        }
        scope.launch {
            conns[id]?.disconnect()
            jobs[id]?.cancel()
            if (name != null) File(dir, "$name.part").delete()
        }
    }

    // Saca la descarga de la lista (el archivo ya bajado no se borra).
    fun forget(id: String) {
        synchronized(this) {
            items = items.filter { it.id != id }
            save()
        }
    }

    // Borra archivos (y registros) que empiezan con un nombre, por ejemplo las actualizaciones viejas.
    fun purge(prefix: String) {
        synchronized(this) {
            val gone = items.filter { it.name.startsWith(prefix) && it.state != DState.RUNNING }
            items = items.filter { it !in gone }
            save()
        }
        dir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
    }

    fun clearFinished() {
        synchronized(this) {
            items = items.filter { it.state == DState.RUNNING || it.state == DState.PAUSED }
            save()
        }
    }

    // Algunos sitios indican el nombre del archivo en un encabezado, no en la dirección.
    private fun headerFileName(cd: String?): String? {
        if (cd == null) return null
        Regex("filename\\*\\s*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
            return try { URLDecoder.decode(it.groupValues[1].trim(), "UTF-8") } catch (e: Exception) { null }
        }
        Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.let {
            return it.groupValues[1].trim()
        }
        return null
    }

    private fun friendly(e: Exception): String = when (e) {
        is UnknownHostException -> "No hay conexión con el servidor. Revisá tu internet."
        is SocketTimeoutException -> "La conexión tardó demasiado. Probá de nuevo."
        else -> e.message ?: "Error desconocido."
    }

    private fun fail(id: String, e: Exception) {
        when (wanted[id]) {
            "pause" -> {
                val name = items.firstOrNull { it.id == id }?.name
                val got = if (name != null) File(dir, "$name.part").length() else 0L
                update(id) { it.copy(state = DState.PAUSED, done = got, speed = 0L) }
            }
            "cancel" -> {}
            else -> update(id) { it.copy(state = DState.ERROR, error = friendly(e), speed = 0L) }
        }
    }

    private fun download(id: String) {
        var item = items.first { it.id == id }
        var part = File(dir, item.name + ".part")
        var existing = if (part.exists()) part.length() else 0L
        val origin = URL(item.url)
        var current = origin
        var redirects = 0
        lateinit var conn: HttpURLConnection
        while (true) {
            if (current.protocol != "http" && current.protocol != "https") throw IOException("Dirección no permitida.")
            val c = current.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("User-Agent", item.userAgent)
            c.setRequestProperty("Accept-Encoding", "identity")
            // La cookie de sesión solo se envía al sitio original, nunca a otros.
            if (item.cookie.isNotBlank() && current.host == origin.host) c.setRequestProperty("Cookie", item.cookie)
            if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
            conns[id] = c
            val code = c.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val loc = c.getHeaderField("Location") ?: throw IOException("Redirección inválida.")
                c.disconnect()
                current = URL(current, loc)
                redirects++
                if (redirects > 6) throw IOException("Demasiadas redirecciones.")
                continue
            }
            conn = c
            break
        }
        val code = conn.responseCode
        if (code == 416) {
            part.delete()
            conn.disconnect()
            throw IOException("El servidor no permitió reanudar. Tocá Reintentar para bajarlo de nuevo.")
        }
        if (code != 200 && code != 206) {
            conn.disconnect()
            throw IOException("El servidor respondió con el código $code.")
        }
        val ctype = (conn.contentType ?: "").lowercase()
        val nm = item.name.lowercase()
        if (ctype.startsWith("text/html") && !nm.endsWith(".html") && !nm.endsWith(".htm")) {
            conn.disconnect()
            throw IOException("El sitio devolvió una página web en lugar del archivo. Probá abrir el enlace en el navegador.")
        }
        val append = code == 206 && existing > 0
        if (!append) existing = 0L
        if (existing == 0L) {
            val hn = headerFileName(conn.getHeaderField("Content-Disposition"))
            val generico = item.name.substringAfterLast('.', "").isEmpty() || item.name == "archivo" || item.name == "download"
            if (hn != null && generico) {
                val newName = uniqueName(hn)
                update(id) { it.copy(name = newName) }
                item = item.copy(name = newName)
                part = File(dir, "$newName.part")
            }
        }
        val len = conn.contentLengthLong
        val total = if (len > 0) existing + len else if (item.total > 0 && !append) item.total else -1L
        update(id) { it.copy(total = total, done = existing) }

        var done = existing
        var lastUi = 0L
        var lastBytes = done
        var lastTime = System.currentTimeMillis()
        conn.inputStream.use { input ->
            FileOutputStream(part, append).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (wanted[id] != "run") break
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastUi >= 500) {
                        val speed = (done - lastBytes) * 1000 / (now - lastTime).coerceAtLeast(1)
                        lastUi = now
                        lastBytes = done
                        lastTime = now
                        val d = done
                        update(id, false) { it.copy(done = d, speed = speed) }
                    }
                }
            }
        }
        conn.disconnect()
        when (wanted[id]) {
            "pause" -> {
                val d = done
                update(id) { it.copy(state = DState.PAUSED, done = d, speed = 0L) }
                return
            }
            "cancel" -> return
        }
        if (total > 0 && done < total) throw IOException("La descarga se cortó. Tocá Reanudar.")
        val finalFile = File(dir, item.name)
        if (!part.renameTo(finalFile)) throw IOException("No se pudo guardar el archivo.")
        val hash = sha256Of(finalFile)
        val verdict = if (item.expected.isBlank()) 0 else if (hash.equals(item.expected.trim(), ignoreCase = true)) 1 else 2
        update(id) {
            it.copy(state = DState.DONE, done = finalFile.length(), total = finalFile.length(), sha256 = hash, speed = 0L, verified = verdict)
        }
    }
}
