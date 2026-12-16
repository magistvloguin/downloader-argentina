package ar.downloaderargentina.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

sealed class Screen {
    object Splash : Screen()
    object Home : Screen()
    data class Soon(val title: String) : Screen()
    data class Browser(val url: String, val sha: String = "", val auto: Boolean = false) : Screen()
    data class Resolving(val code: String) : Screen()
    data class Direct(val url: String, val sha: String = "") : Screen()
    object Favorites : Screen()
    object History : Screen()
    object Downloads : Screen()
    object Files : Screen()
    data class EditFav(val entry: Entry) : Screen()
}

@Composable
fun DownloaderApp(isTv: Boolean, store: Store, downloads: ar.downloaderargentina.app.Downloads) {
    var screen by remember { mutableStateOf<Screen>(Screen.Splash) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    LaunchedEffect(Unit) { update = checkUpdate(context) }
    var ads by remember { mutableStateOf<AdsConfig?>(null) }
    var adsFetchedAt by remember { mutableStateOf(0L) }
    val onHome = screen is Screen.Home
    LaunchedEffect(onHome) {
        if (onHome && System.currentTimeMillis() - adsFetchedAt > 600000L) {
            adsFetchedAt = System.currentTimeMillis()
            ads = fetchAds(isTv) ?: ads
        }
    }
    Box(Modifier.fillMaxSize().background(Navy)) {
        when (val s = screen) {
            is Screen.Splash -> SplashScreen { screen = Screen.Home }
            is Screen.Home -> HomeScreen(
                isTv,
                update = update,
                onUpdate = {
                    val u = update
                    if (u != null) {
                        downloads.purge("DownloaderArgentina")
                        update = null
                        screen = Screen.Direct(u.url, u.sha256)
                    }
                },
                onLater = { update = null },
                ads = ads,
                onAd = { u ->
                    screen = if (isDirectFile(u)) Screen.Direct(u) else Screen.Browser(u)
                },
                onOpen = { name ->
                    screen = when (name) {
                        "Navegador" -> Screen.Browser(DEFAULT_URL)
                        "Favoritos" -> Screen.Favorites
                        "Descargas" -> Screen.Downloads
                        "Archivos" -> Screen.Files
                        else -> Screen.Soon(name)
                    }
                },
                onGo = { raw ->
                    val url = resolveInput(raw)
                    screen = if (url == null) Screen.Resolving(raw)
                    else if (isDirectFile(url)) Screen.Direct(url)
                    else Screen.Browser(url)
                }
            )
            is Screen.Browser -> BrowserScreen(
                s.url, s.sha, s.auto, isTv, store, downloads,
                onExit = { screen = Screen.Home },
                onFavorites = { screen = Screen.Favorites },
                onHistory = { screen = Screen.History },
                onDownloads = { screen = Screen.Downloads },
                onDirect = { screen = Screen.Direct(it) }
            )
            is Screen.Direct -> {
                BackHandler { screen = Screen.Home }
                DirectScreen(
                    s.url, s.sha, isTv, downloads,
                    onBrowser = { screen = Screen.Browser(it) },
                    onAutoBrowser = { screen = Screen.Browser(it, auto = true) },
                    onDownloads = { screen = Screen.Downloads },
                    onHome = { screen = Screen.Home }
                )
            }
            is Screen.Resolving -> {
                BackHandler { screen = Screen.Home }
                ResolveScreen(
                    s.code,
                    onFound = { r ->
                        screen = if (isDirectFile(r.url)) Screen.Direct(r.url, r.sha256) else Screen.Browser(r.url, r.sha256)
                    },
                    onBack = { screen = Screen.Home }
                )
            }
            is Screen.Downloads -> {
                BackHandler { screen = Screen.Home }
                DownloadsScreen(isTv, downloads) { screen = Screen.Home }
            }
            is Screen.Files -> {
                BackHandler { screen = Screen.Home }
                FilesScreen(isTv, downloads) { screen = Screen.Home }
            }
            is Screen.Favorites -> {
                BackHandler { screen = Screen.Home }
                ListScreen(
                    "Favoritos", store.favorites, isTv,
                    "Todavía no guardaste favoritos. Abrí una página en el navegador y tocá Guardar.",
                    onBack = { screen = Screen.Home },
                    onOpen = { screen = Screen.Browser(it.url) },
                    onEdit = { screen = Screen.EditFav(it) },
                    onDelete = { store.removeFavorite(it) },
                    extraLabel = null,
                    onExtra = {}
                )
            }
            is Screen.History -> {
                BackHandler { screen = Screen.Home }
                ListScreen(
                    "Historial", store.history, isTv,
                    "El historial está vacío.",
                    onBack = { screen = Screen.Home },
                    onOpen = { screen = Screen.Browser(it.url) },
                    onEdit = null,
                    onDelete = null,
                    extraLabel = "Borrar historial",
                    onExtra = { store.clearHistory() }
                )
            }
            is Screen.EditFav -> {
                BackHandler { screen = Screen.Favorites }
                EditFavoriteScreen(
                    s.entry,
                    onSave = { t, u ->
                        store.updateFavorite(s.entry, t, u)
                        screen = Screen.Favorites
                    },
                    onCancel = { screen = Screen.Favorites }
                )
            }
            is Screen.Soon -> {
                BackHandler { screen = Screen.Home }
                SoonScreen(s.title) { screen = Screen.Home }
            }
        }
    }
}

@Composable
fun BrandText(fontSize: TextUnit) {
    Text(
        buildAnnotatedString {
            append("DOWNLOADER ")
            withStyle(SpanStyle(color = Celeste)) { append("ARGENTINA") }
        },
        color = Color.White,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold
    )
}

@Composable
fun SplashScreen(onDone: () -> Unit) {
    LaunchedEffect(Unit) {
        delay(1500)
        onDone()
    }
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SunLogo(160.dp)
        Spacer(Modifier.height(20.dp))
        BrandText(32.sp)
        Spacer(Modifier.height(12.dp))
        Text("Cargando…", color = Muted, fontSize = 18.sp)
    }
}

@Composable
fun FocusButton(label: String, onClick: () -> Unit, modifier: Modifier, size: TextUnit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Button(
        onClick = onClick,
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .border(if (focused) 4.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape),
        shape = shape,
        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)
    ) {
        Text(label, fontSize = size, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
fun UrlField(value: String, onChange: (String) -> Unit, onGo: () -> Unit, modifier: Modifier, size: TextUnit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        textStyle = TextStyle(fontSize = size),
        placeholder = { Text("Escribí una dirección o un código", fontSize = size) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            cursorColor = Gold,
            focusedBorderColor = Gold,
            unfocusedBorderColor = LineC,
            focusedContainerColor = FieldBg,
            unfocusedContainerColor = FieldBg,
            focusedPlaceholderColor = Muted,
            unfocusedPlaceholderColor = Muted
        )
    )
}

@Composable
fun Tile(label: String, kind: Int, k: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) PanelHi else Panel)
            .border(if (focused) 4.dp else 0.dp, if (focused) Gold else Color.Transparent, shape)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Glyph(kind, (52f * k).dp)
        Spacer(Modifier.height((10f * k).dp))
        Text(label, color = Color.White, fontSize = (26f * k).sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
fun AdBox(label: String, k: Float, modifier: Modifier) {
    Column(
        modifier.border(2.dp, LineC, RoundedCornerShape(18.dp)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Espacio publicitario", color = Muted, fontSize = (22f * k).sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Muted, fontSize = (16f * k).sp)
    }
}

@Composable
fun HomeScreen(
    isTv: Boolean,
    update: UpdateInfo?,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    ads: AdsConfig?,
    onAd: (String) -> Unit,
    onOpen: (String) -> Unit,
    onGo: (String) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val k = if (isTv) maxWidth.value / 1280f else minOf(maxWidth.value / 390f, 1.6f)
        var text by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (isTv) runCatching { focus.requestFocus() }
        }
        val go = { onGo(text.trim()) }

        if (isTv) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = (64f * k).dp, vertical = (28f * k).dp),
                verticalArrangement = Arrangement.spacedBy((28f * k).dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((14f * k).dp)) {
                    SunLogo((52f * k).dp)
                    BrandText((26f * k).sp)
                }
                if (update != null) UpdateBanner(update, k, isTv, onUpdate, onLater)
                Row(horizontalArrangement = Arrangement.spacedBy((20f * k).dp), verticalAlignment = Alignment.CenterVertically) {
                    UrlField(text, { text = it }, go, Modifier.weight(1f).height((84f * k).dp).focusRequester(focus), (26f * k).sp)
                    FocusButton("IR", go, Modifier.width((180f * k).dp).height((84f * k).dp), (32f * k).sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((24f * k).dp)) {
                    Tile("Navegador", 0, k, Modifier.weight(1f).height((190f * k).dp)) { onOpen("Navegador") }
                    Tile("Descargas", 1, k, Modifier.weight(1f).height((190f * k).dp)) { onOpen("Descargas") }
                    Tile("Archivos", 2, k, Modifier.weight(1f).height((190f * k).dp)) { onOpen("Archivos") }
                    Tile("Favoritos", 3, k, Modifier.weight(1f).height((190f * k).dp)) { onOpen("Favoritos") }
                }
                AdSlot(ads, "home_banner", false, k, 90f, onAd)
                AdSlot(ads, "home_block", false, k, 170f, onAd)
                AdSlot(ads, "tv_banner", true, k, 110f, onAd)
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = (16f * k).dp, vertical = (28f * k).dp),
                verticalArrangement = Arrangement.spacedBy((18f * k).dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((12f * k).dp)) {
                    SunLogo((40f * k).dp)
                    BrandText((18f * k).sp)
                }
                if (update != null) UpdateBanner(update, k, isTv, onUpdate, onLater)
                UrlField(text, { text = it }, go, Modifier.fillMaxWidth().height((58f * k).dp), (18f * k).sp)
                FocusButton("IR", go, Modifier.fillMaxWidth().height((56f * k).dp), (20f * k).sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((14f * k).dp)) {
                    Tile("Navegador", 0, k * 0.7f, Modifier.weight(1f).height((128f * k).dp)) { onOpen("Navegador") }
                    Tile("Descargas", 1, k * 0.7f, Modifier.weight(1f).height((128f * k).dp)) { onOpen("Descargas") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((14f * k).dp)) {
                    Tile("Archivos", 2, k * 0.7f, Modifier.weight(1f).height((128f * k).dp)) { onOpen("Archivos") }
                    Tile("Favoritos", 3, k * 0.7f, Modifier.weight(1f).height((128f * k).dp)) { onOpen("Favoritos") }
                }
                AdSlot(ads, "home_banner", false, k, 80f, onAd)
                AdSlot(ads, "home_block", false, k, 170f, onAd)
                AdSlot(ads, "mobile_banner", true, k, 100f, onAd)
            }
        }
    }
}

@Composable
fun SoonScreen(title: String, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Text("Esta sección se construye en una próxima etapa.", color = Muted, fontSize = 18.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        FocusButton("Volver", onBack, Modifier.height(56.dp).focusRequester(focus), 20.sp)
    }
}
