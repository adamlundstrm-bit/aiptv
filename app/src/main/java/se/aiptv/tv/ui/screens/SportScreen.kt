package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Brush
import se.aiptv.tv.ui.TopBarDown
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import se.aiptv.tv.data.Broadcast
import se.aiptv.tv.data.DriverRow
import se.aiptv.tv.data.F1Weekend
import se.aiptv.tv.data.Fixture
import se.aiptv.tv.data.Follow
import se.aiptv.tv.data.Reminder
import se.aiptv.tv.data.Sports
import se.aiptv.tv.data.StandingRow
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route
import se.aiptv.tv.ui.Toast
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.components.Placeholder
import se.aiptv.tv.ui.components.Tag

@Composable
fun SportScreen() {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val follows = Store.d.follows.toList()
    val spoiler = Store.settings.spoilerFree
    val scope = rememberCoroutineScope()
    // "Ner" från menyraden går alltid till Följ-knappen (rubriken ligger utanför listan så att den alltid finns).
    val addFr = remember { FocusRequester() }
    DisposableEffect(Unit) { TopBarDown.target = addFr; onDispose { if (TopBarDown.target === addFr) TopBarDown.target = null } }

    Column(Modifier.fillMaxSize().padding(top = if (Ui.phone) 64.dp else 92.dp)) {
        Column(Modifier.padding(start = Ui.edge, end = Ui.edge, bottom = 14.dp)) {
            val buttons: @Composable () -> Unit = {
                PillButton("+ Följ lag, serie eller sport", { Nav.push(Route.AddFollow) }, primary = follows.isEmpty(), focusRequester = addFr)
                PillButton(if (spoiler) "Spoilerfritt: på" else "Spoilerfritt: av", { Store.edit { settings.spoilerFree = !settings.spoilerFree } })
                PillButton(if (Store.settings.sportSweOnly) "Kanaler: Sverige" else "Kanaler: alla länder", { Store.edit { settings.sportSweOnly = !settings.sportSweOnly } })
                PillButton("Sök i guiden", { scope.launch { Sports.refreshBroadcasts(force = true); Toast.show("Programguiden är genomsökt") } })
            }
            // Mobil: knapparna under rubriken och bryts till nya rader.
            if (Ui.phone) se.aiptv.tv.ui.components.ButtonRow(buttons)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Sport", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.weight(1f))
                buttons()
            }
            if (Sports.epgStatus.isNotBlank()) Text(Sports.epgStatus, color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            if (spoiler) Text("Spoilerfritt läge: resultat, tabeller och ställningar är dolda.", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Ui.edge, end = Ui.edge, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        if (follows.isEmpty()) item {
            Placeholder("Du följer inget ännu. Välj till exempel Luleå Hockey, Formel 1, längdskidor eller Vinterstudion – appen letar upp sändningarna i programguiden åt dig.")
        }
        items(follows, key = { it.id }) { f ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(sportColors(f).first.copy(alpha = 0.22f), C.Panel, C.Panel)))
                .padding(22.dp)) {
                val idx = follows.indexOfFirst { it.id == f.id }
                val buttons: @Composable () -> Unit = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (idx > 0) PillButton("▲ Upp", { moveFollow(f.id, -1) })
                        if (idx < follows.size - 1) PillButton("▼ Ner", { moveFollow(f.id, 1) })
                        PillButton("Sluta följa", { Store.edit { Store.d.follows.removeAll { it.id == f.id } }; scope.launch { Sports.refreshBroadcasts() } })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SportBadge(f, if (Ui.phone) 44.dp else 52.dp)
                    Spacer(Modifier.width(if (Ui.phone) 12.dp else 16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(when (f.kind) { "team" -> f.leagueName; "f1" -> "Formel 1 · kalender och ställning"; else -> "Sändningar i programguiden · söker på " + f.keywords.take(4).joinToString(", ") }, color = C.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Mobil: knapparna får en egen rad under namnet, annars trycks namnet ihop till en bokstav per rad.
                    if (!Ui.phone) buttons()
                }
                if (Ui.phone) { Spacer(Modifier.height(12.dp)); buttons() }
                Spacer(Modifier.height(14.dp))
                when (f.kind) {
                    "team" -> TeamSection(f, spoiler)
                    "f1" -> F1Section(f, spoiler)
                    else -> BroadcastList(Sports.broadcastsFor(f.id).filter { it.end > System.currentTimeMillis() }.take(8), "Inga kommande sändningar hittades i programguiden ännu.")
                }
            }
        }
    }
    }
}

private sealed interface Res<out T> { data object Loading : Res<Nothing>; data class Ok<T>(val v: T) : Res<T>; data class Err(val msg: String) : Res<Nothing> }

@Composable
private fun TeamSection(f: Follow, spoiler: Boolean) {
    val fixtures by produceState<Res<List<Fixture>>>(Res.Loading, f.id) {
        value = try { Res.Ok(Sports.fixtures(f.teamId, f.season)) } catch (e: Exception) { Res.Err(e.message ?: "Fel") }
    }
    val table by produceState<Res<List<StandingRow>>>(Res.Loading, f.id) {
        value = try { Res.Ok(Sports.standings(f.leagueId, f.season)) } catch (e: Exception) { Res.Err(e.message ?: "Fel") }
    }
    TwoColumns(left = {
            Text("Matcher", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            when (val fx = fixtures) {
                Res.Loading -> Text("Hämtar matcher…", color = C.Muted, fontSize = 13.sp)
                is Res.Err -> {
                    Text(fx.msg, color = C.Bad, fontSize = 13.sp)
                    BroadcastList(Sports.broadcastsFor(f.id).filter { it.end > System.currentTimeMillis() }.take(5), "")
                }
                is Res.Ok -> {
                    val now = System.currentTimeMillis()
                    val shown = (fx.v.filter { it.live } + fx.v.filter { it.start > now - 3 * 3_600_000L && !it.finished && !it.live }.take(4)).distinctBy { it.id }
                    val recent = if (spoiler) emptyList() else fx.v.filter { it.finished && it.start > now - 7 * 86_400_000L }.takeLast(2)
                    if (shown.isEmpty() && recent.isEmpty()) Text("Inga kommande matcher.", color = C.Muted, fontSize = 13.sp)
                    shown.firstOrNull()?.let { NextMatchHero(it, spoiler) }
                    shown.drop(1).forEach { FixtureCard(it, spoiler) }
                    if (recent.isNotEmpty()) {
                        Text("Senaste", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
                        recent.reversed().forEach { FixtureCard(it, spoiler) }
                    }
                }
            }
        }, right = {
            Text(f.leagueName.ifBlank { "Tabell" }, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            when {
                spoiler -> Text("Dold i spoilerfritt läge.", color = C.Faint, fontSize = 13.sp)
                else -> when (val t = table) {
                    Res.Loading -> Text("Hämtar tabell…", color = C.Muted, fontSize = 13.sp)
                    is Res.Err -> Text(t.msg, color = C.Bad, fontSize = 13.sp)
                    is Res.Ok -> StandingsTable(t.v, f.teamId)
                }
            }
    })
}

/**
 * Två spalter bredvid varandra på TV. På mobilen (stående) kommer de efter varandra neråt,
 * så att t.ex. nästa match och tabellen får hela bredden.
 */
@Composable
private fun TwoColumns(left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit) {
    if (Ui.phone) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = left)
        Column(Modifier.fillMaxWidth(), content = right)
    } else Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(8.dp), content = left)
        Column(Modifier.weight(1f), content = right)
    }
}

@Composable
private fun FixtureCard(fx: Fixture, spoiler: Boolean) {
    val casts = Sports.broadcastsFor(fx)
    val cast = casts.firstOrNull { it.channel != null } ?: casts.firstOrNull()
    val live = fx.live || (cast?.liveNow == true)
    Focusable(onClick = {
        if (cast?.channel != null && (live || cast.liveNow)) Actions.playChannel(cast.channel)
        else if (cast?.channel != null) addReminder(cast)
        else Toast.show("Ingen sändning hittad i programguiden än – appen letar igen automatiskt.")
    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), scale = 1.02f,
        bg = if (live) Color(0x40E5303B) else C.Panel2, focusedBg = if (live) Color(0x66E5303B) else Color(0xFF262D3A)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(92.dp)) {
                if (live) Tag("LIVE", C.Live) else Text(whenText(fx.start), fontSize = 12.sp, color = C.Muted, maxLines = 2)
            }
            Column(Modifier.weight(1f)) {
                val score = if (!spoiler && fx.scoreHome != null && fx.scoreAway != null && (fx.live || fx.finished)) "${fx.scoreHome} – ${fx.scoreAway}" else "–"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamLogo(fx.homeLogo, fx.home, 24.dp)
                    Text(fx.home, Modifier.padding(start = 8.dp).weight(1f, fill = false), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("  $score  ", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = if (score == "–") C.Muted else C.Text)
                    Text(fx.away, Modifier.padding(end = 8.dp).weight(1f, fill = false), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TeamLogo(fx.awayLogo, fx.away, 24.dp)
                }
                when {
                    fx.finished -> Text("Slut", fontSize = 12.sp, color = C.Faint)
                    cast != null -> Text("Sänds på ${cast.channelName} från ${hm(cast.start)}" + if (cast.channel == null) " (kanalen finns inte i din lista)" else "",
                        fontSize = 12.sp, color = C.Ok, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else -> Text("Inte i programguiden än", fontSize = 12.sp, color = C.Faint)
                }
            }
            if (!fx.finished && cast?.channel != null) Text(if (live) "OK = titta" else "OK = påminn", fontSize = 11.sp, color = C.Muted)
        }
    }
}

internal fun addReminder(b: Broadcast) {
    val ch = b.channel ?: return
    Store.edit { Store.d.reminders.removeAll { it.start == b.start && it.channelKey == ch.key }; Store.d.reminders.add(Reminder(b.start.toString() + ch.key, b.title, b.start, ch.key, ch.name)) }
    Toast.show("Påminnelse satt: ${whenText(b.start)} på ${ch.name}")
}

@Composable
fun BroadcastList(list: List<Broadcast>, empty: String) {
    if (list.isEmpty()) { if (empty.isNotBlank()) Text(empty, color = C.Muted, fontSize = 13.sp); return }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { b ->
            Focusable(onClick = { if (b.liveNow && b.channel != null) Actions.playChannel(b.channel) else if (b.channel != null) addReminder(b) else Toast.show("Kanalen ${b.channelName} finns inte i din lista") },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1.02f, bg = C.Panel2, focusedBg = Color(0xFF262D3A)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(110.dp)) { if (b.liveNow) Tag("LIVE", C.Live) else Text(whenText(b.start), fontSize = 12.sp, color = C.Muted) }
                    Text(b.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ChannelLogo(b)
                }
            }
        }
    }
}

@Composable
private fun StandingsTable(rows: List<StandingRow>, highlight: Int) {
    Column {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            listOf("#" to 26, "Lag" to 0, "M" to 30, "V" to 30, "F" to 30, "+/−" to 40, "P" to 34).forEach { (h, w) ->
                Text(h, if (w == 0) Modifier.weight(1f) else Modifier.width(w.dp), fontSize = 11.sp, color = C.Faint, fontWeight = FontWeight.Bold)
            }
        }
        rows.forEach { r ->
            val hl = r.teamId == highlight
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (hl) Color(0x33E5303B) else Color.Transparent).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val w = if (hl) FontWeight.Bold else FontWeight.Normal
                Text(r.pos.toString(), Modifier.width(26.dp), fontSize = 13.sp, color = C.Muted)
                TeamLogo(r.logo, r.team, 18.dp)
                Text(r.team, Modifier.padding(start = 6.dp).weight(1f), fontSize = 13.sp, fontWeight = w, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.played.toString(), Modifier.width(30.dp), fontSize = 13.sp)
                Text(r.win.toString(), Modifier.width(30.dp), fontSize = 13.sp)
                Text(r.lose.toString(), Modifier.width(30.dp), fontSize = 13.sp)
                Text((if (r.diff > 0) "+" else "") + r.diff, Modifier.width(40.dp), fontSize = 13.sp)
                Text(r.points.toString(), Modifier.width(34.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun F1Section(f: Follow, spoiler: Boolean) {
    val cal by produceState<Res<List<F1Weekend>>>(Res.Loading, f.id) {
        value = try { Res.Ok(Sports.f1Calendar()) } catch (e: Exception) { Res.Err(e.message ?: "Fel") }
    }
    val drivers by produceState<Res<List<DriverRow>>>(Res.Loading, f.id, spoiler) {
        value = if (spoiler) Res.Ok(emptyList()) else try { Res.Ok(Sports.f1Drivers()) } catch (e: Exception) { Res.Err(e.message ?: "Fel") }
    }
    TwoColumns(left = {
            when (val c = cal) {
                Res.Loading -> Text("Hämtar kalendern…", color = C.Muted, fontSize = 13.sp)
                is Res.Err -> Text(c.msg, color = C.Bad, fontSize = 13.sp)
                is Res.Ok -> {
                    val now = System.currentTimeMillis()
                    val next = c.v.firstOrNull { it.raceStart > now - 3 * 3_600_000L }
                    if (next == null) Text("Säsongen är slut.", color = C.Muted, fontSize = 13.sp)
                    else {
                        val days = ((next.raceStart - now) / 86_400_000L).toInt()
                        Text("Nästa: ${next.name}", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(next.circuit + " · " + next.place + if (days > 0) " · om $days dagar" else "", color = C.Muted, fontSize = 13.sp)
                        next.sessions.forEach { s ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text(s.name, Modifier.width(110.dp), fontSize = 14.sp, fontWeight = if (s.name == "Race") FontWeight.Bold else FontWeight.Medium)
                                Text(whenText(s.start), fontSize = 14.sp, color = if (s.start < now) C.Faint else C.Text)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Sändningar i programguiden", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = C.Muted)
                    BroadcastList(Sports.broadcastsFor(f.id).filter { it.end > now }.take(6), "Inga F1-sändningar hittade ännu.")
                }
            }
        }, right = {
            Text("Förarställning", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            if (spoiler) Text("Dold i spoilerfritt läge.", color = C.Faint, fontSize = 13.sp)
            else when (val d = drivers) {
                Res.Loading -> Text("Hämtar…", color = C.Muted, fontSize = 13.sp)
                is Res.Err -> Text(d.msg, color = C.Bad, fontSize = 13.sp)
                is Res.Ok -> d.v.take(12).forEach { r ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(r.pos.toString(), Modifier.width(26.dp), fontSize = 13.sp, color = C.Muted)
                        Text(r.name, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1)
                        Text(r.team, Modifier.width(110.dp), fontSize = 12.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.points, Modifier.width(40.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
    })
}


// ---------------------------------------------------------------------------------------------
// Grafik: sportmärken, lagloggor, kanalloggor och "Nästa match".
// ---------------------------------------------------------------------------------------------
private fun moveFollow(id: String, dir: Int) = Store.edit {
    val l = Store.d.follows
    val i = l.indexOfFirst { it.id == id }; val j = i + dir
    if (i >= 0 && j in l.indices) { val t = l[i]; l[i] = l[j]; l[j] = t }
}

/** Färger och symbol per sport. */
fun sportColors(f: Follow): Pair<Color, Color> = when {
    f.kind == "f1" -> Color(0xFFE10600) to Color(0xFF6B0000)
    f.sport == "hockey" || f.kind == "team" -> Color(0xFF2F7DE1) to Color(0xFF0F2D5C)
    f.sport == "motorsport" -> Color(0xFFF5A524) to Color(0xFF6B3D00)
    f.sport == "winter" -> Color(0xFF7FD3FF) to Color(0xFF1C4A6B)
    else -> Color(0xFF8E6CF0) to Color(0xFF34245E)
}

fun sportSymbol(f: Follow): String = when {
    f.kind == "f1" -> "F1"
    f.sport == "hockey" || f.kind == "team" -> "🏒"
    f.sport == "motorsport" -> "🏁"
    f.sport == "winter" -> when {
        f.name.contains("Skidskytte") -> "🎯"; f.name.contains("Alpint") -> "⛷"; f.name.contains("Konståkning") || f.name.contains("Skridsko") -> "⛸"
        f.name.contains("Curling") -> "🥌"; f.name.contains("Bandy") -> "🏑"; f.name.contains("Vinterstudion") -> "📺"; else -> "❄"
    }
    else -> "📺"
}

@Composable
fun SportBadge(f: Follow, size: androidx.compose.ui.unit.Dp) {
    if (f.logo.isNotBlank()) {
        Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(6.dp)) {
            TeamLogo(f.logo, f.name, size - 12.dp)
        }
        return
    }
    val (a, b) = sportColors(f)
    Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
        val sym = sportSymbol(f)
        Text(sym, fontSize = if (sym.length > 2) 15.sp else if (sym == "F1") 20.sp else 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}

/** Lagets logga, eller initialer i en cirkel om loggan saknas. */
@Composable
fun TeamLogo(url: String?, name: String, size: androidx.compose.ui.unit.Dp) {
    // Initialerna visas tills loggan laddats – och ligger kvar om den inte går att hämta.
    var ok by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (!ok) Box(Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.CircleShape).background(Color(0x26FFFFFF)), contentAlignment = Alignment.Center) {
            Text(name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(), fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Bold)
        }
        if (!url.isNullOrBlank()) AsyncImage(url, name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
            onSuccess = { ok = true }, onError = { ok = false })
    }
}

@Composable
private fun ChannelLogo(b: Broadcast) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val logo = b.channel?.logo
        if (!logo.isNullOrBlank()) Box(Modifier.size(44.dp, 26.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x14FFFFFF)).padding(3.dp)) {
            AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Text(b.channel?.name ?: b.channelName, Modifier.padding(start = 8.dp).widthIn(max = 150.dp), fontSize = 12.sp,
            color = if (b.channel != null) C.Ok else C.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Stort kort för lagets nästa (eller pågående) match: båda loggorna, tid, nedräkning och kanal. */
@Composable
private fun NextMatchHero(fx: Fixture, spoiler: Boolean) {
    val casts = Sports.broadcastsFor(fx)
    val cast = casts.firstOrNull { it.channel != null } ?: casts.firstOrNull()
    val live = fx.live || (cast?.liveNow == true)
    Focusable(onClick = {
        if (cast?.channel != null && live) Actions.playChannel(cast.channel)
        else if (cast?.channel != null) addReminder(cast)
        else Toast.show("Ingen sändning hittad i programguiden än – appen letar igen automatiskt.")
    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), scale = 1.02f,
        bg = Color.Transparent, focusedBg = Color.Transparent) { focused ->
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(
            if (live) listOf(Color(0xFF5A1018), Color(0xFF1B1F2A)) else listOf(Color(0xFF1E2B45), Color(0xFF151A24))))
            .padding(18.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (live) Tag("LIVE", C.Live) else Text("NÄSTA MATCH", fontSize = 11.sp, color = C.Muted, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        TeamLogo(fx.homeLogo, fx.home, 64.dp)
                        Text(fx.home, Modifier.padding(top = 6.dp), fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 12.dp)) {
                        val showScore = !spoiler && live && fx.scoreHome != null && fx.scoreAway != null
                        Text(if (showScore) "${fx.scoreHome} – ${fx.scoreAway}" else hm(fx.start), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                        Text(if (live) "pågår" else countdown(fx.start), fontSize = 12.sp, color = C.Muted)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        TeamLogo(fx.awayLogo, fx.away, 64.dp)
                        Text(fx.away, Modifier.padding(top = 6.dp), fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (cast != null) {
                    ChannelLogo(cast)
                    Text(if (cast.channel == null) "Kanalen finns inte i din lista" else if (live) "OK = titta nu" else "OK = påminn mig när den börjar",
                        fontSize = 11.sp, color = if (focused) C.Text else C.Faint, modifier = Modifier.padding(top = 4.dp))
                } else Text("Ingen sändning i programguiden än", fontSize = 12.sp, color = C.Faint)
            }
        }
    }
}

private fun countdown(t: Long): String {
    val now = System.currentTimeMillis()
    val min = ((t - now) / 60_000L).toInt()
    return when {
        min <= 0 -> "börjar nu"
        min < 60 -> "om $min min"
        min < 24 * 60 -> whenText(t)
        else -> whenText(t) + " · om ${(min + 12 * 60) / (24 * 60)} dagar"
    }
}
