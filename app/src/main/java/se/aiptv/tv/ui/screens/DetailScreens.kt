package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
import se.aiptv.tv.data.Library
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import se.aiptv.tv.ui.components.ButtonRow
import se.aiptv.tv.ui.components.PhoneBack
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.json.JSONObject
import se.aiptv.tv.data.CastMember
import se.aiptv.tv.data.Imdb
import se.aiptv.tv.data.Meta
import se.aiptv.tv.data.MetaRepo
import se.aiptv.tv.data.Series
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.Vod
import se.aiptv.tv.data.Xtream
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Episode
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Toast
import se.aiptv.tv.ui.components.Avatar
import se.aiptv.tv.ui.components.Chip
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.ImdbBadge
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.components.ProgressBar
import se.aiptv.tv.ui.components.RowTitle
import se.aiptv.tv.ui.components.initials

@Composable
private fun Backdrop(image: String?) {
    Box(Modifier.fillMaxSize()) {
        if (image != null) AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF707080B), Color(0xCC07080B), Color(0x5907080B)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.Bg), startY = 300f)))
    }
}

@Composable
private fun MetaLine(meta: Meta?, year: String, extra: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Imdb.rating(meta?.imdbId)?.let { (r, v) -> ImdbBadge(r, v) }
        val parts = listOf(meta?.year?.ifBlank { null } ?: year, meta?.runtime ?: "", meta?.genres ?: "", extra).filter { it.isNotBlank() }
        Text(parts.joinToString("  ·  "), color = C.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CastRow(cast: List<CastMember>) {
    if (cast.isEmpty()) return
    RowTitle("Skådespelare", Modifier.padding(top = 4.dp))
    se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        items(cast) { c ->
            Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Focusable(onClick = {}, shape = RoundedCornerShape(50), scale = 1.08f) { Avatar(initials(c.name), c.photo, 84.dp) }
                Spacer(Modifier.height(6.dp))
                Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center)
                Text(c.role, fontSize = 11.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
fun MovieDetailScreen(v: Vod) {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    var meta by remember(v.id) { mutableStateOf<Meta?>(null) }
    var info by remember(v.id) { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(v.id) {
        Store.account?.let { a -> info = try { Xtream.vodInfo(a, v.id) } catch (_: Exception) { JSONObject() } }
        val tmdb = v.tmdb ?: info?.optJSONObject("info")?.let { i -> (i.optString("tmdb_id").ifBlank { i.optString("tmdb") }).takeIf { it.isNotBlank() && it != "0" } }
        meta = MetaRepo.get("movie", v.name, v.year, tmdb)
    }
    val i = info?.optJSONObject("info")
    val ext = info?.optJSONObject("movie_data")?.optString("container_extension")?.ifBlank { null } ?: v.ext
    val r = Store.d.resume["m${v.id}"]
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }
    val fav = Actions.isFav("vod", v.id.toString())
    // Versioner av filmen (SE-4K, SE, SCA …). Finns fler än en får man välja källa när man trycker Spela.
    val versions = remember(v.id, Library.vod) { Library.versionsOf(v) }
    val resumed = (versions + v).firstOrNull { Store.d.resume["m${it.id}"] != null }
    fun extOf(x: Vod) = if (x.id == v.id) ext else x.ext
    var pickFromStart by remember(v.id) { mutableStateOf<Boolean?>(null) }
    fun play(fromStart: Boolean) {
        if (versions.size > 1) pickFromStart = fromStart
        else versions.first().let { Actions.playMovie(it, extOf(it), fromStart, meta?.backdrop) }
    }
    val plot = meta?.overview?.ifBlank { null } ?: i?.optString("plot")?.ifBlank { null } ?: i?.optString("description") ?: ""

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Backdrop(meta?.backdrop ?: i?.optJSONArray("backdrop_path")?.optString(0)?.ifBlank { null } ?: v.logo)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (Ui.phone) 56.dp else 60.dp, bottom = 40.dp)) {
            item {
                Column(Modifier.padding(horizontal = Ui.edge).widthIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(meta?.title?.ifBlank { null } ?: MetaRepo.cleanTitle(v.name), style = MaterialTheme.typography.displayLarge.copy(fontSize = if (Ui.phone) 28.sp else 44.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    MetaLine(meta, v.year, if ("m${v.id}" in Store.d.watched) "✓ Sedd" else "")
                    if (plot.isNotBlank()) Text(plot, style = MaterialTheme.typography.bodyLarge, color = C.Text.copy(alpha = 0.88f), maxLines = 5, overflow = TextOverflow.Ellipsis)
                    val director = meta?.director?.ifBlank { null } ?: i?.optString("director")
                    if (!director.isNullOrBlank()) Text("Regi: $director", fontSize = 13.sp, color = C.Muted)
                    if (!MetaRepo.hasTmdb) Text("Tips: lägg in en gratis TMDB-nyckel under Inställningar för bilder, beskrivning och skådespelare.", fontSize = 12.sp, color = C.Faint)
                    Spacer(Modifier.height(4.dp))
                    if (versions.size > 1) Text("Finns i ${versions.size} källor: " + versions.joinToString("  ·  ") { Library.sourceLabel(it) },
                        fontSize = 13.sp, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ButtonRow {
                        if (resumed != null) {
                            val cr = Store.d.resume["m${resumed.id}"]!!
                            PillButton("Fortsätt från " + se.aiptv.tv.player.Player.fmt((cr.t * 1000).toLong()) + if (versions.size > 1) " · " + Library.sourceLabel(resumed) else "",
                                { Actions.playMovie(resumed, extOf(resumed), false, meta?.backdrop) }, primary = true, focusRequester = fr,
                                leading = { Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF0A0B0F)) })
                            PillButton("Från början", { play(true) })
                        } else PillButton(if (versions.size > 1) "Spela · välj källa" else "Spela", { play(true) }, primary = true, focusRequester = fr,
                            leading = { Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF0A0B0F)) })
                        PillButton(if (fav) "★ Favorit" else "☆ Favorit", { Toast.show(if (Actions.toggleFav("vod", v.id.toString())) "Tillagd i favoriter" else "Borttagen från favoriter") })
                        if (r != null || "m${v.id}" in Store.d.watched) PillButton("Markera osedd", { Store.edit { Store.d.resume.remove("m${v.id}"); Store.d.watched.remove("m${v.id}") } })
                    }
                }
                Spacer(Modifier.height(22.dp))
            }
            item { CastRow(meta?.cast.orEmpty()) }
        }
        PhoneBack(Modifier.align(Alignment.TopStart))
        pickFromStart?.let { fs ->
            SourcePicker(versions, meta?.title?.ifBlank { null } ?: MetaRepo.cleanTitle(v.name), fs,
                onPick = { x -> pickFromStart = null; Actions.playMovie(x, extOf(x), fs, meta?.backdrop) }, onDismiss = { pickFromStart = null })
        }
    }
}

/** Fönster där man väljer vilken källa (kategori) filmen ska spelas från, t.ex. SE-4K eller SE. */
@Composable
fun SourcePicker(versions: List<Vod>, title: String, fromStart: Boolean, onPick: (Vod) -> Unit, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(min = if (Ui.phone) 0.dp else 420.dp, max = 560.dp).padding(horizontal = if (Ui.phone) 12.dp else 0.dp).clip(RoundedCornerShape(20.dp)).background(C.Panel).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Välj källa", style = MaterialTheme.typography.headlineMedium)
            Text(title, color = C.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
                items(versions.withIndex().toList(), key = { it.value.id }) { (i, x) ->
                    val res = if (fromStart) null else Store.d.resume["m${x.id}"]
                    Focusable(onClick = { onPick(x) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1.03f, border = false,
                        bg = C.Glass, focusedBg = C.Text, focusRequester = if (i == 0) fr else null) { f ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val fg = if (f) Color(0xFF0A0B0F) else C.Text
                            Icon(Icons.Filled.PlayArrow, null, tint = fg)
                            Text(Library.sourceLabel(x), Modifier.weight(1f), color = fg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (res != null) Text("Fortsätt " + se.aiptv.tv.player.Player.fmt((res.t * 1000).toLong()), color = if (f) Color(0xFF0A0B0F) else C.Muted, fontSize = 13.sp)
                            if (Library.isUhd(x)) se.aiptv.tv.ui.components.Tag("4K", Color(0xFFF5A524), Color(0xFF1A1200))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(100); try { fr.requestFocus() } catch (_: Exception) {} }
}

// ---------------------------------------------------------------------------------------------
@Composable
fun SeriesDetailScreen(s: Series) {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    var meta by remember(s.id) { mutableStateOf<Meta?>(null) }
    var eps by remember(s.id) { mutableStateOf<List<Episode>?>(null) }
    var plotX by remember(s.id) { mutableStateOf("") }
    LaunchedEffect(s.id) {
        val a = Store.account ?: return@LaunchedEffect
        val j = try { Xtream.seriesInfo(a, s.id) } catch (_: Exception) { JSONObject() }
        val info = j.optJSONObject("info")
        plotX = info?.optString("plot") ?: ""
        val epObj = j.optJSONObject("episodes")
        val list = ArrayList<Episode>()
        if (epObj != null) {
            val seasons = epObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 999 }
            for (season in seasons) {
                val arr = epObj.optJSONArray(season) ?: continue
                val tmp = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { e ->
                    val ei = e.optJSONObject("info")
                    Episode(e.optString("id"), season, e.optString("episode_num").toIntOrNull() ?: 0, e.optString("title"),
                        e.optString("container_extension").ifBlank { "mp4" }, ei?.optString("plot") ?: "",
                        ei?.optString("movie_image")?.ifBlank { null }, ei?.optString("duration") ?: "")
                }.sortedBy { it.num }
                list += tmp
            }
        }
        eps = list
        val tmdb = s.tmdb ?: info?.let { i -> (i.optString("tmdb").ifBlank { i.optString("tmdb_id") }).takeIf { it.isNotBlank() && it != "0" } }
        meta = MetaRepo.get("tv", s.name, s.year, tmdb)
    }
    val d = Store.d
    val all = eps.orEmpty()
    // Fortsätt där du var: påbörjat avsnitt, annars nästa efter senast sedda.
    var lastIdx = -1
    all.forEachIndexed { i, e -> if ("e${e.id}" in d.watched || d.resume.containsKey("e${e.id}")) lastIdx = i }
    val contIdx = if (lastIdx < 0) 0 else if (d.resume.containsKey("e${all.getOrNull(lastIdx)?.id}")) lastIdx else minOf(lastIdx + 1, all.size - 1)
    val seasons = all.map { it.season }.distinct()
    var season by remember(s.id, eps) { mutableStateOf(all.getOrNull(contIdx)?.season ?: seasons.firstOrNull() ?: "1") }
    val fr = remember { FocusRequester() }
    LaunchedEffect(eps) { if (eps != null) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} } }
    val fav = Actions.isFav("series", s.id.toString())

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Backdrop(meta?.backdrop ?: s.cover)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (Ui.phone) 56.dp else 60.dp, bottom = 40.dp)) {
            item {
                Column(Modifier.padding(horizontal = Ui.edge).widthIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(meta?.title?.ifBlank { null } ?: MetaRepo.cleanTitle(s.name), style = MaterialTheme.typography.displayLarge.copy(fontSize = if (Ui.phone) 28.sp else 44.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    MetaLine(meta, s.year, if (seasons.isNotEmpty() && meta?.runtime.isNullOrBlank()) "${seasons.size} säsong" + (if (seasons.size > 1) "er" else "") else "")
                    val plot = meta?.overview?.ifBlank { null } ?: plotX
                    if (plot.isNotBlank()) Text(plot, style = MaterialTheme.typography.bodyLarge, color = C.Text.copy(alpha = 0.88f), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    ButtonRow {
                        val ce = all.getOrNull(contIdx)
                        if (ce != null) PillButton((if (lastIdx < 0) "Spela " else "Fortsätt ") + "S${ce.season}E${ce.num}",
                            { Actions.playEpisode(s, all, contIdx, meta?.backdrop, meta?.tmdbId) }, primary = true, focusRequester = fr,
                            leading = { Icon(Icons.Filled.PlayArrow, null, tint = Color(0xFF0A0B0F)) })
                        else Text(if (eps == null) "Hämtar avsnitt…" else "Inga avsnitt hittades.", color = C.Muted)
                        PillButton(if (fav) "★ Favorit" else "☆ Favorit", { Toast.show(if (Actions.toggleFav("series", s.id.toString())) "Tillagd i favoriter" else "Borttagen från favoriter") })
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
            if (seasons.size > 1) item {
                se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { se -> Chip("Säsong $se", se == season, { season = se }) }
                }
                Spacer(Modifier.height(10.dp))
            }
            val inSeason = all.withIndex().filter { it.value.season == season }
            items(inSeason, key = { it.value.id }) { (idx, e) ->
                val r = d.resume["e${e.id}"]
                Focusable(onClick = { Actions.playEpisode(s, all, idx, meta?.backdrop, meta?.tmdbId) }, modifier = Modifier.padding(horizontal = if (Ui.phone) 8.dp else 40.dp, vertical = 3.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp), scale = 1.02f, focusedBg = C.Panel2) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(if (Ui.phone) 112.dp else 150.dp, if (Ui.phone) 63.dp else 84.dp).clip(RoundedCornerShape(8.dp)).background(C.Panel2)) {
                            val img = e.image ?: meta?.backdrop
                            if (img != null) AsyncImage(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (r != null) ProgressBar((r.t / r.d).toFloat(), Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text("${e.num}. " + e.title.ifBlank { "Avsnitt ${e.num}" }, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if ("e${e.id}" in d.watched) Text("  ✓", color = C.Ok, fontWeight = FontWeight.Bold)
                            }
                            val sub = listOf(e.duration, e.plot).filter { it.isNotBlank() }.joinToString(" – ")
                            if (sub.isNotBlank()) Text(sub, fontSize = 12.sp, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)); CastRow(meta?.cast.orEmpty()) }
        }
        PhoneBack(Modifier.align(Alignment.TopStart))
    }
}
