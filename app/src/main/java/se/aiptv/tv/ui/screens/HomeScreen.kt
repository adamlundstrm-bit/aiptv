package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
import se.aiptv.tv.data.HomeCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.launch
import se.aiptv.tv.ui.components.formatVotes
import se.aiptv.tv.ui.TopBarDown
import androidx.compose.runtime.DisposableEffect
import se.aiptv.tv.data.DiscoverItem
import androidx.compose.ui.text.font.FontWeight
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.Tag
import se.aiptv.tv.ui.Toast
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import se.aiptv.tv.data.VodLib
import se.aiptv.tv.data.Series
import se.aiptv.tv.data.Discover
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import se.aiptv.tv.data.Imdb
import se.aiptv.tv.data.Library
import se.aiptv.tv.data.Meta
import se.aiptv.tv.data.MetaRepo
import se.aiptv.tv.data.Sports
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.Vod
import se.aiptv.tv.player.Actions
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route
import se.aiptv.tv.ui.components.ImdbBadge
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.components.Placeholder
import se.aiptv.tv.ui.components.PosterCard
import se.aiptv.tv.ui.components.RowTitle
import se.aiptv.tv.ui.components.WideCard
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen() {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    // Innan hela biblioteket är inläst visas startsidan från förra gångens ögonblicksbild.
    val full = Library.vod != null
    val live = Library.live; val vod = Library.vod ?: HomeCache.vod; val series = Library.series ?: HomeCache.series
    val d = Store.d

    if (live == null && vod == null) {
        // Medan förra gångens startsida läses in (några hundradels sekunder) visas bara bakgrunden – ingen blinkande text.
        if (Library.error != null || HomeCache.done) Placeholder(Library.error ?: "Laddar ditt bibliotek…", Modifier.padding(top = 140.dp))
        return
    }

    // Toppkortet: roterar mellan det du håller på med och det som är populärt på streamingtjänsterna.
    val heroes = remember(vod, series, Discover.rows, Discover.trending, d.resume.size, Store.viewer.id) { buildHeroes(vod, series, d) }
    HomeCache.heroHint = heroes.firstOrNull()?.backdrop
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val newVodList = remember(vod, HomeCache.newVod, Store.viewer.id) { if (full) Library.preferredVod(30) else HomeCache.newVod }
    val newSeriesList = remember(series, HomeCache.newSeries, Store.viewer.id) { if (Library.series != null) Library.preferredSeries(30) else HomeCache.newSeries }
    val uhdList = remember(vod, HomeCache.uhd, Store.viewer.id) { if (full) vod?.uhd?.filter { v -> Library.vodAllowed(v) }?.take(30) ?: emptyList() else HomeCache.uhd }
    val imdbReady = Imdb.ready
    val imdbTop = remember(Discover.top, imdbReady) {
        Discover.top.mapNotNull { it.imdbId?.let { id -> Imdb.rating(id) }?.let { r -> it to r } }
            .filter { (_, r) -> r.second >= MIN_VOTES }
            .sortedByDescending { (_, r) -> r.first }
    }
    val playFr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { playFr.requestFocus() } catch (_: Exception) {} }
    LaunchedEffect(vod, series) { if (Discover.rows.isEmpty() && (vod != null || series != null)) Discover.load() }

    // Rulla bara när något hamnar utanför skärmen (TV:ns egen rullning flyttar annars sidan vid varje knapp).
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rowSpec = remember(density) { with(density) { RowAwareSpec(top = 150.dp.toPx(), bottom = 24.dp.toPx()) } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 40.dp)) {
        // Står man i toppkortet rullar sidan alltid hela vägen upp, så att hela kortet syns.
        item { HeroCarousel(heroes, playFr, onFocus = {
            // Kommer man in i toppkortet från en rad längre ner: lägg sidan överst (bara om den inte redan är det).
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) scope.launch { listState.animateScrollToItem(0) }
        }) }

        // Sport just nu: pågående sändningar på svenska sportkanaler – dina lag först.
        // Bara kanaler som ligger i leverantörens svenska kanallistor, aldrig något annat.
        val nowMs = System.currentTimeMillis()
        fun swe(b: se.aiptv.tv.data.Broadcast) = b.channel?.let { Library.isSwedish(it) } == true
        val followLive = Sports.visible().filter { it.liveNow && swe(it) }
        val guideLive = Sports.sportGuide.filter { it.liveNow && swe(it) }
        val sportNow = (followLive + guideLive).distinctBy { (it.channel?.key ?: it.channelName) + it.title }.take(20)
        val sportLater = if (sportNow.isEmpty()) Sports.sportGuide.filter { it.start in nowMs..(nowMs + 8 * 3_600_000L) && swe(it) }
            .distinctBy { (it.channel?.key ?: "") + it.title }.take(20) else emptyList()
        if (sportNow.isNotEmpty() || sportLater.isNotEmpty()) item {
            RowTitle(if (sportNow.isNotEmpty()) "Sport just nu" else "Sport senare idag")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(sportNow.ifEmpty { sportLater }) { b -> SportNowCard(b) }
            }
            Spacer(Modifier.height(18.dp))
        }

        // Fortsätt titta
        val resumes = d.resume.entries.sortedByDescending { it.value.at }.take(20)
        if (resumes.isNotEmpty()) item {
            RowTitle("Fortsätt titta")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(resumes, key = { it.key }) { (k, r) ->
                    WideCard(MetaRepo.cleanTitle(r.title).ifBlank { r.title }, r.image.ifBlank { null }, onClick = {
                        val (type, id) = r.ref.split(":").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
                        when {
                            k.startsWith("m") -> vod?.byId?.get(k.drop(1).toIntOrNull() ?: -1)?.let { Nav.push(Route.MovieDetail(it)) }
                            type == "series" -> series?.byId?.get(id.toIntOrNull() ?: -1)?.let { Nav.push(Route.SeriesDetail(it)) }
                        }
                    }, subtitle = remainText(r.d - r.t), progress = (r.t / r.d).toFloat())
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // Dina lag och serier: sändningar som hittats i programguiden.
        val upcoming = Sports.visible().filter { it.end > System.currentTimeMillis() }.take(15)
        if (upcoming.isNotEmpty()) item {
            RowTitle("Dina lag och serier")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(upcoming) { b ->
                    WideCard(b.title, b.channel?.logo, onClick = { if (b.channel != null && b.liveNow) Actions.playChannel(b.channel) else Nav.tab = se.aiptv.tv.ui.Tab.Sport },
                        subtitle = whenText(b.start) + " · " + b.channelName, badge = if (b.liveNow) "LIVE" else null, imageFit = ContentScale.Fit,
                        fallback = Brush.linearGradient(listOf(Color(0xFF5A1018), Color(0xFF1B1D2A))))
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // Kanaler: favoriter och senast sedda.
        val favCh = live?.channels?.filter { it.key in d.favLive }.orEmpty()
        val recentCh = d.hist.filter { it.type == "live" }.mapNotNull { live?.byKey?.get(it.id) }.distinctBy { it.key }.take(15)
        listOf("Favoritkanaler" to favCh, "Senast sedda kanaler" to recentCh).forEach { (title, list) ->
            if (list.isNotEmpty()) item {
                RowTitle(title)
                se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                    items(list, key = { it.key }) { ch ->
                        WideCard(ch.name, ch.logo, onClick = { Actions.playChannel(ch) }, width = 180.dp, imageFit = ContentScale.Fit,
                            onLongClick = { Nav.push(Route.Sources(ch)) })
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }

        val newVod = newVodList
        if (newVod.isNotEmpty()) item {
            RowTitle("Nya filmer")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(newVod, key = { it.id }) { v ->
                    PosterCard(v.name, v.logo, { Nav.push(Route.MovieDetail(v)) }, subtitle = v.year, watched = "m${v.id}" in d.watched,
                        progress = d.resume["m${v.id}"]?.let { (it.t / it.d).toFloat() })
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // Populärt på streamingtjänsterna – bara det som finns i ditt bibliotek.
        Discover.rows.forEach { (p, list) ->
            item {
                Row(Modifier.padding(start = Ui.edge, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, Modifier.clip(RoundedCornerShape(6.dp)).background(Color(p.color)).padding(horizontal = 8.dp, vertical = 3.dp),
                        color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    Text("  Populärt just nu", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 18.sp))
                }
                se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                    items(list.withIndex().toList(), key = { it.value.tmdbId.toString() + "/" + it.index }) { (i, x) ->
                        PosterCard(x.title, x.poster ?: x.vod?.logo ?: x.series?.cover, {
                            x.vod?.let { v -> Nav.push(Route.MovieDetail(v)) } ?: x.series?.let { sr -> Nav.push(Route.SeriesDetail(sr)) }
                        }, subtitle = (if (x.series != null) "Serie" else "Film") + if (x.year.isNotBlank()) " · " + x.year else "",
                            badge = "${i + 1}", badgeColor = Color(p.color))
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }

        // Nyheter i 4K
        if (uhdList.isNotEmpty()) item {
            RowTitle("Nyheter i 4K")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(uhdList, key = { it.id }) { v ->
                    PosterCard(MetaRepo.cleanTitle(v.name).ifBlank { v.name }, v.logo, { Nav.push(Route.MovieDetail(v)) }, subtitle = v.year, badge = "4K",
                        progress = d.resume["m${v.id}"]?.let { (it.t / it.d).toFloat() })
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // IMDb topplista genom tiderna – bara filmer du har. Endast titlar med minst 10 000 IMDb-röster
        // tas med, så att filmer med ett fåtal omdömen aldrig hamnar här. Saknas IMDb-betyget visas inte titeln.
        if (imdbTop.size >= 3) item {
            Row(Modifier.padding(start = Ui.edge, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("IMDb", Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFFF5C518)).padding(horizontal = 7.dp, vertical = 2.dp),
                    color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                Text("  Topplistan genom tiderna", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 18.sp))
            }
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(imdbTop.withIndex().toList(), key = { "t" + it.value.first.tmdbId }) { (i, p) ->
                    val (x, r) = p
                    PosterCard(x.title, x.poster ?: x.vod?.logo, { x.vod?.let { v -> Nav.push(Route.MovieDetail(v)) } },
                        subtitle = listOfNotNull(x.year.ifBlank { null }, "IMDb " + String.format("%.1f", r.first).replace('.', ',') + " · " + formatVotes(r.second)).joinToString(" · "),
                        badge = "${i + 1}", badgeColor = Color(0xFFF5C518))
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        val newSeries = newSeriesList
        if (newSeries.isNotEmpty()) item {
            RowTitle("Nya serier")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(Ui.gap)) {
                items(newSeries, key = { it.id }) { s -> PosterCard(s.name, s.cover, { Nav.push(Route.SeriesDetail(s)) }, subtitle = s.year) }
            }
        }
    }
    }
}

fun remainText(sec: Double): String {
    val m = (sec / 60).toInt()
    return if (m >= 60) "${m / 60} h ${m % 60} min kvar" else "$m min kvar"
}

/** "Nu", "Ikväll 19:00", "Imorgon 15:15", "Lör 19 dec 15:15". */
fun whenText(t: Long): String {
    val now = System.currentTimeMillis()
    if (t <= now) return "Nu"
    fun midnight(ms: Long) = Calendar.getInstance().apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val hm = SimpleDateFormat("HH:mm", Locale("sv", "SE")).format(t)
    val dayDiff = Math.round((midnight(t) - midnight(now)) / 86_400_000.0).toInt()
    return when (dayDiff) {
        0 -> "Idag $hm"
        1 -> "Imorgon $hm"
        else -> SimpleDateFormat("EEE d MMM", Locale("sv", "SE")).format(t).replaceFirstChar { it.uppercase() } + " " + hm
    }
}


// ---------------------------------------------------------------------------------------------
// Toppkortet (roterar) och sportkort.
// ---------------------------------------------------------------------------------------------
class HeroItem(val title: String, val year: String, val overview: String, val backdrop: String?, val label: String,
               val vod: Vod?, val series: Series?, val tmdbId: String?, val resumed: Boolean = false)

/** Först det du håller på med (filmer och serier), sedan det som trendar just nu och finns i ditt bibliotek. */
private fun buildHeroes(vod: VodLib?, ser: se.aiptv.tv.data.SeriesLib?, d: se.aiptv.tv.data.ViewerData): List<HeroItem> {
    val out = ArrayList<HeroItem>()
    for ((k, r) in d.resume.entries.sortedByDescending { it.value.at }) {
        if (out.size >= 3) break
        if (k.startsWith("m")) vod?.byId?.get(k.drop(1).toIntOrNull() ?: -1)?.let { v ->
            // Bilden som sparades när filmen spelades (bakgrundsbilden) visas direkt, utan att vänta på filmfakta.
            val bg = r.image.takeIf { it.isNotBlank() && it != v.logo }
            if (out.none { it.vod?.id == v.id }) out += HeroItem(MetaRepo.cleanTitle(v.name), v.year, "", bg, "FORTSÄTT TITTA", v, null, v.tmdb, resumed = true)
        } else if (r.ref.startsWith("series:")) ser?.byId?.get(r.ref.substringAfter(':').toIntOrNull() ?: -1)?.let { sr ->
            if (out.none { it.series?.id == sr.id }) out += HeroItem(MetaRepo.cleanTitle(sr.name), sr.year, "", null, "FORTSÄTT TITTA", null, sr, sr.tmdb, resumed = true)
        }
    }
    val trend = Discover.trending.ifEmpty { Discover.rows.flatMap { it.second }.sortedByDescending { it.popularity } }
    for (t in trend) {
        if (out.size >= 10) break
        if (t.backdrop.isNullOrBlank()) continue
        if (out.any { (it.vod != null && it.vod.id == t.vod?.id) || (it.series != null && it.series.id == t.series?.id) }) continue
        out += HeroItem(t.title, t.year, t.overview, t.backdrop, if (Discover.trending.isNotEmpty()) "TRENDAR JUST NU" else "POPULÄRT PÅ ${t.provider.name.uppercase()}",
            t.vod, t.series, t.tmdbId.toString())
    }
    if (out.size < 3) Library.preferredVod(40).filter { !it.logo.isNullOrBlank() }.sortedByDescending { it.rating }.take(5 - out.size).forEach { v ->
        out += HeroItem(MetaRepo.cleanTitle(v.name), v.year, "", null, "FILM", v, null, v.tmdb)
    }
    return out
}

/**
 * Toppkortets bild. Går den inte att hämta provas en mindre storlek från TMDB och sist affischen,
 * så att toppkortet aldrig blir helt svart. Felet skrivs i loggen.
 */
@Composable
private fun HeroImage(url: String, fallback: String?) {
    var attempt by remember(url) { mutableIntStateOf(0) }
    val tries = remember(url, fallback) {
        listOfNotNull(url, url.replace("/t/p/w1280/", "/t/p/w780/").takeIf { it != url }, fallback?.takeIf { it.isNotBlank() && it != url })
    }
    val u = tries.getOrNull(attempt) ?: return
    AsyncImage(u, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        onError = { e -> se.aiptv.tv.data.Log.i("Toppbilden gick inte att visa: $u ($e)"); attempt++ })
}

@Composable
private fun HeroCarousel(items: List<HeroItem>, playFr: FocusRequester, onFocus: () -> Unit) {
    val ctx = LocalContext.current
    var idx by remember(items.size) { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    // Byter titel var tionde sekund – men inte medan man står på knapparna.
    var manualAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(items.size, paused, manualAt) {
        if (items.size < 2 || paused) return@LaunchedEffect
        while (true) { delay(10_000); se.aiptv.tv.ui.AppVisible.await(); idx = (idx + 1) % items.size }
    }
    fun go(delta: Int) { if (items.isNotEmpty()) { idx = ((idx + delta) % items.size + items.size) % items.size; manualAt = System.currentTimeMillis() } }
    val h = items.getOrNull(idx)
    var meta by remember(h) { mutableStateOf<Meta?>(null) }
    // Källväljaren håller kvar titel och bild även om toppkortet hinner rotera vidare under tiden.
    var pick by remember { mutableStateOf<Triple<Vod, String, String?>?>(null) }
    val sources = rememberSources(h?.vod)
    pick?.let { (v, title, bg) ->
        SourcePicker(v, title, false, onPick = { x -> pick = null; Actions.playMovie(x, x.ext, false, bg) }, onDismiss = { pick = null })
    }
    // Affischen används bara som reserv: vänta kort på den riktiga bakgrundsbilden (oftast sparad på TV:n)
    // så att toppkortet inte först visar en uppförstorad affisch och sedan byter bild.
    var metaTried by remember(h) { mutableStateOf(false) }
    LaunchedEffect(h) {
        launch { delay(700); metaTried = true }
        h?.let { meta = MetaRepo.get(if (it.series != null) "tv" else "movie", it.title, it.year, it.tmdbId) }
        metaTried = true
    }
    val phone = Ui.phone
    // Mobil: svep i sidled byter titel i toppkortet.
    Box(Modifier.fillMaxWidth().height(if (phone) 440.dp else 460.dp).then(if (phone && items.size > 1) Modifier.pointerInput(items.size) {
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onHorizontalDrag = { _, d -> dx += d }, onDragEnd = { if (kotlin.math.abs(dx) > 80f) go(if (dx < 0) 1 else -1) })
    } else Modifier)) {
        val heroBg = h?.backdrop ?: meta?.backdrop ?: if (metaTried) h?.vod?.logo ?: h?.series?.cover else null
        Crossfade(targetState = heroBg, animationSpec = tween(700), label = "hero") { bg ->
            if (bg != null) HeroImage(bg, h?.vod?.logo ?: h?.series?.cover) else Box(Modifier.fillMaxSize())
        }
        // Toningarna var satta i bildpunkter för TV:n (2 bildpunkter per dp). På datorn (ofta 1 per dp) hamnade den nedre
        // toningens start under kortets nederkant, och då täcktes hela bilden. Datorn räknar därför i dp.
        val dens = androidx.compose.ui.platform.LocalDensity.current.density
        val px = if (Ui.desktop) dens / 2f else 1f
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF207080B), Color(0xB307080B), Color.Transparent), endX = 1300f * px)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Bg), startY = 520f * px)))
        if (h == null) { Placeholder("Laddar…", Modifier.align(Alignment.Center)); return@Box }
        Column(Modifier.align(Alignment.BottomStart).padding(start = Ui.edge, end = if (phone) Ui.edge else 0.dp, bottom = if (phone) 30.dp else 24.dp).widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(listOfNotNull(h.label, meta?.genres?.split(", ")?.firstOrNull()?.uppercase(), h.year.ifBlank { null }).joinToString(" · "),
                color = C.Accent, fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Text(meta?.title?.ifBlank { null } ?: h.title, style = MaterialTheme.typography.displayLarge.copy(fontSize = if (phone) 28.sp else 40.sp), maxLines = if (phone) 2 else 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Imdb.rating(meta?.imdbId)?.let { (r, v) -> ImdbBadge(r, v) }
                meta?.runtime?.takeIf { it.isNotBlank() }?.let { Text(it, color = C.Muted, fontSize = 13.sp) }
            }
            (meta?.overview?.ifBlank { null } ?: h.overview.ifBlank { null })?.let {
                Text(it, style = if (phone) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = C.Text.copy(alpha = 0.85f), maxLines = if (phone) 2 else 3, overflow = TextOverflow.Ellipsis)
            }
            // "Ner" från menyraden går till toppkortets knapp (bara när knappen finns på skärmen).
            DisposableEffect(playFr) { TopBarDown.target = playFr; onDispose { if (TopBarDown.target === playFr) TopBarDown.target = null } }
            Row(Modifier.onFocusChanged { paused = it.hasFocus; if (it.hasFocus) onFocus() }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val v = h.vod
                if (v != null) {
                    val r = Store.d.resume["m${v.id}"]
                    // Finns filmen i flera kategorier (SE-4K, SE …) får man välja; fortsätter man en film spelas samma fil som förra gången.
                    PillButton(if (r != null) "Fortsätt" else "Spela", {
                        val only = if (r != null) v else sources?.singleOrNull()?.vod
                        if (only != null) Actions.playMovie(only, only.ext, false, meta?.backdrop ?: h.backdrop)
                        else pick = Triple(v, meta?.title?.ifBlank { null } ?: h.title, meta?.backdrop ?: h.backdrop)
                    }, primary = true, focusRequester = playFr,
                        leading = { Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF0A0B0F)) })
                    PillButton("Mer info", { Nav.push(Route.MovieDetail(v)) })
                } else h.series?.let { sr ->
                    PillButton(if (h.resumed) "Fortsätt" else "Visa serien", { Nav.push(Route.SeriesDetail(sr)) }, primary = true, focusRequester = playFr,
                        leading = { Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF0A0B0F)) })
                }
                if (!phone) meta?.trailer?.let { key ->
                    PillButton("Trailer", {
                        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=$key"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        try { ctx.startActivity(i) } catch (_: Exception) { Toast.show("Ingen app för YouTube hittades på TV:n") }
                    })
                }
            }
        }
        // Bläddra själv med ‹ och ›, plus prickar som visar var man är.
        // Mobil: bara prickarna, centrerat under knapparna (man sveper i stället för att trycka ‹ ›).
        if (items.size > 1 && phone) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.indices.forEach { i ->
                Box(Modifier.size(if (i == idx) 16.dp else 6.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(if (i == idx) C.Text else Color(0x55FFFFFF)))
            }
        }
        if (items.size > 1 && !phone) Row(Modifier.align(Alignment.BottomEnd).padding(end = Ui.edge, bottom = 22.dp)
            .onFocusChanged { if (it.hasFocus) { paused = true; onFocus() } else paused = false },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("‹", { go(-1) })
            items.indices.forEach { i ->
                Box(Modifier.size(if (i == idx) 22.dp else 8.dp, 8.dp).clip(RoundedCornerShape(4.dp)).background(if (i == idx) C.Text else Color(0x55FFFFFF)))
            }
            PillButton("›", { go(1) })
        }
    }
}

/** Sportkort: kanalens logga, LIVE-märke, programmets titel och (för lag du följer) lagets logga. */
@Composable
private fun SportNowCard(b: se.aiptv.tv.data.Broadcast) {
    val follow = Store.d.follows.firstOrNull { it.id == b.followId }
    Focusable(onClick = { if (b.channel != null && b.liveNow) Actions.playChannel(b.channel) else if (b.channel != null) Toast.show("Börjar ${whenText(b.start)} på ${b.channel.name}") },
        modifier = if (Ui.phone) Modifier.width(220.dp).height(124.dp) else Modifier.width(260.dp).height(146.dp), shape = RoundedCornerShape(14.dp)) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(
            if (b.liveNow) listOf(Color(0xFF5A1018), Color(0xFF1B1D2A)) else listOf(Color(0xFF1E2B45), Color(0xFF151A24)))))
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val logo = b.channel?.logo
                if (!logo.isNullOrBlank()) Box(Modifier.size(54.dp, 32.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x22FFFFFF)).padding(4.dp)) {
                    AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.weight(1f))
                if (follow != null && follow.logo.isNotBlank()) AsyncImage(follow.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(32.dp))
                if (b.liveNow) Tag("LIVE", C.Live)
            }
            Column {
                Text(b.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (b.liveNow) "${hm(b.start)}–${hm(b.end)}" else whenText(b.start)) + " · " + (b.channel?.name ?: b.channelName),
                    fontSize = 12.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Minsta antal IMDb-röster för att en film ska räknas till topplistan. */
private const val MIN_VOTES = 10_000

/**
 * Rullning på startsidan: det markerade hålls inom ett fönster som börjar en bit under menyraden,
 * så att radens rubrik och hela affischen alltid syns. Redan inom fönstret: ingen rullning (inget hopp).
 */
@OptIn(ExperimentalFoundationApi::class)
private class RowAwareSpec(private val top: Float, private val bottom: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        val maxEnd = containerSize - bottom
        return when {
            offset >= top && end <= maxEnd -> 0f                    // syns redan bra: rulla inte
            size > maxEnd - top -> offset - top                     // högre än fönstret: visa överkanten
            offset < top -> offset - top                            // för högt upp: rulla så att rubriken syns
            else -> end - maxEnd                                    // för långt ner: rulla upp lagom
        }
    }
}
