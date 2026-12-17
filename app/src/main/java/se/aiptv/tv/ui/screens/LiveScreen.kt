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
import se.aiptv.tv.player.Msg
import se.aiptv.tv.player.Player
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.viewinterop.AndroidView
import org.videolan.libvlc.util.VLCVideoLayout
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

/**
 * Dator: förhandsruta i Live-TV. Första klicket på en kanal spelar den i rutan till höger,
 * nästa klick (på samma kanal eller på rutan) öppnar den i helskärm. Används inte på TV eller mobil.
 */
object LivePreview {
    var on by mutableStateOf(false)

    fun click(ch: Channel) {
        if (on && Player.req?.let { it.live && it.channel?.key == ch.key } == true) { full(); return }
        on = true
        Actions.playChannel(ch, open = false)
    }

    fun full() { if (Player.req != null) Nav.push(Route.Player) }

    fun stop() { if (on) { on = false; if (Player.req?.live == true) Player.stop() } }

    /** Lämnar man helskärm fortsätter kanalen i rutan (bara om den startades härifrån). */
    fun keepsPlaying(r: se.aiptv.tv.player.PlayRequest?): Boolean = on && r != null && r.live && Nav.tab == se.aiptv.tv.ui.Tab.Live
}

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
    val desktop = Ui.desktop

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
                items(channels, key = { it.key }) { ch ->
                    ChannelRow(ch, onFocus = { focused = ch }, onClick = if (desktop) ({ focused = ch; LivePreview.click(ch) }) else null)
                }
            }
        }
        if (desktop) { PreviewPanel(focused); return@Row }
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
fun ChannelRow(ch: Channel, onFocus: () -> Unit, compact: Boolean = false, focusRequester: androidx.compose.ui.focus.FocusRequester? = null, onClick: (() -> Unit)? = null) {
    val a = Store.account
    val epg by produceState<List<EpgItem>?>(null, ch.key) {
        delay(250) // vänta tills raden faktiskt syns innan guiden hämtas
        value = if (a != null) Xtream.shortEpg(a, Dedupe.ordered(ch).first().id, 2) else emptyList()
    }
    val now = System.currentTimeMillis()
    val cur = epg?.firstOrNull { it.start <= now && now < it.end }
    val playing = se.aiptv.tv.player.Player.req?.channel?.key == ch.key
    Focusable(onClick = onClick ?: { Actions.playChannel(ch) }, onLongClick = { Nav.push(Route.Sources(ch)) }, onFocus = onFocus, focusRequester = focusRequester,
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

/** Dator: kanalen spelas i en ruta överst, programguiden under. */
@Composable
private fun PreviewPanel(focused: Channel?) {
    // Stoppa förhandsvisningen när man lämnar Live-TV (men inte när man går till helskärm – sidan ligger kvar under spelaren).
    DisposableEffect(Unit) { onDispose { LivePreview.stop() } }
    val r = Player.req
    val showing = LivePreview.on && r != null && r.live && r.channel != null
    // Videon kopplas hit igen när man kommer tillbaka från helskärm (spelaren kopplar loss sin egen yta när den stängs).
    val layout = remember { mutableStateOf<VLCVideoLayout?>(null) }
    val top = Nav.top
    LaunchedEffect(top, showing, layout.value) { if (top == null && showing) layout.value?.let { Player.attach(it) } }
    Column(Modifier.width(440.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)).background(Color.Black)
            .clickable(enabled = showing && top == null) { LivePreview.full() }, contentAlignment = Alignment.Center) {
            if (showing) {
                AndroidView(factory = { ctx -> VLCVideoLayout(ctx).also { layout.value = it } }, modifier = Modifier.fillMaxSize())
                when (Player.msg) {
                    Msg.Loading -> Text(Player.msgText.ifBlank { "Laddar…" }, color = C.Muted, fontSize = 13.sp)
                    Msg.Error, Msg.Info -> Text(Player.msgText, color = C.Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                    else -> {}
                }
                Text("Klicka igen för helskärm", Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 11.sp, color = C.Text)
            } else Text("Klicka på en kanal för att se den här.\nKlicka igen för helskärm.", color = C.Muted, fontSize = 13.sp,
                modifier = Modifier.padding(24.dp))
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(C.Panel)) {
            val ch = focused ?: r?.channel?.takeIf { showing }
            if (ch == null) Placeholder("Markera en kanal för att se programguiden.\n\nHåll in en kanal för att välja källa")
            else ChannelGuide(ch)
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
