package se.aiptv.tv.data

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Category(val id: String, val name: String) {
    var count = 0
    val prefix: String = Category.alias(CAT_PREFIX.find(Dedupe.normSup(name))?.groupValues?.get(1)?.uppercase() ?: "")
        .let { p -> if (p.isEmpty() && SWE.containsMatchIn(name)) "SE" else p }
    /** Svensk kategori: "SE | …", "SWEDEN …", "Sverige", "Svenska kanaler" osv. */
    val swedish: Boolean = prefix == "SE" || SWE.containsMatchIn(name)

    companion object {
        private val CAT_PREFIX = Regex("^\\s*[\\[|(]?\\s*([A-Za-zÅÄÖåäö]{2,12})\\s*[\\]|):\\-]+\\s*")
        private val SWE = Regex("\\b(sweden|sverige|svensk\\w*|swedish)\\b|^\\s*[\\[(|]?\\s*(se|swe)\\b", RegexOption.IGNORE_CASE)
        fun alias(p: String) = when (p) {
            "SWEDEN", "SVERIGE", "SWE", "SV", "SWEDISH", "SVENSK", "SVENSKA" -> "SE"
            "SCANDINAVIA", "SKANDINAVIEN", "NORDEN" -> "SCA"
            "NORWAY", "NORGE" -> "NO"; "DENMARK", "DANMARK" -> "DK"; "FINLAND", "SUOMI" -> "FI"
            "ENGLAND", "GB", "BRITAIN" -> "UK"; "USA" -> "US"; "ENGLISH" -> "EN"
            else -> p
        }
    }
}

class LiveStream(
    val id: Int, val name: String, val logo: String?, val cats: List<String>, val num: Int,
    val epgId: String?, val archive: Boolean, val archiveDays: Int,
) { val q = Dedupe.quality(name) }

class Channel(
    val key: String, val name: String, val variants: List<LiveStream>, val cats: List<String>,
    val num: Int, val logo: String?, val epgId: String?,
) {
    val search = norm(name + " " + variants.joinToString(" ") { it.name })
    val archive get() = variants.any { it.archive }
    companion object {
        fun single(s: LiveStream) = Channel(s.id.toString(), s.name, listOf(s), s.cats, s.num, s.logo, s.epgId)
    }
}

class Vod(
    val id: Int, val name: String, val logo: String?, val cats: List<String>, val added: Long,
    val rating: Float, val ext: String, val year: String, val tmdb: String?,
) { val search = norm(name) }

class Series(
    val id: Int, val name: String, val cover: String?, val cats: List<String>, val added: Long,
    val rating: Float, val year: String, val tmdb: String?,
) { val search = norm(name) }

class EpgItem(val title: String, val desc: String, val start: Long, val end: Long, val archive: Boolean = false)

class AccountInfo(val ok: Boolean, val message: String, val expires: Long, val maxCons: String, val activeCons: String, val timezone: String?)

/** Allt som pratar med Xtream-servern. */
object Xtream {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    fun base(a: Account): String {
        var s = a.server.trim().trimEnd('/')
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
        return s
    }
    fun api(a: Account, action: String? = null, extra: String = "") =
        "${base(a)}/player_api.php?username=${enc(a.user)}&password=${enc(a.pass)}" + (if (action != null) "&action=$action" else "") + extra

    fun liveUrl(a: Account, id: Int) = "${base(a)}/live/${enc(a.user)}/${enc(a.pass)}/$id.ts"
    fun movieUrl(a: Account, id: Int, ext: String) = "${base(a)}/movie/${enc(a.user)}/${enc(a.pass)}/$id.$ext"
    fun episodeUrl(a: Account, id: String, ext: String) = "${base(a)}/series/${enc(a.user)}/${enc(a.pass)}/$id.$ext"

    var serverTimeZone: TimeZone = TimeZone.getDefault()

    /** Catch-up: spela en sändning från början (kräver att leverantören sparar arkiv). */
    fun timeshiftUrl(a: Account, id: Int, start: Long, durationMin: Int): String {
        val f = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply { timeZone = serverTimeZone }
        return "${base(a)}/timeshift/${enc(a.user)}/${enc(a.pass)}/$durationMin/${f.format(start)}/$id.ts"
    }

    suspend fun accountInfo(a: Account): AccountInfo {
        val j = Net.obj(api(a))
        val u = j.optJSONObject("user_info") ?: return AccountInfo(false, "Servern svarade inte som en Xtream-server", 0, "?", "?", null)
        val s = j.optJSONObject("server_info")
        val tz = s?.optString("timezone")?.takeIf { it.isNotBlank() }
        if (tz != null) serverTimeZone = TimeZone.getTimeZone(tz)
        val auth = u.opt("auth")?.toString() == "1"
        val status = u.optString("status", "")
        return AccountInfo(
            ok = auth && (status.isEmpty() || status.equals("Active", true)),
            message = if (!auth) "Fel användarnamn eller lösenord" else if (status.isNotEmpty() && !status.equals("Active", true)) "Kontot har status: $status" else "OK",
            expires = u.optString("exp_date").toLongOrNull()?.times(1000) ?: 0,
            maxCons = u.optString("max_connections", "?"), activeCons = u.optString("active_cons", "0"), timezone = tz,
        )
    }

    // ---------- Strömmande inläsning av stora listor ----------
    private fun JsonReader.str(): String? = when (peek()) {
        JsonToken.NULL -> { nextNull(); null }
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        else -> { skipValue(); null }
    }

    private fun JsonReader.strList(): List<String> {
        val out = mutableListOf<String>()
        if (peek() == JsonToken.BEGIN_ARRAY) {
            beginArray(); while (hasNext()) str()?.let { out += it }; endArray()
        } else str()?.let { out += it }
        return out
    }

    /** Läser en lista med objekt fält för fält – utan att hela filen hamnar i minnet som JSON. */
    private fun <T> readList(file: File, map: (Map<String, String>, List<String>) -> T?): List<T> {
        val out = ArrayList<T>()
        JsonReader(file.bufferedReader(Charsets.UTF_8)).use { r ->
            r.isLenient = true
            val readObj: () -> Unit = {
                val m = HashMap<String, String>(24)
                var catIds: List<String> = emptyList()
                r.beginObject()
                while (r.hasNext()) {
                    val n = r.nextName()
                    if (n == "category_ids") catIds = r.strList()
                    else if (r.peek() == JsonToken.BEGIN_OBJECT || r.peek() == JsonToken.BEGIN_ARRAY) r.skipValue()
                    else r.str()?.let { m[n] = it }
                }
                r.endObject()
                map(m, catIds)?.let { out += it }
            }
            when (r.peek()) {
                JsonToken.BEGIN_ARRAY -> { r.beginArray(); while (r.hasNext()) { if (r.peek() == JsonToken.BEGIN_OBJECT) readObj() else r.skipValue() }; r.endArray() }
                JsonToken.BEGIN_OBJECT -> {
                    // Vissa servrar skickar ett objekt med id som nycklar.
                    r.beginObject()
                    while (r.hasNext()) { r.nextName(); if (r.peek() == JsonToken.BEGIN_OBJECT) readObj() else r.skipValue() }
                    r.endObject()
                }
                else -> throw IOException("Oväntat svar från servern")
            }
        }
        return out
    }

    private fun cats(m: Map<String, String>, ids: List<String>) =
        (ids.ifEmpty { listOfNotNull(m["category_id"]) }).distinct()

    private val YEAR = Regex("\\b(19[3-9]\\d|20[0-4]\\d)\\b")
    private fun year(m: Map<String, String>, name: String) =
        (m["year"] ?: m["releaseDate"] ?: m["release_date"] ?: YEAR.find(name)?.value ?: "").take(4)

    suspend fun categories(a: Account, type: String, force: Boolean): List<Category> = withContext(Dispatchers.IO) {
        val action = when (type) { "live" -> "get_live_categories"; "vod" -> "get_vod_categories"; else -> "get_series_categories" }
        val f = Net.cached("${a.id}_${type}_cats", api(a, action), MAX_AGE, force)
        readList(f) { m, _ -> m["category_id"]?.let { Category(it, m["category_name"] ?: "?") } }.distinctBy { it.id }
    }

    suspend fun live(a: Account, force: Boolean): List<LiveStream> = withContext(Dispatchers.IO) {
        val f = Net.cached("${a.id}_live_items", api(a, "get_live_streams"), MAX_AGE, force)
        readList(f) { m, ids ->
            val id = m["stream_id"]?.toIntOrNull() ?: return@readList null
            LiveStream(id, m["name"] ?: "", m["stream_icon"], cats(m, ids), m["num"]?.toIntOrNull() ?: 0,
                m["epg_channel_id"], m["tv_archive"] == "1", m["tv_archive_duration"]?.toIntOrNull() ?: 0)
        }.distinctBy { it.id }
    }

    suspend fun vod(a: Account, force: Boolean): List<Vod> = withContext(Dispatchers.IO) {
        val f = Net.cached("${a.id}_vod_items", api(a, "get_vod_streams"), MAX_AGE, force)
        readList(f) { m, ids ->
            val id = m["stream_id"]?.toIntOrNull() ?: return@readList null
            val name = m["name"] ?: m["title"] ?: ""
            Vod(id, name, m["stream_icon"], cats(m, ids), m["added"]?.toLongOrNull() ?: 0, m["rating"]?.toFloatOrNull() ?: 0f,
                m["container_extension"]?.ifBlank { null } ?: "mp4", year(m, name), (m["tmdb"] ?: m["tmdb_id"])?.takeIf { it.isNotBlank() && it != "0" })
        }.distinctBy { it.id }
    }

    suspend fun series(a: Account, force: Boolean): List<Series> = withContext(Dispatchers.IO) {
        val f = Net.cached("${a.id}_series_items", api(a, "get_series"), MAX_AGE, force)
        readList(f) { m, ids ->
            val id = m["series_id"]?.toIntOrNull() ?: return@readList null
            val name = m["name"] ?: ""
            Series(id, name, m["cover"], cats(m, ids), m["last_modified"]?.toLongOrNull() ?: 0, m["rating"]?.toFloatOrNull() ?: 0f,
                year(m, name), (m["tmdb"] ?: m["tmdb_id"])?.takeIf { it.isNotBlank() && it != "0" })
        }.distinctBy { it.id }
    }

    private fun b64(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        return try { String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8) } catch (e: Exception) { s }
    }

    private fun parseEpg(j: JSONObject): List<EpgItem> {
        val arr = j.optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<EpgItem>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val s = e.optString("start_timestamp").toLongOrNull()?.times(1000) ?: continue
            val en = (e.optString("stop_timestamp").ifBlank { e.optString("end_timestamp") }).toLongOrNull()?.times(1000) ?: continue
            out += EpgItem(b64(e.optString("title")), b64(e.optString("description")), s, en, e.optInt("has_archive", 0) == 1)
        }
        return out.sortedBy { it.start }
    }

    private val epgCache = HashMap<Int, Pair<Long, List<EpgItem>>>()

    /** Nu och nästa för en kanal (cachas 10 min). */
    suspend fun shortEpg(a: Account, streamId: Int, limit: Int = 10): List<EpgItem> {
        synchronized(epgCache) { epgCache[streamId]?.let { if (System.currentTimeMillis() - it.first < 600_000) return it.second } }
        val list = try { parseEpg(Net.obj(api(a, "get_short_epg", "&stream_id=$streamId&limit=$limit"))) } catch (e: Exception) { emptyList() }
        synchronized(epgCache) { epgCache[streamId] = System.currentTimeMillis() to list }
        return list
    }

    /** Hela dygnets guide inkl. tidigare program (för "spela från början"). */
    suspend fun fullEpg(a: Account, streamId: Int): List<EpgItem> =
        try { parseEpg(Net.obj(api(a, "get_simple_data_table", "&stream_id=$streamId"))) } catch (e: Exception) { emptyList() }

    suspend fun vodInfo(a: Account, id: Int): JSONObject = Net.obj(api(a, "get_vod_info", "&vod_id=$id"))
    suspend fun seriesInfo(a: Account, id: Int): JSONObject = Net.obj(api(a, "get_series_info", "&series_id=$id"))

    fun xmltvUrl(a: Account) = "${base(a)}/xmltv.php?username=${enc(a.user)}&password=${enc(a.pass)}"

    const val MAX_AGE = 7L * 24 * 3600 // biblioteket hämtas om högst en gång i veckan (skonsamt mot leverantören)
}
