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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.aiptv.tv.data.Broadcast
import se.aiptv.tv.data.DartEvent
import se.aiptv.tv.data.DartMatch
import se.aiptv.tv.data.DartPlayer
import se.aiptv.tv.data.Darts
import se.aiptv.tv.data.Sports
import se.aiptv.tv.data.Store
import se.aiptv.tv.player.Actions
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Toast
import se.aiptv.tv.ui.TopBarDown
import se.aiptv.tv.ui.Ui
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.components.Placeholder
import se.aiptv.tv.ui.components.Tag
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private val SV = Locale("sv", "SE")
private val DartGreen = Color(0xFF1FA35B)
private val DartRed = Color(0xFFD8343C)

/**
 * Dart: sändningar som pågår, dagens matcher (med resultat) i den turnering som pågår, kommande dartsändningar
 * i programguiden och årets stora turneringar. Schema och resultat kommer från Wikipedia via GitHub (darts.json).
 */
@Composable
fun DartScreen() {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val spoiler = Store.settings.spoilerFree
    val scope = rememberCoroutineScope()
    val firstFr = remember { FocusRequester() }
    DisposableEffect(Unit) { TopBarDown.target = firstFr; onDispose { if (TopBarDown.target === firstFr) TopBarDown.target = null } }
    // Klockan tickar varje minut så att "Live" och "Idag" stämmer, och schemat hämtas om var tionde minut medan fliken är öppen.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { se.aiptv.tv.ui.AppVisible.await(); Darts.load(); now = System.currentTimeMillis(); delay(60_000) } }

    val feed = Darts.feed
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val casts = Sports.dartsVisible()
    val liveCasts = casts.filter { now in it.start until it.end }
    val tournament = Darts.current()
    val todays = Darts.matchesOn(today)
    val playDay = if (todays.isNotEmpty()) today else Darts.nextPlayDay(today)
    val dayMatches = if (playDay == today) todays else playDay?.let { Darts.matchesOn(it) } ?: emptyList()
    val yesterday = Darts.matchesOn(today.minusDays(1)).filter { it.finished }

    Column(Modifier.fillMaxSize().padding(top = if (Ui.phone) 64.dp else 92.dp)) {
        Column(Modifier.padding(start = Ui.edge, end = Ui.edge, bottom = 14.dp)) {
            val buttons: @Composable () -> Unit = {
                PillButton(if (spoiler) "Spoilerfritt: på" else "Spoilerfritt: av", { Store.edit { settings.spoilerFree = !settings.spoilerFree } }, focusRequester = firstFr)
                PillButton(if (Store.settings.sportSweOnly) "Kanaler: Sverige" else "Kanaler: alla länder", { Store.edit { settings.sportSweOnly = !settings.sportSweOnly } })
                PillButton("Uppdatera", { scope.launch { Darts.load(force = true); Sports.refreshBroadcasts(force = true); now = System.currentTimeMillis(); Toast.show("Dart är uppdaterat") } })
            }
            if (Ui.phone) se.aiptv.tv.ui.components.ButtonRow(buttons)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Dart", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.weight(1f))
                buttons()
            }
            if (Darts.status.isNotBlank()) Text(Darts.status, color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            if (spoiler) Text("Spoilerfritt läge: resultat och vinnare är dolda.", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Ui.edge, end = Ui.edge, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            if (liveCasts.isNotEmpty()) item(key = "live") {
                DartSection("Sänds nu") { BroadcastList(liveCasts, "") }
            }

            item(key = "today") {
                val title = when {
                    tournament == null -> "Idag"
                    playDay == today -> "Idag · ${svName(tournament.name)}"
                    playDay != null -> "Nästa speldag: ${dayText(playDay)} · ${svName(tournament.name)}"
                    else -> svName(tournament.name)
                }
                DartSection(title) {
                    when {
                        feed == null && Darts.status.isBlank() -> Text("Hämtar spelschemat…", color = C.Muted, fontSize = 13.sp)
                        tournament == null -> Text("Ingen stor turnering pågår just nu. Kommande turneringar och sändningar finns längre ner.", color = C.Muted, fontSize = 14.sp)
                        dayMatches.isEmpty() -> Text("Turneringen är slut.", color = C.Muted, fontSize = 14.sp)
                        else -> {
                            if (playDay != today) Text("Inga matcher idag (speluppehåll).", color = C.Muted, fontSize = 13.sp)
                            dayMatches.groupBy { it.start }.forEach { (start, ms) ->
                                SessionBlock(start, ms, casts, now, spoiler)
                            }
                        }
                    }
                }
            }

            if (yesterday.isNotEmpty() && !spoiler) item(key = "yesterday") {
                DartSection("Resultat igår") { MatchGrid(yesterday, null, now, spoiler) }
            }

            item(key = "casts") {
                DartSection("Kommande sändningar") {
                    BroadcastList(casts.filter { it.start > now }.take(12),
                        if (casts.isEmpty()) "Inga dartsändningar hittades i programguiden. Tryck på Uppdatera för att söka igen."
                        else "Inga fler dartsändningar i programguiden de närmaste dagarna.")
                }
            }

            val events = feed?.events?.filter { it.end >= now }?.take(12).orEmpty()
            if (events.isNotEmpty()) item(key = "events") {
                DartSection("Kommande turneringar") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { events.forEach { EventRow(it, now) } }
                }
            }

            if (feed != null) item(key = "source") {
                Text("Schema och resultat: Wikipedia (CC BY-SA) · uppdaterat ${whenAgo(feed.generated, now)}. Sändningar: din programguide.",
                    color = C.Faint, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DartSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = if (Ui.phone) 18.sp else 20.sp))
        content()
    }
}

/** Ett pass (eftermiddag eller kväll): rubrik med tid och kanal, och passets matcher i spelordning. */
@Composable
private fun SessionBlock(start: Long, ms: List<DartMatch>, casts: List<Broadcast>, now: Long, spoiler: Boolean) {
    val cast = sessionCast(start, casts)
    // Live: sändningen pågår, eller passet har börjat och alla matcher är inte klara (även utan programguide).
    val live = (cast != null && now in cast.start until cast.end) || (now in start until start + 5 * 3_600_000L && ms.any { !it.finished })
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(sessionName(ms.first().session) + " " + hm(start), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (live) Tag("LIVE", C.Live)
            val r = ms.map { it.roundName }.distinct().filter { it.isNotBlank() }.joinToString(", ")
            if (r.isNotBlank()) Text(r, color = C.Muted, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            if (cast != null) Text(cast.channel?.name ?: cast.channelName, color = C.Ok, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text("Ingen sändning i programguiden än", color = C.Faint, fontSize = 12.sp)
        }
        MatchGrid(ms, cast, now, spoiler)
    }
}

/** Sändningen som täcker passet: börjar högst en timme före och pågår när passet börjar. */
private fun sessionCast(start: Long, casts: List<Broadcast>): Broadcast? =
    casts.filter { it.start <= start + 30 * 60_000L && it.end > start && it.start > start - 3 * 3_600_000L }
        .minByOrNull { kotlin.math.abs(it.start - start) }

@Composable
private fun MatchGrid(ms: List<DartMatch>, cast: Broadcast?, now: Long, spoiler: Boolean) {
    val cols = if (Ui.phone) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ms.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m -> MatchCard(m, cast, now, spoiler, Modifier.weight(1f)) }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun MatchCard(m: DartMatch, cast: Broadcast?, now: Long, spoiler: Boolean, modifier: Modifier) {
    val castLive = cast != null && now in cast.start until cast.end
    val swe = m.swedish
    Focusable(onClick = {
        when {
            cast?.channel != null && castLive -> Actions.playChannel(cast.channel)
            cast?.channel != null && cast.start > now -> addReminder(cast)
            cast == null && m.start > now -> Toast.show("Ingen sändning hittad i programguiden än. Appen letar igen automatiskt.")
            else -> Toast.show(m.roundName + " · match " + m.no)
        }
    }, modifier = modifier, shape = RoundedCornerShape(14.dp), scale = 1.02f,
        bg = if (swe) Color(0x33F5A524) else C.Panel2, focusedBg = if (swe) Color(0x55F5A524) else Color(0xFF262D3A)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val showResult = !spoiler && m.s1 != null && m.s2 != null
            PlayerLine(m.p1, if (showResult) m.s1 else null, !spoiler && m.winner == 1, spoiler)
            PlayerLine(m.p2, if (showResult) m.s2 else null, !spoiler && m.winner == 2, spoiler)
            val info = when {
                m.finished && !spoiler && m.sets.isNotEmpty() -> "Set: " + m.sets.joinToString("  ") { "${it.first}–${it.second}" }
                m.finished -> "Spelad"
                castLive && cast?.channel != null -> "OK = titta på ${cast.channel.name}"
                cast?.channel != null && cast.start > now -> "OK = påminn mig"
                else -> ""
            }
            if (info.isNotBlank()) Text(info, fontSize = 11.sp, color = C.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PlayerLine(p: DartPlayer, score: Int?, won: Boolean, spoiler: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(30.dp)) {
            if (p.seed != null) Text(p.seed.toString(), fontSize = 11.sp, color = C.Faint)
        }
        Text(p.name.ifBlank { "Ej klar" }, Modifier.weight(1f, fill = false), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (won) FontWeight.ExtraBold else FontWeight.Medium, color = if (p.name.isBlank()) C.Faint else C.Text)
        if (p.country.isNotBlank()) Text(" " + p.country, fontSize = 11.sp, fontWeight = if (p.swedish) FontWeight.Bold else FontWeight.Normal,
            color = if (p.swedish) C.Accent else C.Faint)
        Spacer(Modifier.weight(1f))
        if (!spoiler && p.avg != null) Text("snitt ${p.avg}", fontSize = 11.sp, color = C.Faint, modifier = Modifier.padding(end = 10.dp))
        Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterEnd) {
            Text(score?.toString() ?: "", fontSize = 17.sp, fontWeight = if (won) FontWeight.ExtraBold else FontWeight.Medium, color = if (won) C.Text else C.Muted)
        }
    }
}

@Composable
private fun EventRow(e: DartEvent, now: Long) {
    val on = e.ongoing(now)
    Focusable(onClick = {
        Toast.show(if (on) "${e.name} pågår. Dagens matcher och sändningar finns ovanför." else "${e.name} börjar ${dateRange(e)}. Sändningarna dyker upp här när de finns i programguiden.")
    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1.02f,
        bg = if (on) Color(0x331FA35B) else C.Panel2, focusedBg = if (on) Color(0x551FA35B) else Color(0xFF262D3A)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (Ui.phone) 104.dp else 150.dp)) { Text(dateRange(e), fontSize = 13.sp, color = C.Muted, maxLines = 1) }
            Box(Modifier.width(6.dp).height(28.dp).clip(RoundedCornerShape(3.dp))
                .background(Brush.verticalGradient(if (e.tour == "WDF") listOf(DartRed, DartRed) else listOf(DartGreen, DartRed))))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(svName(e.name), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val where = listOf(e.place, e.country).filter { it.isNotBlank() }.distinct().joinToString(", ")
                Text(listOf(e.tour + if (e.kind == "worldseries") " World Series" else "", where).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 12.sp, color = C.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (on) Tag("PÅGÅR", DartGreen)
            else if (e.swedish) Tag("I SVERIGE", C.Accent, C.AccentText)
        }
    }
}

/** Svenska namn på de turneringar som har ett vedertaget sådant. */
private fun svName(n: String) = when (n) {
    "PDC World Darts Championship" -> "Dart-VM (PDC)"
    "WDF World Darts Championship" -> "Dart-VM (WDF)"
    else -> n
}

private fun sessionName(s: String) = when (s) {
    "afternoon" -> "Eftermiddag"; "evening" -> "Kväll"; "morning" -> "Förmiddag"; else -> s.replaceFirstChar { it.uppercase() }
}

private fun dayText(d: LocalDate): String =
    SimpleDateFormat("EEEE d MMMM", SV).format(java.util.Date.from(d.atStartOfDay(ZoneId.systemDefault()).toInstant()))

private fun dateRange(e: DartEvent): String {
    val dm = SimpleDateFormat("d MMM", SV)
    val d = SimpleDateFormat("d", SV)
    val sameMonth = SimpleDateFormat("yyyyMM", SV).let { it.format(e.start) == it.format(e.end) }
    val sameDay = SimpleDateFormat("yyyyMMdd", SV).let { it.format(e.start) == it.format(e.end) }
    return when {
        sameDay -> dm.format(e.start)
        sameMonth -> d.format(e.start) + "–" + dm.format(e.end)
        else -> dm.format(e.start) + " – " + dm.format(e.end)
    }.replace(".", "")
}

private fun whenAgo(t: Long, now: Long): String {
    val min = ((now - t) / 60_000L).toInt()
    return when {
        min < 1 -> "nyss"
        min < 60 -> "för $min min sedan"
        min < 24 * 60 -> "kl " + hm(t)
        else -> whenText(t).lowercase()
    }
}
