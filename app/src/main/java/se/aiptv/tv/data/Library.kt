package se.aiptv.tv.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LiveLib(val cats: List<Category>, val channels: List<Channel>) {
    val byKey: Map<String, Channel> = HashMap<String, Channel>().apply {
        channels.forEach { ch -> put(ch.key, ch); ch.variants.forEach { put(it.id.toString(), ch) } }
    }
    val byEpgId: Map<String, List<Channel>> = channels.filter { !it.epgId.isNullOrBlank() }.groupBy { it.epgId!!.lowercase() }
}
class VodLib(val cats: List<Category>, val items: List<Vod>) {
    val byId = items.associateBy { it.id }
    val catById = cats.associateBy { it.id }
    /** Alla versioner av samma film (SE, SCA, 4K, HD …) grupperade på rensad titel, och på TMDB-id när leverantören har det. */
    val byTitle: Map<String, List<Vod>> by lazy { items.groupBy { Versions.titleKey(it.name, it.year) } }
    val byTmdb: Map<String, List<Vod>> by lazy { items.filter { it.tmdb != null }.groupBy { it.tmdb!! } }

    /** Alla filer med samma film, oavsett språk och kategori. */
    fun versionsOf(v: Vod): List<Vod> {
        val same = (listOf(v) + byTitle[Versions.titleKey(v.name, v.year)].orEmpty().filter { Versions.sameFilm(v, it) })
        return (same + same.mapNotNull { it.tmdb }.distinct().flatMap { byTmdb[it].orEmpty() }).distinctBy { it.id }
    }

    /**
     * Kategorierna filmen går att spela från: SE, SCA, övriga Norden och sist andra språk. En fil som ligger i flera
     * kategorier ger ett val per kategori. [hidden] = dolda kategorier (barnprofil/inställningar).
     */
    fun sourcesOf(v: Vod, hidden: Set<String>? = null): List<Source> = versionsOf(v).flatMap { x ->
        val cs = x.cats.mapNotNull { catById[it] }
        if (cs.isEmpty()) listOf(Source(x, null, Library.versionLabel(x), Library.langOf(x.name, x.cats, catById)))
        else cs.filter { hidden == null || it.id !in hidden }.map { c -> Source(x, c.id, Library.catLabel(c), Library.langOf(x.name, listOf(c.id), catById)) }
    }.sortedWith(compareBy({ Library.nordicRank(it.lang) }, { rank[it.catId] ?: 9999 })).ifEmpty { listOf(Library.sourceFor(v)) }
    // Räknas ut en gång vid inläsning (i bakgrunden) – inte varje gång skärmen ritas.
    private val rank = cats.withIndex().associate { it.value.id to it.index }
    /** Bara SE/SCA – startsidans rader och topplistor visar aldrig något annat språk. */
    val preferred: List<Vod> = items.filter { Library.topLang(Library.langOf(it.name, it.cats, catById)) }
        .map { it to (it.cats.minOfOrNull { c -> rank[c] ?: 9999 } ?: 9999) }
        .sortedWith(compareBy<Pair<Vod, Int>> { it.second }.thenByDescending { it.first.added }).take(600).map { it.first }
    val newest: List<Vod> = items.sortedByDescending { it.added }.take(600)
    val topRated: List<Vod> by lazy { items.filter { it.rating >= 7f && !it.logo.isNullOrBlank() }.sortedByDescending { it.rating }.take(200) }
    /** Filmer i 4K/UHD – i namnet eller i kategorin – nyast först. Bara SE/SCA. */
    val uhd: List<Vod> by lazy {
        val re = Regex("(?<![a-z0-9])(4k|uhd|2160p?)(?![a-z0-9])", RegexOption.IGNORE_CASE)
        val uhdCats = cats.filter { re.containsMatchIn(it.name) }.map { it.id }.toSet()
        items.filter { v -> (re.containsMatchIn(v.name) || v.cats.any { it in uhdCats }) && Library.topLang(Library.langOf(v.name, v.cats, catById)) }
            .sortedByDescending { it.added }.take(300)
    }
}
class SeriesLib(val cats: List<Category>, val items: List<Series>) {
    val byId = items.associateBy { it.id }
    val catById = cats.associateBy { it.id }
    private val rank = cats.withIndex().associate { it.value.id to it.index }
    val preferred: List<Series> = items.filter { Library.topLang(Library.langOf(it.name, it.cats, catById)) }.map { it to (it.cats.minOfOrNull { c -> rank[c] ?: 9999 } ?: 9999) }
        .sortedWith(compareBy<Pair<Series, Int>> { it.second }.thenByDescending { it.first.added }).take(600).map { it.first }
    val newest: List<Series> = items.sortedByDescending { it.added }.take(600)
}

/** Biblioteket för aktivt konto, i minnet. Laddas från diskcache – servern kontaktas högst en gång i veckan. */
object Library {
    var live by mutableStateOf<LiveLib?>(null); private set
    var vod by mutableStateOf<VodLib?>(null); private set
    var series by mutableStateOf<SeriesLib?>(null); private set
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false); private set
    private val mutex = Mutex()

    fun clear() { live = null; vod = null; series = null; error = null }

    /** quick = använd det som finns på TV:n även om det är äldre än en vecka (nytt hämtas sedan i bakgrunden). */
    suspend fun loadAll(force: Boolean = false, quick: Boolean = false) = mutex.withLock {
        val a = Store.account ?: return@withLock
        loading = true
        error = null
        try {
            // En lista i taget: kanalerna blir klara först och TV:n behöver inte hålla allt i minnet samtidigt.
            withContext(Dispatchers.Default) {
                loadLive(a, force, quick)
                loadVod(a, force, quick)
                loadSeries(a, force, quick)
                // Register som bara behövs senare byggs nu i bakgrunden, efter att startsidan visats.
                vod?.let { v -> v.byTitle; v.byTmdb; v.uhd; v.topRated }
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

    private suspend fun loadLive(a: Account, force: Boolean, quick: Boolean = false) {
        val cats = Xtream.categories(a, "live", force, quick)
        val streams = Xtream.live(a, force, quick)
        val chans = Dedupe.group(streams, Store.settings.mergeDupes)
        countCats(cats, chans.map { it.cats })
        live = LiveLib(sortCats(cats), chans.distinctBy { it.key })
        migrateLive(live!!)
    }

    private suspend fun loadVod(a: Account, force: Boolean, quick: Boolean) {
        val cats = Xtream.categories(a, "vod", force, quick)
        val items = Xtream.vod(a, force, quick)
        countCats(cats, items.map { it.cats })
        vod = VodLib(sortCats(cats), items)
    }

    private suspend fun loadSeries(a: Account, force: Boolean, quick: Boolean) {
        val cats = Xtream.categories(a, "series", force, quick)
        val items = Xtream.series(a, force, quick)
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

    private fun allowed(itemCats: List<String>, cats: List<Category>): Boolean = allowedIn(itemCats, hiddenIds(cats))

    /** Dolda kategorier (barnprofil/inställningar), null = inget är dolt. Räknas ut en gång per lista, inte per film. */
    private fun hiddenIds(cats: List<Category>): Set<String>? {
        if (!Store.viewer.kids && Store.settings.hiddenCats.isEmpty()) return null
        return cats.filter { catHidden(it) }.map { it.id }.toSet()
    }
    private fun allowedIn(itemCats: List<String>, hidden: Set<String>?): Boolean =
        hidden == null || itemCats.isEmpty() || itemCats.any { it !in hidden }

    /** Kanalen ligger i en svensk kategori (SWEDEN, Sverige, SE …) eller har ett svenskt prefix. */
    fun isSwedish(ch: Channel): Boolean {
        val l = live ?: return true
        val c = sweCache?.takeIf { it.first === l } ?: (l to l.cats.filter { it.swedish }.map { it.id }.toSet()).also { sweCache = it }
        return ch.cats.any { it in c.second } || Category("", ch.name).prefix == "SE"
    }
    @Volatile private var sweCache: Pair<LiveLib, Set<String>>? = null
    /** Har leverantören några svenska kategorier alls? Annars filtreras inget bort. */
    fun hasSwedish(): Boolean = live?.cats?.any { it.swedish } ?: false

    // ---------- Språkversioner: bara svenska/skandinaviska ----------
    private val UHD = Regex("(?<![a-z0-9])(4k|uhd|2160p?)(?![a-z0-9])", RegexOption.IGNORE_CASE)
    fun isUhd(v: Vod): Boolean = UHD.containsMatchIn(v.name) || v.cats.any { c -> vod?.catById?.get(c)?.let { UHD.containsMatchIn(it.name) } == true }

    /** Språkprefix från titeln ("SE - …", "[SCA] …") eller från kategorin ("SE | Filmer"). */
    internal fun langOf(name: String, cats: List<String>, byId: Map<String, Category>?): String {
        val fromName = Category("", name).prefix
        if (fromName.isNotBlank() && fromName !in QUALITY_PREFIX) return fromName
        val cs = cats.mapNotNull { byId?.get(it) }
        cs.firstNotNullOfOrNull { c -> c.prefix.takeIf { it.isNotBlank() && it !in QUALITY_PREFIX } }?.let { return it }
        // Kategorier som börjar med kvaliteten ("4K-SE", "UHD | SWEDEN", "VOD 4K SE"): leta upp språket längre in i namnet.
        cs.firstNotNullOfOrNull { c -> LANG_TOKEN.find(Dedupe.normSup(c.name))?.groupValues?.get(1)?.uppercase()?.let { Category.alias(it) } }?.let { return it }
        return fromName
    }
    private val QUALITY_PREFIX = setOf("UHD", "FHD", "HD", "SD", "VOD", "MOVIE", "MOVIES", "FILM", "FILMER", "HEVC", "HDR")
    private val LANG_TOKEN = Regex("(?<![A-Za-z])(SE|SWE|SWEDEN|SVERIGE|SVENSKA?|SCA|SCANDINAVIA|NORDIC|NORDEN|NO|NORGE|DK|DANMARK|FI|SUOMI)(?![A-Za-z])", RegexOption.IGNORE_CASE)
    fun vodLang(v: Vod) = langOf(v.name, v.cats, vod?.catById)
    fun seriesLang(s: Series) = langOf(s.name, s.cats, series?.catById)

    /** Språk som får synas i startsidans rader och topplistor: bara SE och SCA, aldrig något annat. */
    fun topLang(lang: String): Boolean = lang == "SE" || lang == "SCA"
    fun vodTop(v: Vod) = topLang(vodLang(v))
    fun seriesTop(s: Series) = topLang(seriesLang(s))

    /** 0 = SE, 1 = SCA/Norden, 2 = NO/DK/FI, 9 = annat (t.ex. PL) – som inte ska väljas. */
    fun nordicRank(lang: String): Int = when (lang) { "SE" -> 0; "SCA", "NORDIC" -> 1; "NO", "DK", "FI" -> 2; else -> 9 }

    /** Alla kategorier filmen går att spela från (inte dolda), SE först. Alltid minst en. */
    fun sourcesOf(v: Vod): List<Source> = vod?.let { it.sourcesOf(v, hiddenIds(it.cats)) } ?: listOf(sourceFor(v))

    /** Källan för en viss filmfil: kategorin man valde senast om filen ligger där, annars filens första kategori. */
    fun sourceFor(v: Vod): Source {
        val cats = v.cats.mapNotNull { vod?.catById?.get(it) }
        val c = cats.firstOrNull { it.id == lastVodCat } ?: cats.firstOrNull()
        return Source(v, c?.id, c?.let { catLabel(it) } ?: versionLabel(v), langOf(v.name, listOfNotNull(c?.id), vod?.catById))
    }

    fun versionLabel(v: Vod): String = vodLang(v).ifBlank { "Okänt språk" } + " · " + if (isUhd(v)) "4K" else "HD"

    /** Leverantörens namn på kategorin, t.ex. "SE-4K" eller "SE | Filmer". */
    internal fun catLabel(c: Category): String = Dedupe.normSup(c.name).trim().replace(Regex("\\s+"), " ").ifBlank { c.name }

    /** Kategorin man senast valde att spela en film från. */
    var lastVodCat: String?
        get() = Store.d.srcPref["vodcat"]
        set(id) { if (id != null && id != lastVodCat) Store.edit { Store.d.srcPref["vodcat"] = id } }

    fun vodAllowed(v: Vod): Boolean = vod?.let { allowed(v.cats, it.cats) } ?: true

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
        val h = hiddenIds(l.cats)
        return list.filter { allowedIn(it.cats, h) }.distinctBy { it.key }
    }

    fun vodIn(catId: String?): List<Vod> {
        val l = vod ?: return emptyList()
        val list = when (catId) {
            null, "all" -> l.items
            "fav" -> l.items.filter { it.id.toString() in Store.d.favVod }
            // Påbörjade filmer, senast först.
            "cont" -> Store.d.resume.entries.filter { it.key.startsWith("m") }.sortedByDescending { it.value.at }
                .mapNotNull { e -> e.key.drop(1).toIntOrNull()?.let { l.byId[it] } }
            "hist" -> Store.d.hist.filter { it.type == "vod" }.mapNotNull { h -> h.id.toIntOrNull()?.let { l.byId[it] } }
            "new" -> l.newest.take(300)
            else -> l.items.filter { catId in it.cats }
        }
        val h = hiddenIds(l.cats)
        return list.filter { allowedIn(it.cats, h) }
    }

    fun seriesIn(catId: String?): List<Series> {
        val l = series ?: return emptyList()
        val list = when (catId) {
            null, "all" -> l.items
            "fav" -> l.items.filter { it.id.toString() in Store.d.favSeries }
            // Serier man tittat på, senast först (avsnittet man var på hittas på seriesidan).
            "cont", "hist" -> Store.d.hist.filter { it.type == "series" }.mapNotNull { h -> h.id.toIntOrNull()?.let { l.byId[it] } }
            "new" -> l.newest.take(300)
            else -> l.items.filter { catId in it.cats }
        }
        val h = hiddenIds(l.cats)
        return list.filter { allowedIn(it.cats, h) }
    }

    /** Filmer/serier i de högst prioriterade kategorierna (SE före SCA osv.) – för startsidans rader. */
    fun preferredVod(limit: Int): List<Vod> {
        val l = vod ?: return emptyList()
        val h = hiddenIds(l.cats)
        return l.preferred.asSequence().filter { allowedIn(it.cats, h) }.take(limit).toList()
    }

    fun preferredSeries(limit: Int): List<Series> {
        val l = series ?: return emptyList()
        val h = hiddenIds(l.cats)
        return l.preferred.asSequence().filter { allowedIn(it.cats, h) }.take(limit).toList()
    }

    class SearchResult(val channels: List<Channel>, val vods: List<Vod>, val series: List<Series>)

    /** Sökorden: gemener, utan accenter, delade på mellanslag och skiljetecken. */
    fun searchWords(q: String): List<String> = searchNorm(q).split(SPLIT).filter { it.isNotBlank() }
    private val SPLIT = Regex("[\\s,.:;|/()\\[\\]-]+")

    /** Sant om alla sökord finns i söktexten. */
    fun matches(words: List<String>, text: String): Boolean = words.all { text.contains(it) }

    /**
     * Söker i hela biblioteket (alla länder). [active] kollas ofta så att en gammal sökning slutar
     * direkt när man skriver vidare – annars kan flera genomsökningar av hela listan köras samtidigt på TV:n.
     */
    fun search(q: String, active: () -> Boolean = { true }): SearchResult {
        val words = searchWords(q)
        if (words.isEmpty()) return SearchResult(emptyList(), emptyList(), emptyList())
        val l = live; val v = vod; val s = series
        fun <T> pick(items: List<T>?, max: Int, text: (T) -> String, ok: (T) -> Boolean): List<T> {
            if (items == null) return emptyList()
            val out = ArrayList<T>()
            for ((i, it) in items.withIndex()) {
                if ((i and 1023) == 0 && !active()) break
                if (matches(words, text(it)) && ok(it)) { out += it; if (out.size >= max) break }
            }
            return out
        }
        val hl = l?.let { hiddenIds(it.cats) }; val hv = v?.let { hiddenIds(it.cats) }; val hs = s?.let { hiddenIds(it.cats) }
        return SearchResult(
            pick(l?.channels, 60, { it.search }) { allowedIn(it.cats, hl) },
            pick(v?.items, 120, { it.search }) { allowedIn(it.cats, hv) },
            pick(s?.items, 120, { it.search }) { allowedIn(it.cats, hs) },
        )
    }

    /** Räknar ut söktexten för allt i förväg (i bakgrunden), så att första sökningen går snabbt på TV:n. */
    fun warmSearch() {
        live?.channels?.forEach { it.search }
        vod?.items?.forEach { it.search }
        series?.items?.forEach { it.search }
    }
}
