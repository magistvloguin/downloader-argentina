package ar.downloaderargentina.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Entry(val title: String, val url: String, val time: Long = 0L)

// Guarda favoritos e historial en el propio equipo (nada se envía a internet).
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("downloader_argentina", Context.MODE_PRIVATE)

    var favorites by mutableStateOf(load("fav"))
        private set
    var history by mutableStateOf(load("hist"))
        private set

    private fun load(key: String): List<Entry> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Entry(o.optString("t"), o.optString("u"), o.optLong("m"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(key: String, list: List<Entry>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.title).put("u", it.url).put("m", it.time)) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    fun addFavorite(title: String, url: String) {
        if (favorites.any { it.url == url }) return
        favorites = favorites + Entry(title.ifBlank { url }, url, System.currentTimeMillis())
        save("fav", favorites)
    }

    fun updateFavorite(old: Entry, title: String, url: String) {
        favorites = favorites.map { if (it == old) Entry(title.ifBlank { url }, url, it.time) else it }
        save("fav", favorites)
    }

    fun removeFavorite(entry: Entry) {
        favorites = favorites.filter { it != entry }
        save("fav", favorites)
    }

    fun addHistory(title: String, url: String) {
        if (history.firstOrNull()?.url == url) return
        history = (listOf(Entry(title.ifBlank { url }, url, System.currentTimeMillis())) + history).take(200)
        save("hist", history)
    }

    fun clearHistory() {
        history = emptyList()
        save("hist", history)
    }
}
