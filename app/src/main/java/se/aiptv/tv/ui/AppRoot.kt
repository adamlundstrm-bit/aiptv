package se.aiptv.tv.ui

import se.aiptv.tv.ui.components.LocalFocusBlocked
import se.aiptv.tv.ui.components.FocusMemory
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.aiptv.tv.DeepLink
import se.aiptv.tv.data.Imdb
import se.aiptv.tv.data.Library
import se.aiptv.tv.data.Reminder
import se.aiptv.tv.data.Sports
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.UpdState
import se.aiptv.tv.data.Updater
import se.aiptv.tv.ui.screens.CrashScreen
import se.aiptv.tv.ui.screens.UpdateScreen
import se.aiptv.tv.data.Xtream
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Player
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.screens.AddFollowScreen
import se.aiptv.tv.ui.screens.GridScreen
import se.aiptv.tv.ui.screens.HomeScreen
import se.aiptv.tv.ui.screens.LiveScreen
import se.aiptv.tv.ui.screens.LoginScreen
import se.aiptv.tv.ui.screens.MovieDetailScreen
import se.aiptv.tv.ui.screens.PlayerScreen
import se.aiptv.tv.ui.screens.SearchScreen
import se.aiptv.tv.ui.screens.SeriesDetailScreen
import se.aiptv.tv.ui.screens.SettingsScreen
import se.aiptv.tv.ui.screens.SourcesScreen
import se.aiptv.tv.ui.screens.SportScreen
import se.aiptv.tv.ui.screens.WhoScreen

/** Sidor som vill styra vart "ner" från menyraden går (t.ex. Sport) sätter sin knapp här. */
object TopBarDown { var target by mutableStateOf<FocusRequester?>(null) }

object Session { var viewerChosen by mutableStateOf(false) }

@Composable
fun AppRoot(inPip: () -> Boolean, exit: () -> Unit) {
    // Kraschade appen förra gången? Visa felet först (innan något laddas) så att det kan skickas vidare.
    var crash by remember { mutableStateOf(se.aiptv.tv.CrashLog.read()) }
    crash?.let { c -> CrashScreen(c) { se.aiptv.tv.CrashLog.clear(); crash = null }; return }
    val rev = Store.rev
    val account = Store.account
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reminder by remember { mutableStateOf<Reminder?>(null) }

    // Start: läs biblioteket (från disk), IMDb-betyg, programguiden för det du följer och kolla uppdateringar.
    LaunchedEffect(account?.id) {
        if (account == null) return@LaunchedEffect
        // Hem visas direkt från förra gångens ögonblicksbild, och IMDb-betygen läses från disk.
        se.aiptv.tv.data.HomeCache.load()
        launch { Imdb.loadQuick() }
        // Låt Hem ritas klart först (ett par bildrutor) innan det tunga biblioteket läses – då får startsidan hela TV:ns kraft.
        if (se.aiptv.tv.data.HomeCache.vod != null) { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { } }
        // Biblioteket läses från TV:n även om det är mer än en vecka gammalt – starten väntar aldrig på leverantören.
        Library.loadAll(quick = true)
        // Spara startsidan direkt, så att nästa start alltid kan visa Hem omedelbart (även om appen stängs snabbt).
        launch { se.aiptv.tv.data.HomeCache.save() }
        launch { try { Xtream.accountInfo(account) } catch (_: Exception) {} }
        // Veckans nya lista från leverantören hämtas i bakgrunden och byts in när den är klar.
        launch { delay(5_000); if (Xtream.refreshStale(account)) { Library.loadAll(quick = true); se.aiptv.tv.data.HomeCache.save() } }
        launch { delay(15_000); Imdb.ensure() }   // efter biblioteket, så att TV:n inte gör allt på en gång
        // Söktexten förbereds i bakgrunden, så att Sök svarar direkt (första sökningen var annars mycket långsam på TV:n).
        launch { delay(25_000); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Library.warmSearch() } }
        launch { Sports.refreshBroadcasts() }
        launch { se.aiptv.tv.data.Discover.load(); delay(20_000); se.aiptv.tv.data.HomeCache.save() }
        // Programguiden läses om varannan timme så att "Sport just nu" och dina matcher hålls aktuella.
        launch { while (true) { delay(2 * 3_600_000L); AppVisible.await(); Sports.refreshBroadcasts(); se.aiptv.tv.data.Discover.load() } }
    }

    // Uppdateringar: kolla direkt vid start och sedan var tredje timme (bara medan appen syns).
    LaunchedEffect(Unit) {
        while (true) { AppVisible.await(); Updater.check(); delay(3 * 3_600_000L) }
    }

    // Påminnelser: "Matchen börjar – byt kanal?"
    LaunchedEffect(account?.id) {
        while (true) {
            delay(20_000)
            AppVisible.await()   // i bakgrunden väntar påminnelserna, så att telefonen inte väcks var 20:e sekund
            val now = System.currentTimeMillis()
            val due = Store.d.reminders.firstOrNull { it.start - now < 60_000 }
            if (due != null) {
                Store.edit { Store.d.reminders.remove(due) }
                if (now - due.start < 30 * 60_000) reminder = due
            }
        }
    }

    // Länk från Google TV:s "Fortsätt titta".
    val pending = DeepLink.pending
    val vodLib = Library.vod
    LaunchedEffect(pending, vodLib) {
        val key = pending ?: return@LaunchedEffect
        if (key.startsWith("m")) {
            val v = vodLib?.byId?.get(key.drop(1).toIntOrNull() ?: -1) ?: return@LaunchedEffect
            DeepLink.pending = null
            Nav.stack.clear(); Nav.push(Route.MovieDetail(v))
        } else DeepLink.pending = null
    }

    if (inPip()) { PlayerScreen(pip = true); return }

    // Tvingad uppdatering – visas direkt, men väntar tills man slutat titta om något spelas.
    if (Updater.state !is UpdState.Idle && Nav.top != Route.Player) { UpdateScreen(); return }

    if (account == null) { LoginScreen(first = true); return }
    if (Store.state.viewers.size > 1 && !Session.viewerChosen) { WhoScreen(onDone = { Session.viewerChosen = true }); return }

    val top = Nav.top
    BackHandler(enabled = true) { if (!Nav.back()) exit() }

    // Fliken (t.ex. filmlistan) ligger kvar under film-/seriesidan och spelaren, så att man hamnar
    // på samma ställe när man backar. Fokus flyttas tillbaka till rutan man tryckte på.
    LaunchedEffect(top == null) { if (top == null) { delay(120); FocusMemory.restore() } }

    // Mobil: innehållet hålls innanför statusraden och systemets navigeringsfält (utom i spelaren, som tar hela skärmen).
    val phone = Ui.phone
    val insets = if (phone && top != Route.Player) Modifier.windowInsetsPadding(WindowInsets.systemBars) else Modifier
    Box(Modifier.fillMaxSize().background(C.Bg).then(insets)) {
        CompositionLocalProvider(LocalFocusBlocked provides (top != null)) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (top == null || top is Route.Sources) 1f else 0f }) {
                // Mobil: menyn ligger längst ner (som Netflix, Disney+ och HBO Max), så sidan slutar ovanför den.
                Box(Modifier.fillMaxSize().padding(bottom = if (phone) PhoneNavHeight else 0.dp)) {
                    when (Nav.tab) {
                        Tab.Home -> HomeScreen()
                        Tab.Live -> LiveScreen()
                        Tab.Movies -> GridScreen(kind = "vod")
                        Tab.Series -> GridScreen(kind = "series")
                        Tab.Sport -> SportScreen()
                        Tab.Darts -> se.aiptv.tv.ui.screens.DartScreen()
                        Tab.Search -> SearchScreen()
                        Tab.Settings -> SettingsScreen()
                    }
                }
                if (phone) { PhoneTopBar(); PhoneBottomBar(Modifier.align(Alignment.BottomCenter)) } else TopBar(rev)
            }
        }
        when (top) {
            is Route.MovieDetail -> MovieDetailScreen(top.vod)
            is Route.SeriesDetail -> SeriesDetailScreen(top.series)
            Route.Player -> PlayerScreen(pip = false)
            Route.Login -> LoginScreen(first = false)
            Route.Who -> WhoScreen(onDone = { Nav.pop() })
            is Route.Sources -> SourcesScreen(top.channel)
            Route.AddFollow -> AddFollowScreen()
            null -> {}
        }
    }

    reminder?.let { r ->
        ConfirmDialog(
            title = r.title, text = "Börjar nu på ${r.channelName}. Vill du byta kanal?", yes = "Byt kanal", no = "Avfärda",
            onYes = { reminder = null; Library.live?.byKey?.get(r.channelKey)?.let { Actions.playChannel(it) } },
            onNo = { reminder = null },
        )
    }
    ToastHost()
}

@Composable
fun TopBar(@Suppress("UNUSED_PARAMETER") rev: Int) {
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xE607080B), Color.Transparent))).padding(top = 18.dp, bottom = 26.dp, start = 40.dp, end = 40.dp)) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(C.Accent), contentAlignment = Alignment.Center) {
                Text("AIP", color = C.AccentText, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(8.dp))
            Text("AIP TV", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
        Row(Modifier.align(Alignment.Center).clip(RoundedCornerShape(30.dp)).background(Color(0x14FFFFFF)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(Tab.Home, Tab.Live, Tab.Movies, Tab.Series, Tab.Sport, Tab.Darts).forEach { t -> TabItem(t.title, Nav.tab == t) { Nav.tab = t; FocusMemory.tabLast = null } }
            TabIcon(Nav.tab == Tab.Search, { Nav.tab = Tab.Search }) { c -> Icon(Icons.Filled.Search, "Sök", tint = c, modifier = Modifier.size(18.dp)) }
        }
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TabIcon(Nav.tab == Tab.Settings, { Nav.tab = Tab.Settings }) { c -> Icon(Icons.Filled.Settings, "Inställningar", tint = c, modifier = Modifier.size(18.dp)) }
            // Läs profilen här (inte inne i knappen) så att ikonen ritas om direkt när man byter profil.
            val v = Store.viewer
            ProfileButton(v.id, v.name, v.color, v.icon)
        }
    }
}

/** Höjden på mobilens meny längst ner. */
val PhoneNavHeight = 62.dp

/** Mobil: logga till vänster, sök, inställningar och profil till höger (som i Netflix-appen). */
@Composable
private fun PhoneTopBar() {
    Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xE607080B), Color.Transparent)))
        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(C.Accent), contentAlignment = Alignment.Center) {
            Text("AIP", color = C.AccentText, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(8.dp))
        Text("AIP TV", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Spacer(Modifier.weight(1f))
        TabIcon(Nav.tab == Tab.Search, { Nav.tab = Tab.Search }) { c -> Icon(Icons.Filled.Search, "Sök", tint = if (Nav.tab == Tab.Search) C.Text else c, modifier = Modifier.size(22.dp)) }
        TabIcon(Nav.tab == Tab.Settings, { Nav.tab = Tab.Settings }) { c -> Icon(Icons.Filled.Settings, "Inställningar", tint = if (Nav.tab == Tab.Settings) C.Text else c, modifier = Modifier.size(22.dp)) }
        val v = Store.viewer
        Focusable(onClick = { Nav.push(Route.Who) }, shape = CircleShape, border = false) { _ ->
            Box(Modifier.padding(6.dp)) { ProfileAvatar(v.name, v.color, v.icon, 30.dp) }
        }
    }
}

/** Mobil: flikarna som ikoner med text längst ner, nåbara med tummen. */
@Composable
private fun PhoneBottomBar(modifier: Modifier = Modifier) {
    val items = listOf(Tab.Home to Icons.Filled.Home, Tab.Live to Icons.Filled.LiveTv, Tab.Movies to Icons.Filled.Movie,
        Tab.Series to Icons.Filled.VideoLibrary, Tab.Sport to Icons.Filled.SportsSoccer, Tab.Darts to Icons.Filled.TrackChanges)
    Column(modifier.fillMaxWidth().background(Color(0xF70B0D12))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.Line))
        Row(Modifier.fillMaxWidth().height(PhoneNavHeight - 1.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEach { (t, icon) -> BottomItem(t.title, icon, Nav.tab == t, Modifier.weight(1f)) { Nav.tab = t; FocusMemory.tabLast = null } }
        }
    }
}

@Composable
private fun BottomItem(text: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Focusable(onClick = onClick, modifier = modifier.fillMaxHeight(), shape = RoundedCornerShape(12.dp), scale = 1f, border = false) { _ ->
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = if (selected) C.Text else C.Faint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(3.dp))
            Text(text, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) C.Text else C.Faint, maxLines = 1)
        }
    }
}

@Composable
private fun TabItem(text: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(onClick = onClick, shape = RoundedCornerShape(24.dp), scale = 1.05f, border = false,
        bg = if (selected) C.Text.copy(alpha = 0.18f) else Color.Transparent, focusedBg = C.Text, focusDown = TopBarDown.target) { f ->
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 7.dp), fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (f) Color(0xFF0A0B0F) else if (selected) C.Text else C.Muted)
    }
}

@Composable
private fun TabIcon(selected: Boolean, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    Focusable(onClick = onClick, shape = RoundedCornerShape(24.dp), scale = 1.08f, border = false,
        bg = if (selected) C.Text.copy(alpha = 0.18f) else Color.Transparent, focusedBg = C.Text, focusDown = TopBarDown.target) { f ->
        Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) { icon(if (f) Color(0xFF0A0B0F) else C.Muted) }
    }
}

@Composable
private fun ProfileButton(@Suppress("UNUSED_PARAMETER") id: String, name: String, color: Int, icon: String) {
    Focusable(onClick = { Nav.push(Route.Who) }, shape = RoundedCornerShape(24.dp), scale = 1.06f, border = false,
        bg = Color.Transparent, focusedBg = C.Text, focusDown = TopBarDown.target) { f ->
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(name, color, icon, 30.dp)
            Spacer(Modifier.width(8.dp))
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = if (f) Color(0xFF0A0B0F) else C.Muted)
        }
    }
}

/** Profilens rund-ikon: vald symbol (emoji) eller första bokstaven, på profilens färg. */
@Composable
fun ProfileAvatar(name: String, color: Int, icon: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(viewerColor(color)), contentAlignment = Alignment.Center) {
        if (icon.isNotBlank()) Text(icon, fontSize = (size.value * 0.5f).sp)
        else Text(name.take(1).uppercase(), fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
}

/** Symboler man kan välja som profilbild. */
val ProfileIcons = listOf("", "😀", "😎", "🦊", "🐼", "🐱", "🐶", "🦁", "🐸", "🦄", "🚀", "⚽", "🏒", "🎮", "🎬", "⭐")

fun viewerColor(i: Int): Color = listOf(Color(0xFF3A6EA5), Color(0xFFB4547A), Color(0xFF3F8F6B), Color(0xFFC9852A), Color(0xFF6B4FB0), Color(0xFF8E5A4F))[((i % 6) + 6) % 6]

@Composable
fun ConfirmDialog(title: String, text: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    val fr = remember { FocusRequester() }
    Dialog(onDismissRequest = onNo, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(max = 520.dp).clip(RoundedCornerShape(20.dp)).background(C.Panel).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = C.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(yes, onYes, primary = true, focusRequester = fr)
                PillButton(no, onNo)
            }
        }
    }
    LaunchedEffect(Unit) { delay(100); try { fr.requestFocus() } catch (_: Exception) {} }
}

/** Korta meddelanden nere till vänster. */
object Toast {
    var text by mutableStateOf<String?>(null)
    private var seq = 0
    var shownSeq by mutableStateOf(0)
    fun show(t: String) { text = t; seq++; shownSeq = seq }
}

@Composable
fun ToastHost() {
    val t = Toast.text
    val seq = Toast.shownSeq
    LaunchedEffect(seq) { if (t != null) { delay(3000); if (Toast.shownSeq == seq) Toast.text = null } }
    if (t != null) Box(Modifier.fillMaxSize().padding(36.dp), contentAlignment = Alignment.BottomStart) {
        Text(t, Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xF21E222E)).padding(horizontal = 18.dp, vertical = 12.dp), fontWeight = FontWeight.SemiBold)
    }
}
