package se.aiptv.tv.ui.screens

import se.aiptv.tv.data.Series
import se.aiptv.tv.data.Vod
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.aiptv.tv.data.Library
import se.aiptv.tv.data.Store
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route
import se.aiptv.tv.ui.components.Chip
import se.aiptv.tv.ui.components.Placeholder
import se.aiptv.tv.ui.components.PosterCard

object GridUi {
    var vodCat by mutableStateOf("new")
    var seriesCat by mutableStateOf("new")
    var sort by mutableStateOf("default")
}

/** Filmer eller serier: kategorier överst (SE och SCA först) och affischer i rutnät. */
@Composable
fun GridScreen(kind: String) {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val isVod = kind == "vod"
    val lib = if (isVod) Library.vod?.cats else Library.series?.cats
    if (lib == null) { Placeholder(Library.error ?: "Laddar…", Modifier.padding(top = 140.dp)); return }
    val cats = remember(lib, Store.viewer.id, Store.settings.hiddenCats.size) { Library.visibleCats(lib) }
    val cat = if (isVod) GridUi.vodCat else GridUi.seriesCat
    val setCat: (String) -> Unit = { if (isVod) GridUi.vodCat = it else GridUi.seriesCat = it }
    val d = Store.d

    Column(Modifier.fillMaxSize().padding(top = 74.dp)) {
        Row(Modifier.padding(start = 48.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (isVod) "Filmer" else "Serier", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.weight(1f))
            listOf("default" to "Standard", "az" to "A–Ö", "new" to "Nyast", "rating" to "Betyg").forEach { (k, t) ->
                Chip(t, GridUi.sort == k, { GridUi.sort = k }, Modifier.padding(start = 6.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        val special = if (isVod) listOf("cont" to "▶ Fortsätt titta", "hist" to "Senast sedda", "fav" to "★ Favoriter", "new" to "Nytt", "all" to "Alla")
                      else listOf("cont" to "▶ Fortsätt titta", "fav" to "★ Favoriter", "new" to "Nytt", "all" to "Alla")
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(special) { (id, t) -> Chip(t, cat == id, { setCat(id) }) }
            items(cats, key = { it.id }) { c -> Chip(c.name, cat == c.id, { setCat(c.id) }) }
        }
        Spacer(Modifier.height(6.dp))
        if (isVod) {
            val listState = produceState<List<Vod>?>(initialValue = null, cat, GridUi.sort, Library.vod, d.favVod.size, d.resume.size, d.hist.firstOrNull()?.at, Store.viewer.id) {
                value = null
                value = withContext(Dispatchers.Default) { sortVod(Library.vodIn(cat), GridUi.sort) }
            }
            val list = listState.value ?: run { Placeholder("Laddar…"); return@Column }
            if (list.isEmpty()) Placeholder(when (cat) { "fav" -> "Inga favoritfilmer ännu – tryck ★ på en film."; "cont", "hist" -> "Du har inte börjat titta på någon film ännu."; else -> "Inga filmer här." })
            Text("${list.size} filmer", Modifier.padding(start = 48.dp), fontSize = 12.sp, color = C.Faint)
            LazyVerticalGrid(GridCells.Adaptive(132.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(list, key = { it.id }) { v ->
                    PosterCard(v.name, v.logo, { Nav.push(Route.MovieDetail(v)) }, width = 132.dp,
                        subtitle = listOf(v.year, if (v.rating > 0) "★ " + String.format("%.1f", v.rating).replace('.', ',') else "").filter { it.isNotBlank() }.joinToString(" · "),
                        progress = d.resume["m${v.id}"]?.let { (it.t / it.d).toFloat() }, watched = "m${v.id}" in d.watched)
                }
            }
        } else {
            val listState = produceState<List<Series>?>(initialValue = null, cat, GridUi.sort, Library.series, d.favSeries.size, d.hist.firstOrNull()?.at, Store.viewer.id) {
                value = null
                value = withContext(Dispatchers.Default) { sortSeries(Library.seriesIn(cat), GridUi.sort) }
            }
            val list = listState.value ?: run { Placeholder("Laddar…"); return@Column }
            if (list.isEmpty()) Placeholder(when (cat) { "fav" -> "Inga favoritserier ännu – tryck ★ på en serie."; "cont", "hist" -> "Du har inte börjat titta på någon serie ännu."; else -> "Inga serier här." })
            Text("${list.size} serier", Modifier.padding(start = 48.dp), fontSize = 12.sp, color = C.Faint)
            LazyVerticalGrid(GridCells.Adaptive(132.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(list, key = { it.id }) { s ->
                    PosterCard(s.name, s.cover, { Nav.push(Route.SeriesDetail(s)) }, width = 132.dp, subtitle = s.year)
                }
            }
        }
    }
}

private fun sortVod(l: List<Vod>, sort: String): List<Vod> = when (sort) {
    "az" -> l.sortedBy { it.name.lowercase() }
    "new" -> l.sortedByDescending { it.added }
    "rating" -> l.sortedByDescending { it.rating }
    else -> l
}

private fun sortSeries(l: List<Series>, sort: String): List<Series> = when (sort) {
    "az" -> l.sortedBy { it.name.lowercase() }
    "new" -> l.sortedByDescending { it.added }
    "rating" -> l.sortedByDescending { it.rating }
    else -> l
}
