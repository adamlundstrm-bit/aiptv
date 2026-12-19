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
    var imdbId: String? = null,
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
    /** IMDb:s topplista genom tiderna (via TMDB:s bäst betygsatta), bara filmer du har. */
    var top by mutableStateOf<List<DiscoverItem>>(emptyList()); private set
    /** Det som trendar just nu (TMDB, veckans trender) – bara det som finns i ditt bibliotek. */
    var trending by mutableStateOf<List<DiscoverItem>>(emptyList()); private set
    private val TREND = Provider("", "Trendar", 0xFFF5A524)
    /** Vad som hände senast – visas under Inställningar så att det går att felsöka. */
    var status by mutableStateOf("inte hämtat än"); private set
    private val TOP = Provider("", "IMDb", 0xFFF5C518)

    fun providerByName(n: String): Provider = providers.firstOrNull { it.name == n } ?: if (n == "IMDb") TOP else TREND

    /** Från startsidans ögonblicksbild: visa direkt, innan TMDB och biblioteket hunnit laddas. */
    fun restore(r: List<Pair<Provider, List<DiscoverItem>>>, t: List<DiscoverItem>, tp: List<DiscoverItem>) {
        if (rows.isEmpty()) rows = r
        if (trending.isEmpty()) trending = t
        if (top.isEmpty()) top = tp
    }
    private val lock = Mutex()
    private val dir by lazy { File(Net.cacheDir, "discover").apply { mkdirs() } }

    private fun key(s: String) = norm(MetaRepo.cleanTitle(s)).replace(Regex("[^a-z0-9]+"), " ").trim()

    suspend fun load() = lock.withLock {
        if (!MetaRepo.hasTmdb) { status = "ingen TMDB-nyckel"; return@withLock }
        val vod = Library.vod; val ser = Library.series
        if (vod == null && ser == null) { status = "biblioteket är inte inläst än"; return@withLock }
        status = "hämtar…"
        DataFeed.tmdb(dir)
        val stats = ArrayList<String>()
        var errors = 0; var lastErr = ""
        rows = withContext(Dispatchers.Default) {
            // Register för att hitta titlarna i biblioteket: TMDB-id först, annars titel (+ år).
            val vById = vod?.items?.filter { !it.tmdb.isNullOrBlank() }?.associateBy { it.tmdb!! } ?: emptyMap()
            val sById = ser?.items?.filter { !it.tmdb.isNullOrBlank() }?.associateBy { it.tmdb!! } ?: emptyMap()
            val vByT = HashMap<String, MutableList<Vod>>().also { m -> vod?.items?.forEach { m.getOrPut(key(it.name)) { mutableListOf() }.add(it) } }
            val sByT = HashMap<String, MutableList<Series>>().also { m -> ser?.items?.forEach { m.getOrPut(key(it.name)) { mutableListOf() }.add(it) } }
            fun <T> pick(c0: List<T>?, year: String, y: (T) -> String): T? {
                if (c0.isNullOrEmpty()) return null
                // Bara SE och SCA (SE före SCA, HD före 4K) – aldrig något annat språk i topplistorna.
                val c = c0.mapNotNull { x ->
                    val ok = when (x) { is Vod -> Library.vodTop(x); is Series -> Library.seriesTop(x); else -> false }
                    val r = when (x) { is Vod -> Library.nordicRank(Library.vodLang(x)) * 2 + (if (Library.isUhd(x)) 1 else 0); is Series -> Library.nordicRank(Library.seriesLang(x)) * 2; else -> 0 }
                    if (!ok) null else x to r
                }.sortedBy { it.second }.map { it.first }
                if (c.isEmpty()) return null
                val yi = year.toIntOrNull() ?: return c.first()
                return c.firstOrNull { y(it).toIntOrNull()?.let { v -> kotlin.math.abs(v - yi) <= 1 } ?: false } ?: c.firstOrNull { y(it).isBlank() }
                    ?: if (c.size == 1) c.first() else null
            }
            fun matchAll(j: JSONObject, kind: String, p: Provider, into: MutableList<DiscoverItem>) {
                val arr = j.optJSONArray("results") ?: return
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id")
                    val title = o.optString(if (kind == "movie") "title" else "name")
                    val orig = o.optString(if (kind == "movie") "original_title" else "original_name")
                    val year = o.optString(if (kind == "movie") "release_date" else "first_air_date").take(4)
                    var v: Vod? = null; var s: Series? = null
                    if (kind == "movie") v = pick(listOfNotNull(vById[id.toString()]) + (vByT[key(title)] ?: vByT[key(orig)] ?: emptyList()), year) { it.year }
                    else s = pick(listOfNotNull(sById[id.toString()]) + (sByT[key(title)] ?: sByT[key(orig)] ?: emptyList()), year) { it.year }
                    if (v == null && s == null) continue
                    if (v != null && !Library.vodAllowed(v)) continue
                    fun img(k: String, size: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }?.let { IMG + size + it }
                    into += DiscoverItem(id, title, year, o.optString("overview"), img("backdrop_path", "w1280"), img("poster_path", "w342"),
                        o.optDouble("popularity", 0.0), v, s, p)
                }
            }
            // IMDb-topplistan: TMDB:s bäst betygsatta filmer (de med många röster), sorteras sedan på IMDb-betyg.
            val topFound = ArrayList<DiscoverItem>()
            for (page in 1..12) {
                val j = try { fetchPath("top_$page", "/movie/top_rated", "&page=$page") } catch (e: Exception) { errors++; lastErr = e.message ?: ""; null } ?: continue
                matchAll(j, "movie", TOP, topFound)
            }
            top = topFound.distinctBy { it.vod?.id }.take(60)
            // Trendar just nu: filmer och serier blandat, i trendordning.
            val trendFound = ArrayList<DiscoverItem>()
            for (page in 1..4) {
                val j = try { fetchPath("trend_$page", "/trending/all/week", "&page=$page", 6 * 3_600_000L) } catch (e: Exception) { errors++; lastErr = e.message ?: ""; null } ?: continue
                val arr = j.optJSONArray("results") ?: continue
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val kind = when (o.optString("media_type")) { "movie" -> "movie"; "tv" -> "tv"; else -> continue }
                    matchAll(JSONObject().put("results", org.json.JSONArray().put(o)), kind, TREND, trendFound)
                }
            }
            trending = trendFound.distinctBy { (it.vod?.id ?: 0).toString() + "/" + (it.series?.id ?: 0) }.take(20)
            stats += "trendar ${trending.size}"
            stats += "IMDb-topplistan ${top.size}"
            providers.map { p ->
                val found = ArrayList<DiscoverItem>()
                var total = 0
                for (kind in listOf("movie", "tv")) for (page in 1..3) {
                    val j = try { fetch(kind, p, page) } catch (e: Exception) { errors++; lastErr = e.message ?: ""; null } ?: continue
                    total += j.optJSONArray("results")?.length() ?: 0
                    matchAll(j, kind, p, found)
                }
                val list = found.distinctBy { (it.vod?.id ?: 0).toString() + "/" + (it.series?.id ?: 0) }.sortedByDescending { it.popularity }.take(20)
                stats += "${p.name} ${list.size} av $total"
                p to list
            }.filter { it.second.size >= 2 }
        }
        status = (if (errors > 0) "fel från TMDB: $lastErr · " else "") + "i ditt bibliotek: " + stats.joinToString(", ")
        // IMDb-id för topplistan (sparas i 30 dagar), så att betyget kan visas och sorteras.
        withContext(Dispatchers.IO) {
            top.forEach { t -> if (t.imdbId == null) t.imdbId = try { MetaRepo.get("movie", t.title, t.year, t.tmdbId.toString())?.imdbId } catch (_: Exception) { null } }
        }
        top = top.toList()
    }

    private suspend fun fetchPath(name: String, path: String, extra: String, maxAge: Long = 3 * 86_400_000L): JSONObject? = withContext(Dispatchers.IO) {
        val f = File(dir, "$name.json")
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < maxAge) {
            try { return@withContext JSONObject(f.readText()) } catch (_: Exception) {}
        }
        try { val j = MetaRepo.tmdb(path, extra); f.writeText(j.toString()); j }
        catch (e: Exception) { if (f.exists()) JSONObject(f.readText()) else throw e }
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
        } catch (e: Exception) { if (f.exists()) JSONObject(f.readText()) else throw e }
    }
}
