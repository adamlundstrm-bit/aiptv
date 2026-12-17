package se.aiptv.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** En streamingtjänst. id = TMDB:s leverantörs-id (flera med |), color = tjänstens färg. */
class Provider(val ids: String, val name: String, val color: Long)

/** En titel som är populär på en tjänst OCH finns i ditt bibliotek. */
class DiscoverItem(
    val tmdbId: Int, val title: String, val year: String, val overview: String,
    val backdrop: String?, val poster: String?, val popularity: Double,
    val vod: Vod?, val series: Series?, val provider: Provider,
)

/**
 * "Populärt på Netflix" osv. Hämtar vad som är populärt på varje tjänst i Sverige från TMDB
 * (samma nyckel som affischerna) och visar bara det som finns i ditt bibliotek – så allt går att spela.
 */
object Discover {
    val providers = listOf(
        Provider("8", "Netflix", 0xFFE50914),
        Provider("337", "Disney+", 0xFF113CCF),
        Provider("1899|384", "Max", 0xFF0029E6),
        Provider("76", "Viaplay", 0xFFE5007E),
        Provider("119|9", "Prime Video", 0xFF00A8E1),
    )
    private const val IMG = "https://image.tmdb.org/t/p/"
    var rows by mutableStateOf<List<Pair<Provider, List<DiscoverItem>>>>(emptyList()); private set
    private val lock = Mutex()
    private val dir by lazy { File(Net.cacheDir, "discover").apply { mkdirs() } }

    private fun key(s: String) = norm(MetaRepo.cleanTitle(s)).replace(Regex("[^a-z0-9]+"), " ").trim()

    suspend fun load() = lock.withLock {
        if (!MetaRepo.hasTmdb) return@withLock
        val vod = Library.vod; val ser = Library.series
        if (vod == null && ser == null) return@withLock
        rows = withContext(Dispatchers.Default) {
            // Register för att hitta titlarna i biblioteket: TMDB-id först, annars titel (+ år).
            val vById = vod?.items?.filter { !it.tmdb.isNullOrBlank() }?.associateBy { it.tmdb!! } ?: emptyMap()
            val sById = ser?.items?.filter { !it.tmdb.isNullOrBlank() }?.associateBy { it.tmdb!! } ?: emptyMap()
            val vByT = HashMap<String, MutableList<Vod>>().also { m -> vod?.items?.forEach { m.getOrPut(key(it.name)) { mutableListOf() }.add(it) } }
            val sByT = HashMap<String, MutableList<Series>>().also { m -> ser?.items?.forEach { m.getOrPut(key(it.name)) { mutableListOf() }.add(it) } }
            fun <T> pick(c: List<T>?, year: String, y: (T) -> String): T? {
                if (c.isNullOrEmpty()) return null
                val yi = year.toIntOrNull() ?: return c.first()
                return c.firstOrNull { y(it).toIntOrNull()?.let { v -> kotlin.math.abs(v - yi) <= 1 } ?: false } ?: c.firstOrNull { y(it).isBlank() }
            }
            providers.map { p ->
                val found = ArrayList<DiscoverItem>()
                for (kind in listOf("movie", "tv")) for (page in 1..2) {
                    val j = try { fetch(kind, p, page) } catch (_: Exception) { null } ?: continue
                    val arr = j.optJSONArray("results") ?: continue
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optInt("id")
                        val title = o.optString(if (kind == "movie") "title" else "name")
                        val orig = o.optString(if (kind == "movie") "original_title" else "original_name")
                        val year = o.optString(if (kind == "movie") "release_date" else "first_air_date").take(4)
                        var v: Vod? = null; var s: Series? = null
                        if (kind == "movie") v = vById[id.toString()] ?: pick(vByT[key(title)] ?: vByT[key(orig)], year) { it.year }
                        else s = sById[id.toString()] ?: pick(sByT[key(title)] ?: sByT[key(orig)], year) { it.year }
                        if (v == null && s == null) continue
                        if (v != null && !Library.vodAllowed(v)) continue
                        fun img(k: String, size: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }?.let { IMG + size + it }
                        found += DiscoverItem(id, title, year, o.optString("overview"), img("backdrop_path", "w1280"), img("poster_path", "w342"),
                            o.optDouble("popularity", 0.0), v, s, p)
                    }
                }
                p to found.distinctBy { (it.vod?.id ?: 0).toString() + "/" + (it.series?.id ?: 0) }.sortedByDescending { it.popularity }.take(20)
            }.filter { it.second.size >= 3 }
        }
    }

    /** Svaret sparas 12 timmar så att startsidan går snabbt och TMDB inte frågas i onödan. */
    private suspend fun fetch(kind: String, p: Provider, page: Int): JSONObject? = withContext(Dispatchers.IO) {
        val f = File(dir, "${kind}_${p.ids.replace('|', '_')}_$page.json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 12 * 3_600_000L) {
            try { return@withContext JSONObject(f.readText()) } catch (_: Exception) {}
        }
        try {
            val j = MetaRepo.tmdb("/discover/$kind", "&watch_region=SE&with_watch_providers=${java.net.URLEncoder.encode(p.ids, "UTF-8")}" +
                "&sort_by=popularity.desc&page=$page&include_adult=false")
            f.writeText(j.toString()); j
        } catch (e: Exception) { if (f.exists()) JSONObject(f.readText()) else null }
    }
}
