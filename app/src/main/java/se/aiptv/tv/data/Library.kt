package se.aiptv.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LiveLib(val cats: List<Category>, val channels: List<Channel>) {
    val byKey: Map<String, Channel> = HashMap<String, Channel>().apply {
        channels.forEach { ch -> put(ch.key, ch); ch.variants.forEach { put(it.id.toString(), ch) } }
    }
    val byEpgId: Map<String, List<Channel>> = channels.filter { !it.epgId.isNullOrBlank() }.groupBy { it.epgId!!.lowercase() }
}
class VodLib(val cats: List<Category>, val items: List<Vod>) { val byId = items.associateBy { it.id } }
class SeriesLib(val cats: List<Category>, val items: List<Series>) { val byId = items.associateBy { it.id } }

/** Biblioteket för aktivt konto, i minnet. Laddas från diskcache – servern kontaktas högst en gång i veckan. */
object Library {
    var live by mutableStateOf<LiveLib?>(null); private set
    var vod by mutableStateOf<VodLib?>(null); private set
    var series by mutableStateOf<SeriesLib?>(null); private set
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false); private set
    private val mutex = Mutex()

    fun clear() { live = null; vod = null; series = null; error = null }

    suspend fun loadAll(force: Boolean = false) = mutex.withLock {
        val a = Store.account ?: return@withLock
        loading = true
        error = null
        try {
            coroutineScope {
                val l: Deferred<Unit> = async { loadLive(a, force) }
                val v: Deferred<Unit> = async { loadVod(a, force) }
                val s: Deferred<Unit> = async { loadSeries(a, force) }
                l.await(); v.await(); s.await()
            }
        } catch (e: OutOfMemoryError) {
            live = null; vod = null; series = null; System.gc()
            error = "Biblioteket är för stort för TV:ns minne. Prova att starta om appen."
        } catch (e: Exception) {
            Log.e(e); error = e.message ?: "Kunde inte läsa biblioteket"
        } finally { loading = false }
    }

    suspend fun reloadLive() {
        val a = Store.account ?: return
        loadLive(a, false)
    }

    private suspend fun loadLive(a: Account, force: Boolean) {
        val cats = Xtream.categories(a, "live", force)
        val streams = Xtream.live(a, force)
        val chans = Dedupe.group(streams, Store.settings.mergeDupes)
        countCats(cats, chans.map { it.cats })
        live = LiveLib(sortCats(cats), chans.distinctBy { it.key })
        migrateLive(live!!)
    }

    private suspend fun loadVod(a: Account, force: Boolean) {
        val cats = Xtream.categories(a, "vod", force)
        val items = Xtream.vod(a, force)
        countCats(cats, items.map { it.cats })
        vod = VodLib(sortCats(cats), items)
    }

    private suspend fun loadSeries(a: Account, force: Boolean) {
        val cats = Xtream.categories(a, "series", force)
        val items = Xtream.series(a, force)
        countCats(cats, items.map { it.cats })
        series = SeriesLib(sortCats(cats), items)
    }

    private fun countCats(cats: List<Category>, itemCats: List<List<String>>) {
        val m = cats.associateBy { it.id }
        itemCats.forEach { l -> l.forEach { m[it]?.count = (m[it]?.count ?: 0) + 1 } }
    }

    /** SE först, sedan SCA/NORDIC osv. enligt inställningen, sist allt annat (t.ex. NL). Tomma kategorier bort. */
    fun sortCats(cats: List<Category>): List<Category> {
        val order = Store.settings.catOrder.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        return cats.filter { it.count > 0 }.withIndex().sortedWith(compareBy<IndexedValue<Category>> {
            val i = order.indexOf(it.value.prefix); if (i < 0) order.size else i
        }.thenBy { it.index }).map { it.value }
    }

    // Favoriter/historik från enskilda strömmar flyttas till den ihopslagna kanalen.
    private fun migrateLive(l: LiveLib) {
        val d = Store.d
        var changed = false
        for (ch in l.channels) if (ch.variants.size > 1) for (v in ch.variants) {
            if (d.favLive.remove(v.id.toString())) { d.favLive.add(ch.key); changed = true }
        }
        val seen = HashSet<String>()
        val newHist = d.hist.mapNotNull { h ->
            val id = if (h.type == "live") l.byKey[h.id]?.key ?: h.id else h.id
            if (id != h.id) changed = true
            if (seen.add(h.type + ":" + id)) h.copy(id = id) else null
        }
        if (changed) Store.edit { d.hist = newHist.toMutableList() }
    }

    // ---------- Barnprofil ----------
    private val ADULT = Regex("adult|xxx|18\\+|porn|vuxen|erotic|for adults", RegexOption.IGNORE_CASE)
    fun catHidden(c: Category): Boolean =
        (Store.viewer.kids && ADULT.containsMatchIn(c.name)) || c.id in Store.settings.hiddenCats

    fun visibleCats(cats: List<Category>) = cats.filter { !catHidden(it) }

    /** Live-kategorier som visas i listan: bara svenska om det läget är på (och leverantören har några svenska). */
    fun liveCats(): List<Category> {
        val l = live ?: return emptyList()
        val all = visibleCats(l.cats)
        if (!Store.settings.liveSweOnly) return all
        return all.filter { it.swedish }.ifEmpty { all }
    }

    private fun allowed(itemCats: List<String>, cats: List<Category>): Boolean {
        if (!Store.viewer.kids && Store.settings.hiddenCats.isEmpty()) return true
        val hidden = cats.filter { catHidden(it) }.map { it.id }.toSet()
        return itemCats.isEmpty() || itemCats.any { it !in hidden }
    }

    fun channelsIn(catId: String?): List<Channel> {
        val l = live ?: return emptyList()
        val list = when (catId) {
            null, "all" -> if (Store.settings.liveSweOnly) {
                val swe = liveCats().map { it.id }.toSet()
                l.channels.filter { ch -> ch.cats.any { it in swe } }.ifEmpty { l.channels }
            } else l.channels
            "fav" -> l.channels.filter { it.key in Store.d.favLive }
            "hist" -> Store.d.hist.filter { it.type == "live" }.mapNotNull { l.byKey[it.id] }
            else -> l.channels.filter { catId in it.cats }
        }
        return list.filter { allowed(it.cats, l.cats) }.distinctBy { it.key }
    }

    fun vodIn(catId: String?): List<Vod> {
        val l = vod ?: return emptyList()
        val list = when (catId) {
            null, "all" -> l.items
            "fav" -> l.items.filter { it.id.toString() in Store.d.favVod }
            "new" -> l.items.sortedByDescending { it.added }.take(300)
            else -> l.items.filter { catId in it.cats }
        }
        return list.filter { allowed(it.cats, l.cats) }
    }

    fun seriesIn(catId: String?): List<Series> {
        val l = series ?: return emptyList()
        val list = when (catId) {
            null, "all" -> l.items
            "fav" -> l.items.filter { it.id.toString() in Store.d.favSeries }
            "new" -> l.items.sortedByDescending { it.added }.take(300)
            else -> l.items.filter { catId in it.cats }
        }
        return list.filter { allowed(it.cats, l.cats) }
    }

    /** Filmer/serier i de högst prioriterade kategorierna (SE före SCA osv.) – för startsidans rader. */
    fun preferredVod(limit: Int): List<Vod> {
        val l = vod ?: return emptyList()
        val rank = l.cats.withIndex().associate { it.value.id to it.index }
        return l.items.filter { allowed(it.cats, l.cats) }.sortedWith(
            compareBy<Vod> { it.cats.minOfOrNull { c -> rank[c] ?: 9999 } ?: 9999 }.thenByDescending { it.added }
        ).take(limit)
    }

    fun preferredSeries(limit: Int): List<Series> {
        val l = series ?: return emptyList()
        val rank = l.cats.withIndex().associate { it.value.id to it.index }
        return l.items.filter { allowed(it.cats, l.cats) }.sortedWith(
            compareBy<Series> { it.cats.minOfOrNull { c -> rank[c] ?: 9999 } ?: 9999 }.thenByDescending { it.added }
        ).take(limit)
    }

    class SearchResult(val channels: List<Channel>, val vods: List<Vod>, val series: List<Series>)

    fun search(q: String): SearchResult {
        val words = norm(q).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return SearchResult(emptyList(), emptyList(), emptyList())
        fun ok(s: String) = words.all { s.contains(it) }
        val l = live; val v = vod; val s = series
        return SearchResult(
            l?.channels?.filter { ok(it.search) && allowed(it.cats, l.cats) }?.take(60) ?: emptyList(),
            v?.items?.filter { ok(it.search) && allowed(it.cats, v.cats) }?.take(120) ?: emptyList(),
            s?.items?.filter { ok(it.search) && allowed(it.cats, s.cats) }?.take(120) ?: emptyList(),
        )
    }
}
