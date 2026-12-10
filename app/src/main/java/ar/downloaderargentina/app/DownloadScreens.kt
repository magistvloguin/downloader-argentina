package ar.downloaderargentina.app

import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

@Composable
fun DownloadCard(
    d: DItem,
    k: Float,
    isTv: Boolean,
    downloads: Downloads,
    onMsg: (String) -> Unit,
    onVerify: (DItem) -> Unit
) {
    val context = LocalContext.current
    val ts = ((if (isTv) 18f else 13f) * k).sp
    val frac = if (d.total > 0) (d.done.toFloat() / d.total.toFloat()).coerceIn(0f, 1f) else 0f
    val pct = if (d.total > 0) "${(frac * 100).toInt()}%" else "…"
    val sizes = fmtBytes(d.done) + (if (d.total > 0) " de " + fmtBytes(d.total) else "")
    val detail = when (d.state) {
        DState.RUNNING -> "$pct · " + fmtBytes(d.speed) + "/s · " + sizes
        DState.PAUSED -> "En pausa · $pct · $sizes"
        DState.DONE -> "Lista · " + fmtBytes(d.total) + " · " + fmtDate(d.time)
        DState.ERROR -> "Error: " + d.error
    }
    val file = File(downloads.dir, d.name)
    val acciones = ArrayList<Pair<String, () -> Unit>>()
    when (d.state) {
        DState.RUNNING -> {
            acciones.add("Pausar" to { downloads.pause(d.id) })
            acciones.add("Cancelar" to { downloads.cancel(d.id) })
        }
        DState.PAUSED -> {
            acciones.add("Reanudar" to { downloads.resume(d.id) })
            acciones.add("Cancelar" to { downloads.cancel(d.id) })
        }
        DState.ERROR -> {
            acciones.add("Reintentar" to { downloads.retry(d.id) })
            acciones.add("Cancelar" to { downloads.cancel(d.id) })
        }
        DState.DONE -> {
            if (d.verified != 2) {
                acciones.add("Abrir" to { onMsg(openFile(context, file) ?: "") })
                if (isApk(d.name)) acciones.add("Instalar" to { onMsg(installApk(context, file) ?: "") })
            }
            acciones.add("Verificar" to { onVerify(d) })
            acciones.add("Quitar" to { downloads.forget(d.id) })
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding((12f * k).dp),
        verticalArrangement = Arrangement.spacedBy((8f * k).dp)
    ) {
        Text(d.name, color = Color.White, fontSize = ((if (isTv) 22f else 16f) * k).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (d.state != DState.DONE) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(FieldBg)) {
                Box(Modifier.fillMaxWidth(frac).height(6.dp).background(if (d.state == DState.ERROR) LineC else Gold))
            }
        }
        Text(detail, color = if (d.state == DState.ERROR) Gold else Muted, fontSize = ts)
        if (d.state == DState.DONE && d.sha256.isNotBlank()) {
            Text("SHA-256: " + d.sha256.take(16) + "…", color = Muted, fontSize = ((if (isTv) 14f else 11f) * k).sp)
        }
        if (d.state == DState.DONE && d.verified == 1) {
            Text("Verificado: coincide con el SHA-256 del enlace.", color = Celeste, fontSize = ts)
        }
        if (d.state == DState.DONE && d.verified == 2) {
            Text(
                "ATENCIÓN: NO coincide con el SHA-256 esperado. El archivo puede estar dañado o alterado. No lo instales.",
                color = Gold,
                fontSize = ts,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
            acciones.forEach { a ->
                ToolButton(a.first, true, Modifier.weight(1f).height((46f * k).dp), ts, a.second)
            }
        }
    }
}

@Composable
fun DownloadsScreen(isTv: Boolean, downloads: Downloads, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    var msg by remember { mutableStateOf("") }
    var verifyFor by remember { mutableStateOf<DItem?>(null) }
    var expected by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val k = if (isTv) maxWidth.value / 1280f else minOf(maxWidth.value / 390f, 1.6f)
        val ts = ((if (isTv) 20f else 14f) * k).sp
        Column(
            Modifier.fillMaxSize().padding((16f * k).dp),
            verticalArrangement = Arrangement.spacedBy((12f * k).dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                Text(
                    "Descargas",
                    color = Color.White,
                    fontSize = ((if (isTv) 30f else 22f) * k).sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                if (downloads.items.any { it.state == DState.DONE || it.state == DState.ERROR }) {
                    ToolButton("Limpiar lista", true, Modifier.height((46f * k).dp), ts) { downloads.clearFinished() }
                }
                ToolButton("Volver", true, Modifier.height((46f * k).dp).focusRequester(focus), ts, onBack)
            }
            if (msg.isNotBlank()) Text(msg, color = Gold, fontSize = ts)
            if (downloads.items.isEmpty()) {
                Text(
                    "Todavía no hay descargas. Abrí una página en el navegador y tocá un enlace de descarga.",
                    color = Muted,
                    fontSize = ((if (isTv) 22f else 16f) * k).sp
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy((10f * k).dp)) {
                    items(downloads.items, key = { it.id }) { d ->
                        DownloadCard(d, k, isTv, downloads, { msg = it }, { verifyFor = it; expected = "" })
                    }
                }
            }
        }
    }
    val v = verifyFor
    if (v != null) {
        AlertDialog(
            onDismissRequest = { verifyFor = null },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = Muted,
            title = { Text("Verificar SHA-256") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pegá el código SHA-256 que publica el sitio de descarga y lo comparo con el archivo.")
                    TextBox("SHA-256 esperado", expected, { expected = it }, Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                FocusButton("Comparar", {
                    msg = if (expected.trim().isEmpty()) {
                        "No escribiste ningún código."
                    } else if (expected.trim().lowercase() == v.sha256.lowercase()) {
                        "El archivo ${v.name} COINCIDE con el código. Está íntegro."
                    } else {
                        "El archivo ${v.name} NO coincide con el código. Puede estar dañado o alterado: no lo instales."
                    }
                    verifyFor = null
                }, Modifier.height(52.dp), 18.sp)
            },
            dismissButton = { ToolButton("Cancelar", true, Modifier.height(52.dp), 18.sp) { verifyFor = null } }
        )
    }
}

@Composable
fun FilesScreen(isTv: Boolean, downloads: Downloads, onBack: () -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val files = remember(tick, downloads.items) {
        (downloads.dir.listFiles() ?: emptyArray<File>())
            .filter { it.isFile && !it.name.endsWith(".part") }
            .sortedByDescending { it.lastModified() }
    }
    val used = files.sumOf { it.length() }
    val storage = remember(tick, downloads.items) {
        try {
            val st = StatFs(downloads.dir.path)
            "Libre en el equipo: " + fmtBytes(st.availableBytes) + " de " + fmtBytes(st.totalBytes)
        } catch (e: Exception) {
            ""
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val k = if (isTv) maxWidth.value / 1280f else minOf(maxWidth.value / 390f, 1.6f)
        val ts = ((if (isTv) 18f else 13f) * k).sp
        Column(
            Modifier.fillMaxSize().padding((16f * k).dp),
            verticalArrangement = Arrangement.spacedBy((10f * k).dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                Text(
                    "Archivos",
                    color = Color.White,
                    fontSize = ((if (isTv) 30f else 22f) * k).sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                ToolButton("Volver", true, Modifier.height((46f * k).dp).focusRequester(focus), ts, onBack)
            }
            Text(
                "Ocupado por la app: " + fmtBytes(used) + " (" + files.size + " archivos)" +
                    (if (storage.isNotBlank()) " · $storage" else ""),
                color = Muted,
                fontSize = ts
            )
            if (msg.isNotBlank()) Text(msg, color = Gold, fontSize = ts)
            if (files.isEmpty()) {
                Text("No hay archivos descargados.", color = Muted, fontSize = ((if (isTv) 22f else 16f) * k).sp)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy((10f * k).dp)) {
                    items(files, key = { it.absolutePath }) { f ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding((12f * k).dp),
                            verticalArrangement = Arrangement.spacedBy((8f * k).dp)
                        ) {
                            Text(f.name, color = Color.White, fontSize = ((if (isTv) 22f else 16f) * k).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(fmtBytes(f.length()) + " · " + fmtDate(f.lastModified()), color = Muted, fontSize = ts)
                            val risk = riskOf(f.name)
                            if (risk != null) Text(risk, color = Gold, fontSize = ts)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                                ToolButton("Abrir", true, Modifier.weight(1f).height((46f * k).dp), ts) { msg = openFile(context, f) ?: "" }
                                if (isApk(f.name)) {
                                    ToolButton("Instalar", true, Modifier.weight(1f).height((46f * k).dp), ts) { msg = installApk(context, f) ?: "" }
                                }
                                ToolButton("Compartir", true, Modifier.weight(1f).height((46f * k).dp), ts) { msg = shareFile(context, f) ?: "" }
                                ToolButton("Eliminar", true, Modifier.weight(1f).height((46f * k).dp), ts) { toDelete = f }
                            }
                        }
                    }
                }
            }
        }
    }
    val del = toDelete
    if (del != null) {
        AlertDialog(
            onDismissRequest = { toDelete = null },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = Muted,
            title = { Text("¿Eliminar este archivo?") },
            text = { Text(del.name) },
            confirmButton = {
                FocusButton("Eliminar", {
                    del.delete()
                    msg = "Archivo eliminado."
                    toDelete = null
                    tick++
                }, Modifier.height(52.dp), 18.sp)
            },
            dismissButton = { ToolButton("Cancelar", true, Modifier.height(52.dp), 18.sp) { toDelete = null } }
        )
    }
}
