package se.aiptv.tv.ui.screens

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import se.aiptv.tv.ui.TopBarDown
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.aiptv.tv.BuildConfig
import se.aiptv.tv.data.Account
import se.aiptv.tv.data.Channel
import se.aiptv.tv.data.Dedupe
import se.aiptv.tv.data.Library
import se.aiptv.tv.data.Net
import se.aiptv.tv.data.PhoneForm
import se.aiptv.tv.data.PhoneLogin
import se.aiptv.tv.data.Sports
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.Updater
import se.aiptv.tv.data.Viewer
import se.aiptv.tv.data.Xtream
import se.aiptv.tv.player.Actions
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Session
import se.aiptv.tv.ui.Toast
import se.aiptv.tv.ui.components.Chip
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.components.Placeholder
import se.aiptv.tv.ui.components.PosterCard
import se.aiptv.tv.ui.components.RowTitle
import se.aiptv.tv.ui.components.WideCard
import se.aiptv.tv.ui.viewerColor

// ---------------------------------------------------------------------------------------------
// Textfält som fungerar med TV:ns skärmtangentbord.
// ---------------------------------------------------------------------------------------------
@Composable
fun TvTextField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, password: Boolean = false,
                number: Boolean = false, fr: FocusRequester? = null) {
    var focused by remember { mutableStateOf(false) }
    // Lösenord kan visas i klartext – då syns det också i mobilens Google TV-app när man skriver där.
    var shown by remember { mutableStateOf(false) }
    val masked = password && !shown
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = C.Muted, modifier = Modifier.padding(bottom = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = C.Text, fontSize = 16.sp),
                cursorBrush = SolidColor(C.Accent),
                visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
                // Vanlig text (inte webbadress-typ) för allt som inte är dolt – annars kan Google TV-appen visa fälten som lösenord.
                keyboardOptions = KeyboardOptions(
                    keyboardType = when { number && masked -> KeyboardType.NumberPassword; number -> KeyboardType.Number; masked -> KeyboardType.Password; else -> KeyboardType.Text },
                    capitalization = KeyboardCapitalization.None, autoCorrect = false,
                ),
                modifier = Modifier.weight(1f)
                    .then(if (fr != null) Modifier.focusRequester(fr) else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .clip(RoundedCornerShape(10.dp)).background(C.Panel2)
                    .border(2.dp, if (focused) C.Text else Color.Transparent, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            )
            if (password) PillButton(if (shown) "Dölj" else "Visa", { shown = !shown })
        }
    }
}

/**
 * Plockar ut server, användarnamn och lösenord ur en M3U-/Xtream-länk, t.ex.
 * http://server.com:8080/get.php?username=ABC&password=123&type=m3u_plus
 */
fun parseXtreamLink(link: String): Triple<String, String, String>? = try {
    val u = android.net.Uri.parse(link.trim())
    val user = u.getQueryParameter("username"); val pass = u.getQueryParameter("password")
    if (u.scheme == null || u.host == null || user.isNullOrBlank() || pass.isNullOrBlank()) null
    else Triple(u.scheme + "://" + u.host + (if (u.port > 0) ":" + u.port else ""), user, pass)
} catch (_: Exception) { null }

// ---------------------------------------------------------------------------------------------
// Sök
// ---------------------------------------------------------------------------------------------
object SearchUi { var q by mutableStateOf("") }

@Composable
fun SearchScreen() {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }
    var debounced by remember { mutableStateOf(SearchUi.q) }
    LaunchedEffect(SearchUi.q) { delay(300); debounced = SearchUi.q }
    val res by produceState(Library.SearchResult(emptyList(), emptyList(), emptyList()), debounced, Library.live, Library.vod, Library.series) {
        value = withContext(Dispatchers.Default) { Library.search(debounced) }
    }
    DisposableEffect(Unit) { TopBarDown.target = fr; onDispose { if (TopBarDown.target === fr) TopBarDown.target = null } }
    Column(Modifier.fillMaxSize().padding(top = 92.dp)) {
        TvTextField(SearchUi.q, { SearchUi.q = it }, "Sök kanal, film eller serie (letar i alla länder)", Modifier.padding(horizontal = 48.dp).widthIn(max = 600.dp), fr = fr)
        Spacer(Modifier.height(18.dp))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        if (debounced.isNotBlank() && res.channels.isEmpty() && res.vods.isEmpty() && res.series.isEmpty()) item { Placeholder("Inga träffar på ”$debounced”.") }
        if (res.channels.isNotEmpty()) item {
            RowTitle("Kanaler (${res.channels.size})")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(res.channels, key = { it.key }) { ch ->
                    WideCard(ch.name, ch.logo, { Actions.playChannel(ch) }, width = 180.dp, imageFit = ContentScale.Fit, subtitle = Dedupe.badge(ch), onLongClick = { Nav.push(se.aiptv.tv.ui.Route.Sources(ch)) })
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (res.vods.isNotEmpty()) item {
            RowTitle("Filmer (${res.vods.size})")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(res.vods, key = { it.id }) { v -> PosterCard(v.name, v.logo, { Nav.push(se.aiptv.tv.ui.Route.MovieDetail(v)) }, subtitle = v.year) }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (res.series.isNotEmpty()) item {
            RowTitle("Serier (${res.series.size})")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(res.series, key = { it.id }) { s -> PosterCard(s.name, s.cover, { Nav.push(se.aiptv.tv.ui.Route.SeriesDetail(s)) }, subtitle = s.year) }
            }
        }
    }
    }
}

// ---------------------------------------------------------------------------------------------
// Logga in: QR-kod för mobilen, eller skriv in med fjärrkontrollen.
// ---------------------------------------------------------------------------------------------
@Composable
fun LoginScreen(first: Boolean) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    val a0 = Store.account
    var server by remember { mutableStateOf(a0?.server ?: "") }
    var user by remember { mutableStateOf(a0?.user ?: "") }
    var pass by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }

    suspend fun submit(f: PhoneForm): String {
        if (f.tmdb.isNotBlank() || f.sports.isNotBlank() || (Store.settings.tmdbKey.isNotBlank() && f.tmdb.isBlank())) Store.edit {
            settings.tmdbKey = f.tmdb; settings.sportsKey = f.sports
        }
        val old = Store.account
        val p = if (f.pass.isBlank() && old != null) old.pass else f.pass
        // "exempel.com:8080" utan http:// fungerar också.
        val srv = f.server.trim().trimEnd('/').let { if (it.isNotEmpty() && "://" !in it) "http://$it" else it }
        if (f.server.isBlank() || f.user.isBlank() || p.isBlank()) {
            if (old != null) { status = "Nycklarna är sparade."; return "Nycklarna är sparade." }
            status = "Fyll i server, användarnamn och lösenord."; return status
        }
        status = "Testar inloggningen…"
        val acc = Account(old?.id ?: ("a" + System.currentTimeMillis().toString(36)), "Mitt konto", srv, f.user.trim(), p)
        return try {
            val info = Xtream.accountInfo(acc)
            if (!info.ok) { status = info.message; return "Inloggningen misslyckades: ${info.message}" }
            val changed = old == null || old.server != acc.server || old.user != acc.user
            Store.edit { accounts.removeAll { it.id == acc.id }; accounts.add(acc); activeAccount = acc.id }
            if (changed) { Library.clear(); scope.launch { Library.loadAll(force = true) } }
            status = "Klart!"
            if (!first) Nav.pop()
            "Klart! Titta på TV:n."
        } catch (e: Exception) { status = "Kunde inte nå servern: ${e.message}"; "Kunde inte nå servern: ${e.message}" }
    }

    DisposableEffect(Unit) {
        url = PhoneLogin.start(scope) { f -> submit(f) }
        onDispose { PhoneLogin.stop() }
    }
    val qr = remember(url) { url?.let { PhoneLogin.qr(it).asImageBitmap() } }
    val fr = remember { FocusRequester() }
    LaunchedEffect(manual) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }

    Box(Modifier.fillMaxSize().background(C.Bg), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(if (manual) 560.dp else 380.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.Accent), contentAlignment = Alignment.Center) {
                        Text("AIP", color = C.AccentText, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(if (first) "Välkommen till AIP TV" else "Konto och nycklar", style = MaterialTheme.typography.headlineLarge)
                }
                if (!manual) {
                    Text("1. Anslut mobilen till samma wifi som TV:n.\n2. Skanna QR-koden med mobilens kamera.\n3. Fyll i ditt IPTV-konto och tryck Skicka.",
                        style = MaterialTheme.typography.bodyLarge, color = C.Muted)
                    Text("Öppnas inte sidan? Jobb- och gästnät stoppar ofta mobilen från att nå TV:n. Välj då Skriv in nedan – du kan skriva med Google TV-appen i mobilen.",
                        fontSize = 13.sp, color = C.Faint)
                    if (BuildConfig.TMDB_KEY.isBlank() || BuildConfig.SPORTS_KEY.isBlank())
                        Text("Valfritt på samma sida: TMDB-nyckel (affischer, skådespelare) och sport-nyckel (tabeller).", fontSize = 13.sp, color = C.Faint)
                    if (url != null) Text("Eller skriv adressen i mobilens webbläsare: " + url!!, fontSize = 13.sp, color = C.Faint)
                    PillButton("Skriv in (fjärrkontroll eller Google TV-appen)", { manual = true }, focusRequester = fr)
                    if (!first) PillButton("Tillbaka", { Nav.pop() })
                } else {
                    TvTextField(link, { v ->
                        link = v
                        parseXtreamLink(v)?.let { (sv, us, pw) -> server = sv; user = us; pass = pw; status = "Länken lästes in – tryck Logga in." }
                    }, "Enklast: klistra in hela M3U-länken från leverantören (get.php?username=…&password=…)", fr = fr)
                    Text("…eller fyll i fälten var för sig:", fontSize = 12.sp, color = C.Faint)
                    TvTextField(server, { server = it }, "Server-adress (t.ex. http://exempel.com:8080)")
                    TvTextField(user, { user = it }, "Användarnamn")
                    TvTextField(pass, { pass = it }, if (a0 != null) "Lösenord (tomt = oförändrat)" else "Lösenord", password = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Logga in", { scope.launch { submit(PhoneForm(server.trim(), user.trim(), pass, Store.settings.tmdbKey, Store.settings.sportsKey)) } }, primary = true)
                        PillButton("Visa QR-kod", { manual = false })
                    }
                }
                if (status.isNotBlank()) Text(status, color = if (status.startsWith("Klart")) C.Ok else C.Accent, fontWeight = FontWeight.SemiBold)
            }
            if (!manual) Box(Modifier.size(260.dp).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(14.dp), contentAlignment = Alignment.Center) {
                if (qr != null) Image(qr, "QR-kod", Modifier.fillMaxSize())
                else Text("Ingen wifi-anslutning hittades", color = Color.Black)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Vem tittar? Profiler, med PIN för att lämna barnprofilen.
// ---------------------------------------------------------------------------------------------
@Composable
fun WhoScreen(onDone: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    var askPinFor by remember { mutableStateOf<Viewer?>(null) }
    var pin by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newKids by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(askPinFor, editing) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }

    fun choose(v: Viewer) {
        val cur = Store.viewer
        if (cur.kids && !v.kids && Store.settings.pin.isNotBlank() && v.id != cur.id) { askPinFor = v; pin = ""; return }
        Store.edit { activeViewer = v.id }
        onDone()
    }

    Box(Modifier.fillMaxSize().background(C.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
            Text("Vem tittar?", style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp))
            when {
                askPinFor != null -> Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvTextField(pin, { pin = it.filter { c -> c.isDigit() }.take(6) }, "PIN-kod för att lämna barnprofilen", password = true, number = true, fr = fr)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("OK", {
                            if (pin == Store.settings.pin) { val v = askPinFor!!; askPinFor = null; Store.edit { activeViewer = v.id }; onDone() }
                            else Toast.show("Fel PIN-kod")
                        }, primary = true)
                        PillButton("Avbryt", { askPinFor = null })
                    }
                }
                editing -> Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvTextField(newName, { newName = it.take(20) }, "Namn", fr = fr)
                    Chip(if (newKids) "✓ Barnprofil (döljer vuxenkategorier)" else "Barnprofil (döljer vuxenkategorier)", newKids, { newKids = !newKids })
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Lägg till", {
                            if (newName.isNotBlank()) Store.edit { viewers.add(Viewer("v" + System.currentTimeMillis().toString(36), newName.trim(), newKids, viewers.size)) }
                            editing = false; newName = ""; newKids = false
                        }, primary = true)
                        PillButton("Avbryt", { editing = false })
                    }
                    Text("Sätt en PIN-kod under Inställningar för att barnen inte ska kunna byta profil själva.", fontSize = 12.sp, color = C.Faint)
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Store.state.viewers.forEachIndexed { i, v ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Focusable(onClick = { choose(v) }, shape = CircleShape, scale = 1.1f, focusRequester = if (v.id == Store.viewer.id) fr else null,
                                onLongClick = { if (Store.state.viewers.size > 1 && v.id != Store.viewer.id) { Store.edit { viewers.removeAll { it.id == v.id } }; Toast.show("${v.name} borttagen") } }) {
                                Box(Modifier.size(104.dp).background(viewerColor(v.color)), contentAlignment = Alignment.Center) {
                                    Text(v.name.take(1).uppercase(), fontSize = 40.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(v.name, fontWeight = FontWeight.SemiBold)
                            if (v.kids) Text("Barn", fontSize = 12.sp, color = C.Muted)
                        }
                        if (i == Store.state.viewers.lastIndex) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Focusable(onClick = { editing = true }, shape = CircleShape, scale = 1.1f) {
                                Box(Modifier.size(104.dp).background(C.Glass), contentAlignment = Alignment.Center) { Text("+", fontSize = 44.sp, color = C.Muted) }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Ny profil", color = C.Muted)
                        }
                    }
                }
            }
            if (!editing && askPinFor == null) Text("Håll in OK på en profil för att ta bort den.", fontSize = 12.sp, color = C.Faint)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Källväljare för ihopslagna kanaler.
// ---------------------------------------------------------------------------------------------
@Composable
fun SourcesScreen(ch: Channel) {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val vars = Dedupe.ordered(ch)
    val pref = Store.d.srcPref[ch.key]
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0xCC04050A)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(640.dp).clip(RoundedCornerShape(24.dp)).background(C.Panel).padding(28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp, 40.dp)) { if (!ch.logo.isNullOrBlank()) AsyncImage(ch.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(ch.name, style = MaterialTheme.typography.headlineMedium)
                    Text("${vars.size} källor · slogs ihop till en kanal", color = C.Muted, fontSize = 13.sp)
                }
            }
            Text("Appen spelar alltid den bästa källan och byter själv till nästa om den strejkar. Väljer du en källa här kommer appen ihåg det.",
                fontSize = 13.sp, color = C.Muted)
            vars.forEachIndexed { i, v ->
                val st = Store.state.srcStats[v.id.toString()]
                val lv = Dedupe.effLevel(v)
                val bits = mutableListOf<String>()
                if (st != null && st.h > 0) bits += "uppmätt ${st.h}p"
                if (v.q.fps) bits += "50 fps"
                val recentFails = st != null && st.fails > 0 && System.currentTimeMillis() - st.at < 3 * 86_400_000L
                Focusable(onClick = { Store.edit { Store.d.srcPref[ch.key] = v.id.toString() }; Nav.pop(); Actions.playChannel(ch, v.id.toString()) },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), scale = 1.02f, focusRequester = if (i == 0) fr else null,
                    bg = if (pref == v.id.toString()) Color(0x26F5A524) else C.Panel2, focusedBg = Color(0xFF2A3140)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Dedupe.Q_LABEL[lv] ?: "HD", Modifier.width(54.dp).clip(RoundedCornerShape(6.dp)).background(if (i == 0) C.Accent else C.Glass).padding(vertical = 4.dp),
                            color = if (i == 0) C.AccentText else C.Text, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(v.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val info = bits.joinToString(" · ")
                            if (recentFails) Text("Krånglade ${st!!.fails} gånger nyligen – används sist", fontSize = 12.sp, color = C.Bad)
                            else if (info.isNotBlank()) Text(info, fontSize = 12.sp, color = C.Muted)
                        }
                        Text(if (pref == v.id.toString()) "Ditt val" else if (i == 0 && pref == null) "Automatiskt" else "Reserv $i", fontSize = 12.sp, color = if (i == 0) C.Ok else C.Muted)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pref != null) PillButton("Välj automatiskt igen", { Store.edit { Store.d.srcPref.remove(ch.key) }; Nav.pop(); Actions.playChannel(ch) }, primary = true)
                PillButton("Stäng", { Nav.pop() })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Inställningar
// ---------------------------------------------------------------------------------------------
@Composable
fun SettingsScreen() {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    val s = Store.settings
    val scope = rememberCoroutineScope()
    var pinEdit by remember { mutableStateOf(false) }
    var pinVal by remember { mutableStateOf("") }
    var langs by remember { mutableStateOf(s.subLangs) }
    var order by remember { mutableStateOf(s.catOrder) }

    @Composable
    fun Group(title: String, content: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Panel).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 18.sp)); content()
        }
    }
    @Composable
    fun Choice(label: String, options: List<Pair<String, String>>, current: String, set: (String) -> Unit) {
        Text(label, fontSize = 13.sp, color = C.Muted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(options) { (k, t) -> Chip(t, current == k, { set(k) }) } }
    }

    // "Ner" från menyraden går till första knappen (som ligger utanför listan så att den alltid finns).
    val firstFr = remember { FocusRequester() }
    DisposableEffect(Unit) { TopBarDown.target = firstFr; onDispose { if (TopBarDown.target === firstFr) TopBarDown.target = null } }

    Column(Modifier.fillMaxSize().padding(top = 92.dp)) {
        Column(Modifier.padding(start = 48.dp, end = 48.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Inställningar", style = MaterialTheme.typography.headlineLarge)
            Group("Konto") {
                val a = Store.account
                Text(if (a != null) "${Xtream.base(a)} · ${a.user}" else "Inget konto", color = C.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Logga in med mobilen (konto och nycklar)", { Nav.push(se.aiptv.tv.ui.Route.Login) }, primary = true, focusRequester = firstFr)
                    PillButton("Profiler", { Nav.push(se.aiptv.tv.ui.Route.Who) })
                }
                fun keyState(own: String, built: String) = if (own.isNotBlank()) "egen" else if (built.isNotBlank()) "inbyggd" else "saknas"
                Text("TMDB-nyckel: " + keyState(s.tmdbKey, BuildConfig.TMDB_KEY) + "   ·   Sport-nyckel: " + keyState(s.sportsKey, BuildConfig.SPORTS_KEY), fontSize = 13.sp, color = C.Faint)
            }
        }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 48.dp, end = 48.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Group("Undertexter") {
                Choice("Undertexter som följer med strömmen", listOf("auto" to "Visa på mitt språk (som på TV:n)", "off" to "Av som standard"), s.subMode) { v -> Store.edit { settings.subMode = v } }
                TvTextField(langs, { langs = it }, "Språk i prioritetsordning (t.ex. sv,en)", Modifier.widthIn(max = 360.dp))
                PillButton("Spara språk", { Store.edit { settings.subLangs = langs.replace(" ", "").lowercase().ifBlank { "sv,en" } }; Toast.show("Sparat") })
            }
        }
        item {
            Group("Kanaler och kategorier") {
                Choice("Kategorier i Live-TV (sök letar alltid i alla)", listOf("on" to "Bara Sverige", "off" to "Alla länder"), if (s.liveSweOnly) "on" else "off") { v ->
                    Store.edit { settings.liveSweOnly = v == "on" }; LiveUi.cat = "all"
                }
                Choice("Dubbletter av samma kanal", listOf("on" to "Slå ihop och välj bästa kvalitet", "off" to "Visa alla separat"), if (s.mergeDupes) "on" else "off") { v ->
                    Store.edit { settings.mergeDupes = v == "on" }; scope.launch { Library.reloadLive() }
                }
                Choice("Högsta kvalitet att välja automatiskt", listOf("0" to "Ingen gräns", "3" to "Max FHD", "2" to "Max HD (svagt nät)"), s.maxQ.toString()) { v -> Store.edit { settings.maxQ = v.toInt() } }
                Choice("Buffert för live-TV", listOf("1000" to "Kort 1 s", "1500" to "Normal 1,5 s", "3000" to "Lång 3 s", "5000" to "Extra lång 5 s"), s.liveCaching.toString()) { v -> Store.edit { settings.liveCaching = v.toInt() } }
                TvTextField(order, { order = it }, "Kategoriordning (prefix, först till vänster)", Modifier.widthIn(max = 460.dp))
                PillButton("Spara ordning", { Store.edit { settings.catOrder = order.replace(" ", "").uppercase() }; scope.launch { Library.loadAll() }; Toast.show("Kategorierna sorteras om") })
            }
        }
        item {
            Group("Uppspelning och sport") {
                Choice("Nästa avsnitt", listOf("on" to "Spela automatiskt", "off" to "Fråga inte"), if (s.autoNext) "on" else "off") { v -> Store.edit { settings.autoNext = v == "on" } }
                Choice("Sändningar för det du följer", listOf("on" to "Bara svenska kanaler", "off" to "Alla länder"), if (s.sportSweOnly) "on" else "off") { v -> Store.edit { settings.sportSweOnly = v == "on" } }
                Choice("Spoilerfritt läge", listOf("off" to "Av", "on" to "På – dölj resultat och tabeller"), if (s.spoilerFree) "on" else "off") { v -> Store.edit { settings.spoilerFree = v == "on" } }
            }
        }
        item {
            Group("Barnprofil") {
                Text(if (s.pin.isBlank()) "Ingen PIN-kod satt – vem som helst kan byta profil." else "PIN-kod är satt.", color = C.Muted, fontSize = 13.sp)
                if (pinEdit) {
                    TvTextField(pinVal, { pinVal = it.filter { c -> c.isDigit() }.take(6) }, "Ny PIN-kod (4–6 siffror, tomt = ingen)", Modifier.widthIn(max = 300.dp), password = true, number = true)
                    PillButton("Spara PIN", { Store.edit { settings.pin = pinVal }; pinEdit = false; pinVal = ""; Toast.show("PIN-koden är sparad") })
                } else PillButton("Ändra PIN-kod", { if (Store.viewer.kids) Toast.show("Byt till en vuxenprofil först") else pinEdit = true })
            }
        }
        item {
            Group("Data och version") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Hämta biblioteket på nytt", { scope.launch { Toast.show("Hämtar från leverantören…"); Library.loadAll(force = true); Toast.show("Biblioteket är uppdaterat") } })
                    PillButton("Sök i programguiden igen", { scope.launch { Sports.refreshBroadcasts(force = true) } })
                    PillButton("Rensa historik", { Store.edit { Store.d.hist.clear(); Store.d.resume.clear(); Store.d.watched.clear() }; Toast.show("Historiken är rensad") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (Updater.enabled) PillButton("Sök efter uppdatering", { scope.launch {
                        if (Updater.check(manual = true) == null) Toast.show("Du har senaste versionen")
                    } })
                    PillButton("Töm cache", { Net.clearCache(); Library.clear(); scope.launch { Library.loadAll() } })
                }
                Text("AIP TV ${BuildConfig.VERSION_NAME}" + if (!Updater.enabled) " · testversion från Android Studio, uppdateras inte automatiskt" else "", fontSize = 12.sp, color = C.Faint)
                Text("Topplistor (TMDB): " + se.aiptv.tv.data.Discover.status, fontSize = 11.sp, color = C.Faint)
                Text("Den här TV:n klarar: " + remember { se.aiptv.tv.player.Decode.summary() }, fontSize = 11.sp, color = C.Faint)
                Text("IMDb-betyg: data från IMDb, för personligt bruk. Beskrivningar och bilder: TMDB. F1: Jolpica. Hockey: SportAPI.ai.", fontSize = 11.sp, color = C.Faint)
            }
        }
    }
    }
}
