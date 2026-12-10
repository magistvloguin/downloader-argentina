package ar.downloaderargentina.app

import android.net.Uri

const val DEFAULT_URL = "https://duckduckgo.com"

const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

// Servidor de códigos (Cloudflare Worker).
const val API_BASE = "https://downloader-argentina.magistvloguin.workers.dev"

fun searchUrl(query: String): String = "https://duckduckgo.com/?q=" + Uri.encode(query)

// Devuelve la dirección web a abrir, o null si lo escrito es un código numérico.
fun resolveInput(input: String): String? {
    val t = input.trim()
    if (t.isEmpty()) return DEFAULT_URL
    if (t.all { it.isDigit() }) return null
    val lower = t.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) return t
    val otroEsquema = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)
    if (otroEsquema || t.contains(" ") || !t.contains(".")) return searchUrl(t)
    return "https://" + t
}
