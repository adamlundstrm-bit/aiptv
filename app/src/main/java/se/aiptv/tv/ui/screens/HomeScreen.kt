package se.aiptv.tv.ui.screens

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

@Composable
fun HomeScreen() {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val live = Library.live; val vod = Library.vod; val series = Library.series
    val d = Store.d

    if (live == null && vod == null) {
        Placeholder(Library.error ?: "Laddar ditt bibliotek…", Modifier.padding(top = 140.dp))
        return
    }

    // Utvald titel: senast påbörjade film, annars en ny film i en prioriterad kategori.
    val featured: Vod? = remember(vod, d.resume.size) {
        val resumed = d.resume.entries.filter { it.key.startsWith("m") }.maxByOrNull { it.value.at }?.key?.drop(1)?.toIntOrNull()
        resumed?.let { vod?.byId?.get(it) } ?: Library.preferredVod(40).filter { !it.logo.isNullOrBlank() }.maxByOrNull { it.rating }
    }
    var meta by remember(featured) { mutableStateOf<Meta?>(null) }
    LaunchedEffect(featured) { featured?.let { meta = MetaRepo.get("movie", it.name, it.year, it.tmdb) } }
    val topRated = remember(vod, Store.viewer.id) { vod?.topRated?.filter { v -> Library.vodAllowed(v) }?.take(30) ?: emptyList() }
    val newVodList = remember(vod, Store.viewer.id) { Library.preferredVod(30) }
    val newSeriesList = remember(series, Store.viewer.id) { Library.preferredSeries(30) }
    val playFr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { playFr.requestFocus() } catch (_: Exception) {} }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(400.dp)) {
                val bg = meta?.backdrop ?: featured?.logo
                if (bg != null) AsyncImage(bg, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF207080B), Color(0xB307080B), Color.Transparent), endX = 1300f)))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Bg), startY = 450f)))
                if (featured != null) Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 24.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(listOfNotNull("FILM", meta?.genres?.split(", ")?.firstOrNull()?.uppercase(), featured.year.ifBlank { null }).joinToString(" · "),
                        color = C.Muted, fontSize = 12.sp, letterSpacing = 2.sp)
                    Text(meta?.title?.ifBlank { null } ?: MetaRepo.cleanTitle(featured.name), style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Imdb.rating(meta?.imdbId)?.let { (r, v) -> ImdbBadge(r, v) }
                        meta?.runtime?.takeIf { it.isNotBlank() }?.let { Text(it, color = C.Muted, fontSize = 13.sp) }
                    }
                    meta?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = C.Text.copy(alpha = 0.85f), maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val r = d.resume["m${featured.id}"]
                        PillButton(if (r != null) "Fortsätt" else "Spela", { Actions.playMovie(featured, featured.ext, false, meta?.backdrop) }, primary = true, focusRequester = playFr,
                            leading = { Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF0A0B0F)) })
                        PillButton("Mer info", { Nav.push(Route.MovieDetail(featured)) })
                    }
                }
            }
        }

        // Fortsätt titta
        val resumes = d.resume.entries.sortedByDescending { it.value.at }.take(20)
        if (resumes.isNotEmpty()) item {
            RowTitle("Fortsätt titta")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                items(resumes, key = { it.key }) { (k, r) ->
                    WideCard(r.title, r.image.ifBlank { null }, onClick = {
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
        val upcoming = Sports.broadcasts.filter { it.end > System.currentTimeMillis() }.take(15)
        if (upcoming.isNotEmpty()) item {
            RowTitle("Dina lag och serier")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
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
                LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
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
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                items(newVod, key = { it.id }) { v ->
                    PosterCard(v.name, v.logo, { Nav.push(Route.MovieDetail(v)) }, subtitle = v.year, watched = "m${v.id}" in d.watched,
                        progress = d.resume["m${v.id}"]?.let { (it.t / it.d).toFloat() })
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        if (topRated.isNotEmpty()) item {
            RowTitle("Högst betyg")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                items(topRated, key = { it.id }) { v ->
                    PosterCard(v.name, v.logo, { Nav.push(Route.MovieDetail(v)) }, subtitle = "★ " + String.format("%.1f", v.rating).replace('.', ','))
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        val newSeries = newSeriesList
        if (newSeries.isNotEmpty()) item {
            RowTitle("Nya serier")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                items(newSeries, key = { it.id }) { s -> PosterCard(s.name, s.cover, { Nav.push(Route.SeriesDetail(s)) }, subtitle = s.year) }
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
