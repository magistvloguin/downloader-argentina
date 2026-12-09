package ar.downloaderargentina.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun EntryRow(
    e: Entry,
    k: Float,
    isTv: Boolean,
    onOpen: (Entry) -> Unit,
    onEdit: ((Entry) -> Unit)?,
    onDelete: ((Entry) -> Unit)?
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val ts = ((if (isTv) 20f else 14f) * k).sp
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((8f * k).dp)
    ) {
        Column(
            Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .clip(shape)
                .background(if (focused) PanelHi else Panel)
                .border(if (focused) 3.dp else 0.dp, if (focused) Gold else Color.Transparent, shape)
                .clickable { onOpen(e) }
                .padding((12f * k).dp)
        ) {
            Text(e.title, color = Color.White, fontSize = ts, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(e.url, color = Muted, fontSize = ((if (isTv) 16f else 12f) * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onEdit != null) ToolButton("Editar", true, Modifier.height((52f * k).dp), ts) { onEdit(e) }
        if (onDelete != null) ToolButton("Borrar", true, Modifier.height((52f * k).dp), ts) { onDelete(e) }
    }
}

@Composable
fun ListScreen(
    title: String,
    entries: List<Entry>,
    isTv: Boolean,
    emptyText: String,
    onBack: () -> Unit,
    onOpen: (Entry) -> Unit,
    onEdit: ((Entry) -> Unit)?,
    onDelete: ((Entry) -> Unit)?,
    extraLabel: String?,
    onExtra: () -> Unit
) {
    val focus = remember { FocusRequester() }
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
                    title,
                    color = Color.White,
                    fontSize = ((if (isTv) 30f else 22f) * k).sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                if (extraLabel != null && entries.isNotEmpty()) {
                    ToolButton(extraLabel, true, Modifier.height((46f * k).dp), ts, onExtra)
                }
                ToolButton("Volver", true, Modifier.height((46f * k).dp).focusRequester(focus), ts, onBack)
            }
            if (entries.isEmpty()) {
                Text(emptyText, color = Muted, fontSize = ((if (isTv) 22f else 16f) * k).sp)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy((8f * k).dp)) {
                    items(entries) { e -> EntryRow(e, k, isTv, onOpen, onEdit, onDelete) }
                }
            }
        }
    }
}

@Composable
fun TextBox(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        label = { Text(label) },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = Gold,
            focusedBorderColor = Gold,
            unfocusedBorderColor = LineC,
            focusedContainerColor = FieldBg,
            unfocusedContainerColor = FieldBg,
            focusedLabelColor = Celeste,
            unfocusedLabelColor = Muted
        )
    )
}

@Composable
fun EditFavoriteScreen(entry: Entry, onSave: (String, String) -> Unit, onCancel: () -> Unit) {
    var title by remember { mutableStateOf(entry.title) }
    var url by remember { mutableStateOf(entry.url) }
    var error by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Editar favorito", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        TextBox("Nombre", title, { title = it }, Modifier.fillMaxWidth().focusRequester(focus))
        TextBox("Dirección", url, { url = it; error = false }, Modifier.fillMaxWidth())
        if (error) Text("La dirección no es válida.", color = Gold, fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FocusButton("Guardar", {
                val t = url.trim()
                val clean = if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
                if (clean.contains(".") && !clean.contains(" ") && clean.length > 10) {
                    onSave(title.trim(), clean)
                } else {
                    error = true
                }
            }, Modifier.height(56.dp), 20.sp)
            ToolButton("Cancelar", true, Modifier.height(56.dp), 20.sp, onCancel)
        }
    }
}
