package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.aiptv.tv.data.Follow
import se.aiptv.tv.data.LeaguePreset
import se.aiptv.tv.data.Sports
import se.aiptv.tv.data.StandingRow
import se.aiptv.tv.data.Store
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Toast
import se.aiptv.tv.ui.components.Chip
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.PillButton

@Composable
fun AddFollowScreen() {
    val scope = rememberCoroutineScope()
    var league by remember { mutableStateOf<LeaguePreset?>(null) }
    var teams by remember { mutableStateOf<List<StandingRow>>(emptyList()) }
    var info by remember { mutableStateOf("") }
    var leagueRef by remember { mutableStateOf<Sports.LeagueRef?>(null) }
    var custom by remember { mutableStateOf("") }
    val following = Store.d.follows.map { it.name }.toSet()
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }

    fun add(f: Follow) {
        if (Store.d.follows.any { it.name == f.name }) { Toast.show("Du följer redan ${f.name}"); return }
        Store.edit { Store.d.follows.add(f) }
        Toast.show("Du följer nu ${f.name} – letar i programguiden…")
        scope.launch { Sports.refreshBroadcasts() }
    }

    LaunchedEffect(league) {
        val p = league ?: return@LaunchedEffect
        teams = emptyList(); info = "Hämtar lag…"
        try {
            val l = Sports.league(p)
            leagueRef = l
            teams = Sports.standings(l.id, l.season).sortedBy { it.team }
            info = if (teams.isEmpty()) "Hittade inga lag för säsongen." else ""
        } catch (e: Exception) { info = e.message ?: "Kunde inte hämta lag" }
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 40.dp, start = Ui.edge, end = Ui.edge, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Följ lag, serier och sporter", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                    PillButton("Klar", { Nav.pop() }, primary = true, focusRequester = fr)
                }
                Text("Appen letar upp matcher och lopp i programguiden och visar dem på startsidan och under Sport.", color = C.Muted, fontSize = 14.sp)
            }
            item { Text("Motorsport", style = MaterialTheme.typography.headlineMedium) }
            item {
                se.aiptv.tv.ui.components.ScrollRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Chip((if ("Formel 1" in following) "✓ " else "") + "Formel 1", "Formel 1" in following, { add(Follow("f1", "f1", "Formel 1", Sports.f1Keywords, "motorsport")) }) }
                    items(Sports.motorPresets) { (name, kws) ->
                        Chip((if (name in following) "✓ " else "") + name, name in following, { add(Follow("kw:$name", "keyword", name, kws, "motorsport")) })
                    }
                }
                Text("Formel 1 får kalender och förarställning. Övriga hittas i programguiden.", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            item { Spacer(Modifier.height(6.dp)); Text("Vintersport", style = MaterialTheme.typography.headlineMedium) }
            item {
                se.aiptv.tv.ui.components.ScrollRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val n = "All vintersport"
                        Chip((if (n in following) "✓ " else "") + n, n in following, { add(Follow("kw:$n", "keyword", n, Sports.allWinterKeywords, "winter")) })
                    }
                    items(Sports.winterPresets) { (name, kws) ->
                        Chip((if (name in following) "✓ " else "") + name, name in following, { add(Follow("kw:$name", "keyword", name, kws, "winter")) })
                    }
                }
                Text("Hittas i programguiden, t.ex. Världscupen i längdskidor, Vinterstudion och Tour de Ski.", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            item { Spacer(Modifier.height(6.dp)); Text("Egen bevakning", style = MaterialTheme.typography.headlineMedium) }
            item {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvTextField(custom, { custom = it.take(40) }, "Programnamn eller ord, t.ex. Vasaloppet eller Champions League", Modifier.widthIn(max = 460.dp).fillMaxWidth())
                    PillButton("Följ", {
                        val n = custom.trim()
                        if (n.length < 3) Toast.show("Skriv minst tre bokstäver")
                        else { add(Follow("kw:$n", "keyword", n, listOf(n), "other")); custom = "" }
                    }, primary = true)
                }
                Text("Appen letar efter ordet i alla programtitlar i guiden. Flera ord? Lägg till en bevakning per ord.", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            item { Spacer(Modifier.height(6.dp)); Text("Lag – hockey (SHL, NHL, SDHL, Liiga)", style = MaterialTheme.typography.headlineMedium) }
            if (!Sports.hasKey) item {
                Text("Lägg in en gratis sport-nyckel (sportapi.ai) under Inställningar → Logga in med mobilen för att få lag, matcher och tabeller.", color = C.Bad, fontSize = 13.sp)
            } else {
                item {
                    se.aiptv.tv.ui.components.ScrollRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(Sports.leaguePresets) { p -> Chip(p.name, league == p, { league = p }) }
                    }
                }
                if (info.isNotBlank()) item { Text(info, color = C.Muted, fontSize = 13.sp) }
                items(teams, key = { it.teamId }) { t ->
                    val on = t.team in following
                    Focusable(onClick = {
                        leagueRef?.let { l ->
                            add(Follow("team:${t.teamId}", "team", t.team, Sports.teamKeywords(t.team), "hockey", l.id, l.name, l.season, t.teamId, t.logo ?: ""))
                        }
                    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1.02f, bg = C.Panel, focusedBg = C.Panel2) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp)) { if (!t.logo.isNullOrBlank()) AsyncImage(t.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                            Spacer(Modifier.width(12.dp))
                            Text(t.team, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (on) "✓ Följer" else "OK = följ", fontSize = 12.sp, color = if (on) C.Ok else C.Muted)
                        }
                    }
                }
            }
        }
    }
}
