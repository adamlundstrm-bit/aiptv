package se.aiptv.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Ögonblicksbild av startsidan. Sparas när allt är inläst och visas direkt vid nästa start,
 * medan hela biblioteket läses in i bakgrunden. Innehåller bara de titlar som syns på Hem.
 */
object HomeCache {
    var vod by mutableStateOf<VodLib?>(null); private set
    var series by mutableStateOf<SeriesLib?>(null); private set
    var newVod by mutableStateOf<List<Vod>>(emptyList()); private set
    var newSeries by mutableStateOf<List<Series>>(emptyList()); private set
    var uhd by mutableStateOf<List<Vod>>(emptyList()); private set
    /** Toppkortets första bild just nu (sätts av Hem), sparas så att den kan förberedas vid nästa start. */
    @Volatile var heroHint: String? = null

    // "home2": äldre bilder kan innehålla titlar på andra språk än SE/SCA och läses därför inte längre.
    private fun file(a: Account) = File(Net.cacheDir, "home2_${a.id}_${Store.viewer.id}.json")

    private fun vj(v: Vod) = JSONObject().put("i", v.id).put("n", v.name).put("l", v.logo ?: "").put("c", JSONArray(v.cats)).put("a", v.added)
        .put("r", v.rating.toDouble()).put("e", v.ext).put("y", v.year).put("t", v.tmdb ?: "")
    private fun sj(s: Series) = JSONObject().put("i", s.id).put("n", s.name).put("l", s.cover ?: "").put("c", JSONArray(s.cats)).put("a", s.added)
        .put("r", s.rating.toDouble()).put("y", s.year).put("t", s.tmdb ?: "")
    private fun cats(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.optString(it) }
    private fun JSONObject.s(k: String) = optString(k).ifBlank { null }
    private fun vo(o: JSONObject) = Vod(o.optInt("i"), o.optString("n"), o.s("l"), cats(o.optJSONArray("c")), o.optLong("a"), o.optDouble("r").toFloat(), o.optString("e", "mp4"), o.optString("y"), o.s("t"))
    private fun so(o: JSONObject) = Series(o.optInt("i"), o.optString("n"), o.s("l"), cats(o.optJSONArray("c")), o.optLong("a"), o.optDouble("r").toFloat(), o.optString("y"), o.s("t"))

    private fun dj(d: DiscoverItem) = JSONObject().put("id", d.tmdbId).put("ti", d.title).put("y", d.year).put("o", d.overview).put("b", d.backdrop ?: "")
        .put("p", d.poster ?: "").put("pop", d.popularity).put("v", d.vod?.id ?: 0).put("s", d.series?.id ?: 0).put("pv", d.provider.name).put("im", d.imdbId ?: "")

    /** Klar = ögonblicksbilden är inläst (eller finns inte). Innan dess visar Hem bara bakgrunden, ingen "Laddar"-text. */
    var done by mutableStateOf(false); private set
    private val lock = kotlinx.coroutines.sync.Mutex()
    private var loadedFrom: String? = null

    /** Startas redan när appen skapas, parallellt med att fönstret ritas upp. */
    fun preload() {
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { load() }
    }

    /** Läser bilden (snabbt, liten fil) – körs innan biblioteket läses in. Läses bara en gång per konto och tittare. */
    suspend fun load() = lock.withLock { withContext(Dispatchers.IO) {
        try { loadNow() } finally { done = true }
    } }

    private fun loadNow() {
        val a = Store.account ?: return
        val f = file(a)
        if (loadedFrom == f.path) return
        loadedFrom = f.path
        if (!f.exists()) return
        try {
            val j = JSONObject(f.readText())
            val vods = j.optJSONArray("vods")?.let { arr -> List(arr.length()) { vo(arr.getJSONObject(it)) } } ?: emptyList()
            val sers = j.optJSONArray("series")?.let { arr -> List(arr.length()) { so(arr.getJSONObject(it)) } } ?: emptyList()
            val vl = VodLib(emptyList(), vods); val sl = SeriesLib(emptyList(), sers)
            fun ids(k: String) = j.optJSONArray(k)?.let { arr -> List(arr.length()) { arr.optInt(it) } } ?: emptyList()
            newVod = ids("newVod").mapNotNull { vl.byId[it] }
            newSeries = ids("newSeries").mapNotNull { sl.byId[it] }
            uhd = ids("uhd").mapNotNull { vl.byId[it] }
            fun items(arr: JSONArray?): List<DiscoverItem> = if (arr == null) emptyList() else List(arr.length()) { arr.getJSONObject(it) }.mapNotNull { o ->
                val p = Discover.providerByName(o.optString("pv"))
                val v = vl.byId[o.optInt("v")]; val s = sl.byId[o.optInt("s")]
                if (v == null && s == null) null else DiscoverItem(o.optInt("id"), o.optString("ti"), o.optString("y"), o.optString("o"), o.s("b"), o.s("p"),
                    o.optDouble("pop"), v, s, p, o.s("im"))
            }
            val rows = j.optJSONArray("rows")?.let { arr -> List(arr.length()) { arr.getJSONObject(it) } }?.map { r ->
                Discover.providerByName(r.optString("pv")) to items(r.optJSONArray("items"))
            }?.filter { it.second.isNotEmpty() } ?: emptyList()
            Discover.restore(rows, items(j.optJSONArray("trending")), items(j.optJSONArray("top")))
            vod = vl; series = sl
            warmImages(j)
        } catch (e: Exception) { Log.e(e) }
    }

    /**
     * Avkodar toppkortets bild och de första affischerna i förväg (från TV:ns bildcache), så att de syns
     * direkt när Hem ritas i stället för att tona in en och en.
     */
    private fun warmImages(j: JSONObject) {
        val ctx = Net.appContext ?: return
        val urls = ArrayList<String>()
        j.optString("hero").ifBlank { null }?.let { urls += it }
        newVod.take(8).mapNotNullTo(urls) { it.logo?.let { u -> se.aiptv.tv.ui.components.posterUrl(u) } }
        newSeries.take(8).mapNotNullTo(urls) { it.cover?.let { u -> se.aiptv.tv.ui.components.posterUrl(u) } }
        val loader = coil.Coil.imageLoader(ctx)
        urls.forEach { u -> loader.enqueue(coil.request.ImageRequest.Builder(ctx).data(u).build()) }
    }

    /** Sparar vad Hem visar just nu (anropas när biblioteket och topplistorna är klara). */
    private val saveLock = kotlinx.coroutines.sync.Mutex()
    suspend fun save() = saveLock.withLock { withContext(Dispatchers.Default) {
        val a = Store.account ?: return@withContext
        if (Library.vod == null && Library.series == null) return@withContext
        try {
            val nv = Library.preferredVod(30); val ns = Library.preferredSeries(30)
            val uh = Library.vod?.uhd?.filter { Library.vodAllowed(it) }?.take(30) ?: emptyList()
            val all = Discover.rows.flatMap { it.second } + Discover.trending + Discover.top
            val resumed = Store.d.resume.keys.filter { it.startsWith("m") }.mapNotNull { k -> k.drop(1).toIntOrNull()?.let { Library.vod?.byId?.get(it) } }
            val resumedS = Store.d.resume.values.mapNotNull { r -> r.ref.takeIf { it.startsWith("series:") }?.substringAfter(':')?.toIntOrNull()?.let { Library.series?.byId?.get(it) } }
            val vods = (nv + uh + resumed + all.mapNotNull { it.vod }).distinctBy { it.id }
            val sers = (ns + resumedS + all.mapNotNull { it.series }).distinctBy { it.id }
            val j = JSONObject()
                .put("vods", JSONArray(vods.map { vj(it) })).put("series", JSONArray(sers.map { sj(it) }))
                .put("newVod", JSONArray(nv.map { it.id })).put("newSeries", JSONArray(ns.map { it.id })).put("uhd", JSONArray(uh.map { it.id }))
                .put("rows", JSONArray(Discover.rows.map { (p, l) -> JSONObject().put("pv", p.name).put("items", JSONArray(l.map { dj(it) })) }))
                .put("trending", JSONArray(Discover.trending.map { dj(it) })).put("top", JSONArray(Discover.top.map { dj(it) }))
                .put("hero", heroHint ?: "")
            withContext(Dispatchers.IO) { val f = file(a); val tmp = File(f.path + ".tmp"); tmp.writeText(j.toString()); f.delete(); tmp.renameTo(f) }
        } catch (e: Exception) { Log.e(e) }
    } }
}
