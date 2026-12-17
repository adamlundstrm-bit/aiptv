package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import se.aiptv.tv.data.Channel
import se.aiptv.tv.data.Dedupe
import se.aiptv.tv.data.EpgItem
import se.aiptv.tv.data.Library
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.Xtream
import se.aiptv.tv.player.Actions
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.Placeholder
import se.aiptv.tv.ui.components.ProgressBar
import se.aiptv.tv.ui.components.Tag
import java.text.SimpleDateFormat
import java.util.Locale

private val HM = SimpleDateFormat("HH:mm", Locale("sv", "SE"))
fun hm(t: Long): String = HM.format(t)

object LiveUi { var cat by mutableStateOf("all") }

@Composable
fun LiveScreen() {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val lib = Library.live ?: run { Placeholder(Library.error ?: "Laddar kanaler…", Modifier.padding(top = 140.dp)); return }
    val sweOnly = Store.settings.liveSweOnly
    val cats = remember(lib, sweOnly, Store.viewer.id) { Library.liveCats() }
    val d = Store.d
    // Kanallistan räknas ut i bakgrunden – bara när kategori, favoriter eller historik ändras.
    val channels by produceState(emptyList<Channel>(), lib, LiveUi.cat, sweOnly, d.favLive.size, d.hist.firstOrNull()?.id, Store.viewer.id) {
        value = withContext(Dispatchers.Default) { Library.channelsIn(LiveUi.cat) }
    }
    var focused by remember { mutableStateOf<Channel?>(null) }
    // Spelaren byter kanal inom just den här listan.
    LaunchedEffect(channels, LiveUi.cat) {
        if (channels.isNotEmpty()) {
            se.aiptv.tv.player.Zap.list = channels
            se.aiptv.tv.player.Zap.title = when (LiveUi.cat) { "fav" -> "Favoriter"; "hist" -> "Senast sedda"; "all" -> "Alla kanaler"; else -> cats.firstOrNull { it.id == LiveUi.cat }?.name ?: "Kanaler" }
        }
    }

    if (Ui.phone) { PhoneLive(cats, channels); return }

    Row(Modifier.fillMaxSize().padding(top = Ui.top, start = 40.dp, end = 32.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        // Kategorier (SE och SCA först)
        Column(Modifier.width(210.dp).fillMaxHeight()) {
            Text("Kategorier", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 18.sp))
            Text(if (Store.settings.liveSweOnly) "Visar svenska kategorier" else "Visar alla länder", fontSize = 11.sp, color = C.Faint, modifier = Modifier.padding(bottom = 8.dp))
            val special = listOf("fav" to "★ Favoriter", "hist" to "Senast sedda", "all" to "Alla kanaler", "swe" to if (Store.settings.liveSweOnly) "🌍 Visa alla länder" else "🇸🇪 Bara Sverige")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(special) { (id, name) ->
                    if (id == "swe") CatRow(name, null, false) {
                        Store.edit { settings.liveSweOnly = !settings.liveSweOnly }
                        if (LiveUi.cat !in listOf("fav", "hist", "all")) LiveUi.cat = "all"
                    } else CatRow(name, null, LiveUi.cat == id) { LiveUi.cat = id }
                }
                items(cats, key = { it.id }) { c -> CatRow(c.name, c.count, LiveUi.cat == c.id) { LiveUi.cat = c.id } }
            }
        }
        // Kanaler
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val title = when (LiveUi.cat) { "fav" -> "Favoriter"; "hist" -> "Senast sedda"; "all" -> "Alla kanaler"; else -> cats.firstOrNull { it.id == LiveUi.cat }?.name ?: "" }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 18.sp))
                Text("  · ${channels.size} kanaler", color = C.Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            if (channels.isEmpty()) Placeholder(if (LiveUi.cat == "fav") "Inga favoriter ännu – håll in OK på en kanal i spelaren eller tryck ★." else "Inga kanaler här.")
            val state = rememberLazyListState()
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp)) {
                items(channels, key = { it.key }) { ch -> ChannelRow(ch, onFocus = { focused = ch }) }
            }
        }
        // Programguide för markerad kanal
        Box(Modifier.width(300.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(C.Panel)) {
            val ch = focused
            if (ch == null) Placeholder("Markera en kanal för att se programguiden.\n\nOK spelar · håll in OK för att välja källa")
            else ChannelGuide(ch)
        }
    }
}

@Composable
private fun CatRow(name: String, count: Int?, selected: Boolean, onSelect: () -> Unit) {
    Focusable(onClick = onSelect, onFocus = onSelect, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), scale = 1.03f, border = false,
        bg = if (selected) C.Text.copy(alpha = 0.14f) else Color.Transparent, focusedBg = C.Text) { f ->
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (f) Color(0xFF0A0B0F) else C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Text(count.toString(), fontSize = 11.sp, color = if (f) Color(0xFF3A3A3A) else C.Faint)
        }
    }
}

@Composable
fun ChannelRow(ch: Channel, onFocus: () -> Unit, compact: Boolean = false, focusRequester: androidx.compose.ui.focus.FocusRequester? = null) {
    val a = Store.account
    val epg by produceState<List<EpgItem>?>(null, ch.key) {
        delay(250) // vänta tills raden faktiskt syns innan guiden hämtas
        value = if (a != null) Xtream.shortEpg(a, Dedupe.ordered(ch).first().id, 2) else emptyList()
    }
    val now = System.currentTimeMillis()
    val cur = epg?.firstOrNull { it.start <= now && now < it.end }
    val playing = se.aiptv.tv.player.Player.req?.channel?.key == ch.key
    Focusable(onClick = { Actions.playChannel(ch) }, onLongClick = { Nav.push(Route.Sources(ch)) }, onFocus = onFocus, focusRequester = focusRequester,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1.02f,
        bg = if (playing) Color(0xFF2A2213) else Color.Transparent, focusedBg = C.Panel2) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = if (compact) 6.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ch.num > 0) ch.num.toString() else "", Modifier.width(34.dp), fontSize = 12.sp, color = C.Faint)
            Box(Modifier.size(54.dp, 34.dp), contentAlignment = Alignment.Center) {
                if (!ch.logo.isNullOrBlank()) AsyncImage(ch.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ch.name, Modifier.weight(1f, fill = false), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (playing) C.Accent else C.Text)
                    Dedupe.badge(ch)?.let { Spacer(Modifier.width(8.dp)); Tag(it) }
                    if (ch.key in Store.d.favLive) Text("  ★", color = C.Accent, fontSize = 13.sp)
                }
                if (cur != null) {
                    Text(cur.title + "  ·  " + hm(cur.start) + "–" + hm(cur.end), fontSize = 12.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    ProgressBar((now - cur.start).toFloat() / (cur.end - cur.start), Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
                }
            }
        }
    }
}

@Composable
private fun ChannelGuide(ch: Channel) {
    val a = Store.account
    val list by produceState<List<EpgItem>?>(null, ch.key) {
        delay(300)
        value = if (a == null) emptyList() else {
            val sid = (ch.variants.firstOrNull { it.archive } ?: Dedupe.ordered(ch).first()).id
            if (ch.archive) Xtream.fullEpg(a, sid).ifEmpty { Xtream.shortEpg(a, sid, 12) } else Xtream.shortEpg(a, sid, 12)
        }
    }
    val now = System.currentTimeMillis()
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp, 40.dp)) { if (!ch.logo.isNullOrBlank()) AsyncImage(ch.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(ch.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2)
                if (ch.archive) Text("Arkiv finns – tidigare program kan spelas", fontSize = 11.sp, color = C.Ok)
            }
        }
        Spacer(Modifier.height(12.dp))
        val items = list
        when {
            items == null -> Text("Hämtar programguide…", color = C.Muted, fontSize = 13.sp)
            items.isEmpty() -> Text("Ingen programguide för kanalen.", color = C.Muted, fontSize = 13.sp)
            else -> {
                // Visa från ett par timmar bakåt (om arkiv finns) och framåt.
                val shown = items.filter { it.end > now - (if (ch.archive) 6 * 3_600_000L else 0L) }.take(30)
                val startIdx = shown.indexOfFirst { it.end > now }.coerceAtLeast(0)
                val st = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, startIdx - 1))
                LazyColumn(state = st, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(shown) { e ->
                        val isNow = e.start <= now && now < e.end
                        val past = e.end <= now
                        val canReplay = ch.archive && (past || isNow)
                        Focusable(onClick = { if (canReplay) Actions.playFromStart(ch, e) else if (isNow) Actions.playChannel(ch) },
                            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), scale = 1.02f, border = false,
                            bg = if (isNow) Color(0x1FF5A524) else Color.Transparent, focusedBg = C.Panel2) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                Row {
                                    Text(hm(e.start) + "–" + hm(e.end), fontSize = 11.sp, color = if (isNow) C.Accent else C.Faint)
                                    if (canReplay) Text(if (isNow) "  ·  OK = från början" else "  ·  ↺ spela", fontSize = 11.sp, color = C.Ok)
                                }
                                Text(e.title, fontSize = 14.sp, fontWeight = if (isNow) FontWeight.Bold else FontWeight.Medium,
                                    color = if (past && !canReplay) C.Faint else C.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (isNow && e.desc.isNotBlank()) Text(e.desc, fontSize = 12.sp, color = C.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}


/**
 * Mobil: kategorierna som en rad att svepa i överst och kanallistan under (som i Viaplay- och Max-apparna).
 * Tryck spelar kanalen, håll in väljer källa. Programguiden visas i spelaren.
 */
@Composable
private fun PhoneLive(cats: List<se.aiptv.tv.data.Category>, channels: List<Channel>) {
    Column(Modifier.fillMaxSize().padding(top = Ui.top)) {
        val special = listOf("fav" to "★ Favoriter", "hist" to "Senast sedda", "all" to "Alla kanaler")
        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = Ui.edge, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(special) { (id, name) -> se.aiptv.tv.ui.components.Chip(name, LiveUi.cat == id, { LiveUi.cat = id }) }
            items(cats, key = { it.id }) { c -> se.aiptv.tv.ui.components.Chip(c.name, LiveUi.cat == c.id, { LiveUi.cat = c.id }) }
            item {
                se.aiptv.tv.ui.components.Chip(if (Store.settings.liveSweOnly) "🌍 Alla länder" else "🇸🇪 Bara Sverige", false, {
                    Store.edit { settings.liveSweOnly = !settings.liveSweOnly }
                    if (LiveUi.cat !in listOf("fav", "hist", "all")) LiveUi.cat = "all"
                })
            }
        }
        Text("${channels.size} kanaler", Modifier.padding(start = Ui.edge, top = 6.dp, bottom = 2.dp), fontSize = 12.sp, color = C.Faint)
        if (channels.isEmpty()) Placeholder(if (LiveUi.cat == "fav") "Inga favoriter ännu – håll in en kanal och tryck ★." else "Inga kanaler här.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
            items(channels, key = { it.key }) { ch -> ChannelRow(ch, onFocus = {}, compact = true) }
        }
    }
}
