package se.aiptv.tv.player

import se.aiptv.tv.data.Channel
import se.aiptv.tv.data.Dedupe
import se.aiptv.tv.data.EpgItem
import se.aiptv.tv.data.HistItem
import se.aiptv.tv.data.Resume
import se.aiptv.tv.data.Series
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.Vod
import se.aiptv.tv.data.WatchNext
import se.aiptv.tv.data.Xtream

/** Ett avsnitt i en serie, i ordning över alla säsonger. */
class Episode(val id: String, val season: String, val num: Int, val title: String, val ext: String, val plot: String, val image: String?, val duration: String)

/** Det som händer när man trycker "spela", favoritmarkerar m.m. */
/** Kanallistan man valde kanalen från – kanal upp/ner och kanalmenyn i spelaren följer den. */
object Zap {
    var list: List<se.aiptv.tv.data.Channel> = emptyList()
    var title: String = "Kanaler"
    fun listFor(cur: se.aiptv.tv.data.Channel?): List<se.aiptv.tv.data.Channel> {
        if (cur != null && list.any { it.key == cur.key }) return list
        // Startad från startsidan, sport eller sök: använd en kategori som kanalen ligger i (svensk först).
        val lib = se.aiptv.tv.data.Library.live ?: return list
        val cat = cur?.let { c -> lib.cats.filter { it.id in c.cats }.let { cs -> cs.firstOrNull { it.swedish } ?: cs.firstOrNull() } }
        return (if (cat != null) se.aiptv.tv.data.Library.channelsIn(cat.id) else se.aiptv.tv.data.Library.channelsIn("all"))
            .also { list = it; title = cat?.name ?: "Alla kanaler" }
    }
}

object Actions {
    /** Navigering: sätts av MainActivity så att spelaren öppnas i helskärm. */
    var openPlayer: (() -> Unit)? = null
    var prevChannel: Channel? = null
        private set

    fun playChannel(ch: Channel, forceVariant: String? = null, open: Boolean = true) {
        val a = Store.account ?: return
        val cur = Player.req?.channel
        if (cur != null && cur.key != ch.key) prevChannel = cur
        val order = Dedupe.ordered(ch, forceVariant)
        Player.play(PlayRequest(
            kind = "live", title = ch.name, urls = order.map { Xtream.liveUrl(a, it.id) }, streamIds = order.map { it.id },
            subKey = "l" + ch.key, channel = ch, image = ch.logo, favKey = ch.key, favType = "live",
        ))
        addHist("live", ch.key)
        if (open) openPlayer?.invoke()
    }

    /** Catch-up: spela ett program från början (kräver arkiv hos leverantören). */
    fun playFromStart(ch: Channel, item: EpgItem) {
        val a = Store.account ?: return
        val v = ch.variants.firstOrNull { it.archive } ?: return
        val dur = ((item.end - item.start) / 60_000L).toInt().coerceAtLeast(1) + 5
        Player.play(PlayRequest(
            kind = "live", title = ch.name, sub = item.title, urls = listOf(Xtream.timeshiftUrl(a, v.id, item.start, dur)),
            streamIds = listOf(v.id), subKey = "l" + ch.key, channel = ch, image = ch.logo, timeshift = true, favKey = ch.key, favType = "live",
        ))
        openPlayer?.invoke()
    }

    fun playMovie(v: Vod, ext: String, fromStart: Boolean, image: String? = null) {
        val a = Store.account ?: return
        val r = Store.d.resume["m${v.id}"]
        Player.play(PlayRequest(
            kind = "movie", title = v.name, urls = listOf(Xtream.movieUrl(a, v.id, ext)), startAt = if (fromStart) 0.0 else r?.t ?: 0.0,
            rkey = "m${v.id}", subKey = "m${v.id}", image = image ?: v.logo, favKey = v.id.toString(), favType = "vod",
        ))
        addHist("vod", v.id.toString())
        openPlayer?.invoke()
    }

    fun playEpisode(s: Series, eps: List<Episode>, idx: Int, image: String? = null, tmdbId: String? = null) {
        val a = Store.account ?: return
        val e = eps[idx]
        val n = eps.getOrNull(idx + 1)
        val r = Store.d.resume["e${e.id}"]
        Player.play(PlayRequest(
            kind = "series", title = s.name, sub = "S${e.season}E${e.num}" + if (e.title.isNotBlank()) " · ${e.title}" else "",
            urls = listOf(Xtream.episodeUrl(a, e.id, e.ext)), startAt = r?.t ?: 0.0, rkey = "e${e.id}", subKey = "s${s.id}",
            image = e.image ?: image ?: s.cover, favKey = s.id.toString(), favType = "series",
            next = if (n != null) ({ playEpisode(s, eps, idx + 1, image, tmdbId) }) else null,
            tmdbId = tmdbId ?: s.tmdb, season = e.season.toIntOrNull() ?: 0, episode = e.num,
            nextLabel = n?.let { "S${it.season}E${it.num}" + if (it.title.isNotBlank()) " · ${it.title}" else "" } ?: "",
        ))
        addHist("series", s.id.toString())
        openPlayer?.invoke()
    }

    fun addHist(type: String, id: String) = Store.edit {
        val d = Store.d
        d.hist = (listOf(HistItem(type, id, System.currentTimeMillis())) + d.hist.filter { !(it.type == type && it.id == id) }).take(300).toMutableList()
    }

    fun isFav(type: String, id: String): Boolean = when (type) {
        "live" -> id in Store.d.favLive; "vod" -> id in Store.d.favVod; else -> id in Store.d.favSeries
    }

    fun toggleFav(type: String, id: String): Boolean {
        var on = false
        Store.edit {
            val set = when (type) { "live" -> Store.d.favLive; "vod" -> Store.d.favVod; else -> Store.d.favSeries }
            on = if (id in set) { set.remove(id); false } else { set.add(id); true }
        }
        return on
    }

    /** Kopplas till spelaren vid start: sparar position och visar i Google TV:s "Fortsätt titta". */
    fun install(ctx: android.content.Context) {
        Player.onProgress = { r, t, d ->
            Store.edit {
                val dd = Store.d
                if (t / d > 0.94) { dd.resume.remove(r.rkey); dd.watched.add(r.rkey) }
                else if (t > 20) dd.resume[r.rkey] = Resume(t, d, System.currentTimeMillis(), r.title + if (r.sub.isNotBlank()) " · ${r.sub}" else "", r.image ?: "", r.favType + ":" + r.favKey)
            }
            WatchNext.update(ctx, r, t, d)
        }
        Player.onEnded = { r -> if (r.rkey.isNotEmpty()) Store.edit { Store.d.resume.remove(r.rkey); Store.d.watched.add(r.rkey) }; WatchNext.remove(ctx, r.rkey) }
    }
}
