package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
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
import se.aiptv.tv.ui.ProfileAvatar
import se.aiptv.tv.ui.ProfileIcons
import androidx.activity.compose.BackHandler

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
    // Söktexten räknas ut i förväg medan man skriver, så att första sökningen inte tar lång tid på TV:n.
    LaunchedEffect(Library.live, Library.vod, Library.series) { withContext(Dispatchers.Default) { Library.warmSearch() } }
    // Resultatet hör ihop med sin sökning: "Inga träffar" visas bara när sökningen verkligen är klar.
    val res by produceState<Pair<String, Library.SearchResult>?>(null, debounced, Library.live, Library.vod, Library.series) {
        val q = debounced
        // Under tre bokstäver blir det för många träffar och onödigt arbete på TV:n – då söks inget.
        if (q.replace(" ", "").length < 3) { value = q to Library.SearchResult(emptyList(), emptyList(), emptyList()); return@produceState }
        val job = coroutineContext[kotlinx.coroutines.Job]
        value = q to withContext(Dispatchers.Default) { Library.search(q) { job?.isActive != false } }
    }
    val done = res?.takeIf { it.first == debounced }?.second
    val shown = (if (debounced.isBlank()) null else done ?: res?.second) ?: Library.SearchResult(emptyList(), emptyList(), emptyList())
    val noLibrary = Library.live == null && Library.vod == null && Library.series == null
    DisposableEffect(Unit) { TopBarDown.target = fr; onDispose { if (TopBarDown.target === fr) TopBarDown.target = null } }
    Column(Modifier.fillMaxSize().padding(top = if (Ui.phone) 64.dp else 92.dp)) {
        TvTextField(SearchUi.q, { SearchUi.q = it }, "Sök kanal, film eller serie (letar i alla länder)", Modifier.padding(horizontal = Ui.edge).widthIn(max = 600.dp), fr = fr)
        Spacer(Modifier.height(18.dp))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        val empty = shown.channels.isEmpty() && shown.vods.isEmpty() && shown.series.isEmpty()
        if (debounced.isNotBlank() && empty) item {
            Placeholder(when {
                debounced.replace(" ", "").length < 3 -> "Skriv minst tre bokstäver."
                noLibrary -> if (Library.loading) "Biblioteket läses in …" else (Library.error ?: "Biblioteket är inte inläst ännu.")
                done == null || SearchUi.q != debounced -> "Söker …"
                else -> "Inga träffar på ”$debounced”."
            })
        }
        if (shown.channels.isNotEmpty()) item {
            RowTitle("Kanaler (${shown.channels.size})")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(shown.channels, key = { it.key }) { ch ->
                    WideCard(ch.name, ch.logo, { Actions.playChannel(ch) }, width = 180.dp, imageFit = ContentScale.Fit, subtitle = Dedupe.badge(ch), onLongClick = { Nav.push(se.aiptv.tv.ui.Route.Sources(ch)) })
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (shown.vods.isNotEmpty()) item {
            RowTitle("Filmer (${shown.vods.size})")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(shown.vods, key = { it.id }) { v -> PosterCard(v.name, v.logo, { Nav.push(se.aiptv.tv.ui.Route.MovieDetail(v)) }, subtitle = v.year) }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (shown.series.isNotEmpty()) item {
            RowTitle("Serier (${shown.series.size})")
            se.aiptv.tv.ui.components.ScrollRow(contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(shown.series, key = { it.id }) { s -> PosterCard(s.name, s.cover, { Nav.push(se.aiptv.tv.ui.Route.SeriesDetail(s)) }, subtitle = s.year) }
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
    // Mobil: skriv in direkt (QR-koden är till för att skriva på mobilen när appen körs på TV:n).
    val phone = Ui.phone
    val typeOnly = phone || se.aiptv.tv.ui.LocalKeyboardFirst.current
    var manual by remember { mutableStateOf(typeOnly) }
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

    Box(Modifier.fillMaxSize().background(C.Bg).padding(horizontal = if (phone) 16.dp else 0.dp), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.widthIn(max = if (manual) 560.dp else 380.dp).fillMaxWidth().heightIn(max = if (phone) 720.dp else 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(C.Accent), contentAlignment = Alignment.Center) {
                        Text("AIP", color = C.AccentText, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(if (first) "Välkommen till AIP TV" else "Konto och nycklar", style = if (phone) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge)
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
                        if (!typeOnly) PillButton("Visa QR-kod", { manual = false })
                        if (typeOnly && !first) PillButton("Tillbaka", { Nav.pop() })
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
// OK = byt profil. Håll in OK (eller "Hantera profiler") = ändra namn, bild, färg, barnprofil eller ta bort.
// ---------------------------------------------------------------------------------------------
@Composable
fun WhoScreen(onDone: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = Store.rev
    var askPinFor by remember { mutableStateOf<Viewer?>(null) }
    var pin by remember { mutableStateOf("") }
    var manage by remember { mutableStateOf(false) }
    // Profilen som redigeras: null = ingen, id "" = ny profil.
    var editId by remember { mutableStateOf<String?>(null) }
    var eName by remember { mutableStateOf("") }
    var eKids by remember { mutableStateOf(false) }
    var eColor by remember { mutableStateOf(0) }
    var eIcon by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(askPinFor, editId, manage) { delay(150); try { fr.requestFocus() } catch (_: Exception) {} }

    // Från en barnprofil med PIN-kod går det inte att ändra profiler (då kunde barnen göra sig själva vuxna).
    val locked = Store.viewer.kids && Store.settings.pin.isNotBlank()

    fun switchTo(v: Viewer) {
        val changed = v.id != Store.viewer.id
        Store.switchViewer(v.id)
        if (changed) {
            // Ny profil = ny startsida, precis som när appen startar.
            Nav.tab = se.aiptv.tv.ui.Tab.Home
            se.aiptv.tv.ui.components.FocusMemory.tabLast = null
            Toast.show("Hej ${v.name}!")
        }
        onDone()
    }

    fun choose(v: Viewer) {
        val cur = Store.viewer
        if (cur.kids && !v.kids && Store.settings.pin.isNotBlank() && v.id != cur.id) { askPinFor = v; pin = ""; return }
        switchTo(v)
    }

    fun startEdit(v: Viewer?) {
        if (locked) { Toast.show("Byt till en vuxenprofil för att ändra profiler"); return }
        editId = v?.id ?: ""
        eName = v?.name ?: ""; eKids = v?.kids ?: false; eColor = v?.color ?: Store.freeColor(); eIcon = v?.icon ?: ""
    }

    fun save() {
        val name = eName.trim()
        if (name.isBlank()) { Toast.show("Skriv ett namn"); return }
        val id = editId ?: return
        Store.edit {
            if (id.isEmpty()) viewers.add(Viewer("v" + System.currentTimeMillis().toString(36), name, eKids, eColor, eIcon))
            else {
                val i = viewers.indexOfFirst { it.id == id }
                if (i >= 0) viewers[i] = viewers[i].copy(name = name, kids = eKids, color = eColor, icon = eIcon)
            }
        }
        Toast.show(if (id.isEmpty()) "$name tillagd" else "$name sparad")
        editId = null
    }

    BackHandler(enabled = editId != null || askPinFor != null || manage) {
        when {
            confirmDelete -> confirmDelete = false
            editId != null -> editId = null
            askPinFor != null -> askPinFor = null
            else -> manage = false
        }
    }

    Box(Modifier.fillMaxSize().background(C.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
            Text(when { editId == "" -> "Ny profil"; editId != null -> "Ändra profil"; manage -> "Hantera profiler"; else -> "Vem tittar?" },
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp))
            when {
                askPinFor != null -> Column(Modifier.widthIn(max = 320.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvTextField(pin, { pin = it.filter { c -> c.isDigit() }.take(6) }, "PIN-kod för att lämna barnprofilen", password = true, number = true, fr = fr)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("OK", {
                            if (pin == Store.settings.pin) { val v = askPinFor!!; askPinFor = null; switchTo(v) }
                            else Toast.show("Fel PIN-kod")
                        }, primary = true)
                        PillButton("Avbryt", { askPinFor = null })
                    }
                }
                editId != null -> Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.Top) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ProfileAvatar(eName.ifBlank { "?" }, eColor, eIcon, 120.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(eName.ifBlank { " " }, fontWeight = FontWeight.SemiBold)
                        if (eKids) Text("Barn", fontSize = 12.sp, color = C.Muted)
                    }
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvTextField(eName, { eName = it.take(20) }, "Namn", fr = fr)
                        Text("Bild", fontSize = 12.sp, color = C.Muted)
                        se.aiptv.tv.ui.components.ScrollRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
                            items(ProfileIcons) { ic ->
                                Focusable(onClick = { eIcon = ic }, shape = CircleShape, scale = 1.15f) {
                                    Box(Modifier.size(44.dp).then(if (ic == eIcon) Modifier.border(2.dp, C.Text, CircleShape) else Modifier)) {
                                        ProfileAvatar(eName.ifBlank { "?" }, eColor, ic, 44.dp)
                                    }
                                }
                            }
                        }
                        Text("Färg", fontSize = 12.sp, color = C.Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(4.dp)) {
                            (0 until 6).forEach { c ->
                                Focusable(onClick = { eColor = c }, shape = CircleShape, scale = 1.15f) {
                                    Box(Modifier.size(36.dp).background(viewerColor(c)).then(if (c == eColor % 6) Modifier.border(3.dp, C.Text, CircleShape) else Modifier),
                                        contentAlignment = Alignment.Center) { if (c == eColor % 6) Text("✓", fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                        Chip(if (eKids) "✓ Barnprofil (döljer vuxenkategorier)" else "Barnprofil (döljer vuxenkategorier)", eKids, { eKids = !eKids })
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton(if (editId == "") "Lägg till" else "Spara", { save() }, primary = true)
                            PillButton("Avbryt", { editId = null })
                            val canDelete = editId != "" && editId != Store.viewer.id && Store.state.viewers.size > 1
                            if (canDelete) PillButton("Ta bort profil", { confirmDelete = true })
                        }
                        if (editId == Store.viewer.id && Store.state.viewers.size > 1) Text("Byt till en annan profil för att ta bort den här.", fontSize = 12.sp, color = C.Faint)
                        if (eKids && Store.settings.pin.isBlank()) Text("Sätt en PIN-kod under Inställningar för att barnen inte ska kunna byta profil själva.", fontSize = 12.sp, color = C.Faint)
                    }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Store.state.viewers.forEachIndexed { i, v ->
                        val active = v.id == Store.viewer.id
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Focusable(onClick = { if (manage) startEdit(v) else choose(v) }, shape = CircleShape, scale = 1.1f, focusRequester = if (active) fr else null,
                                onLongClick = { startEdit(v) }) {
                                Box(contentAlignment = Alignment.Center) {
                                    ProfileAvatar(v.name, v.color, v.icon, 104.dp)
                                    if (manage) Box(Modifier.size(104.dp).background(Color(0x99000000)), contentAlignment = Alignment.Center) { Text("✎", fontSize = 36.sp) }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(v.name, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold, color = if (active) C.Text else C.Muted)
                            Text(listOfNotNull(if (active && !manage) "Tittar nu" else null, if (v.kids) "Barn" else null).joinToString(" · ").ifEmpty { " " },
                                fontSize = 12.sp, color = C.Muted)
                        }
                        if (i == Store.state.viewers.lastIndex && !locked) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Focusable(onClick = { startEdit(null) }, shape = CircleShape, scale = 1.1f) {
                                Box(Modifier.size(104.dp).background(C.Glass), contentAlignment = Alignment.Center) { Text("+", fontSize = 44.sp, color = C.Muted) }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Ny profil", color = C.Muted)
                        }
                    }
                }
            }
            if (editId == null && askPinFor == null && !locked) {
                if (manage) PillButton("Klar", { manage = false }, primary = true)
                else PillButton("Hantera profiler", { manage = true })
            }
        }
    }

    if (confirmDelete) {
        val v = Store.state.viewers.firstOrNull { it.id == editId }
        if (v == null) confirmDelete = false
        else se.aiptv.tv.ui.ConfirmDialog(
            title = "Ta bort ${v.name}?", text = "Profilens favoriter, Fortsätt titta och historik försvinner.", yes = "Ta bort", no = "Avbryt",
            onYes = { confirmDelete = false; editId = null; Store.removeViewer(v.id); Toast.show("${v.name} borttagen") },
            onNo = { confirmDelete = false },
        )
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
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.Panel).padding(28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        se.aiptv.tv.ui.components.ScrollRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(options) { (k, t) -> Chip(t, current == k, { set(k) }) } }
    }

    // "Ner" från menyraden går till första knappen (som ligger utanför listan så att den alltid finns).
    val firstFr = remember { FocusRequester() }
    DisposableEffect(Unit) { TopBarDown.target = firstFr; onDispose { if (TopBarDown.target === firstFr) TopBarDown.target = null } }

    Column(Modifier.fillMaxSize().padding(top = if (Ui.phone) 64.dp else 92.dp)) {
        Column(Modifier.padding(start = Ui.edge, end = Ui.edge, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Inställningar", style = MaterialTheme.typography.headlineLarge)
            Group("Konto") {
                val a = Store.account
                Text(if (a != null) "${Xtream.base(a)} · ${a.user}" else "Inget konto", color = C.Muted)
                se.aiptv.tv.ui.components.ButtonRow {
                    PillButton("Logga in med mobilen (konto och nycklar)", { Nav.push(se.aiptv.tv.ui.Route.Login) }, primary = true, focusRequester = firstFr)
                    PillButton("Profiler", { Nav.push(se.aiptv.tv.ui.Route.Who) })
                }
                fun keyState(own: String, built: String) = if (own.isNotBlank()) "egen" else if (built.isNotBlank()) "inbyggd" else "saknas"
                Text("TMDB-nyckel: " + keyState(s.tmdbKey, BuildConfig.TMDB_KEY) + "   ·   Sport-nyckel: " + keyState(s.sportsKey, BuildConfig.SPORTS_KEY), fontSize = 13.sp, color = C.Faint)
            }
        }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Ui.edge, end = Ui.edge, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                // Live kommer i realtid, så bufferten byggs bara upp vid start: längre buffert = längre start och mer efter direkt, men tål avbrott.
                Choice("Buffert för live-TV (längre tål korta avbrott, t.ex. satellit)", listOf("1000" to "Kort 1 s", "1500" to "Normal 1,5 s", "3000" to "Lång 3 s", "5000" to "Extra lång 5 s", "10000" to "Ostabilt nät 10 s", "20000" to "Satellit 20 s"), s.liveCaching.toString()) { v -> Store.edit { settings.liveCaching = v.toInt() } }
                Choice("Film och serier på långsamt nät (satellit)", listOf("on" to "Hämta över flera anslutningar", "off" to "En anslutning"), if (s.multiConn) "on" else "off") { v -> Store.edit { settings.multiConn = v == "on" } }
                TvTextField(order, { order = it }, "Kategoriordning (prefix, först till vänster)", Modifier.widthIn(max = 460.dp))
                PillButton("Spara ordning", { Store.edit { settings.catOrder = order.replace(" ", "").uppercase() }; scope.launch { Library.loadAll() }; Toast.show("Kategorierna sorteras om") })
            }
        }
        item {
            Group("Uppspelning och sport") {
                if (!Ui.desktop) {
                    Choice("Spelare (test)", listOf("vlc" to "VLC", "exo" to "ExoPlayer, med VLC som reserv"), s.player) { v -> Store.edit { settings.player = v } }
                    if (se.aiptv.tv.player.Player.starts.isNotEmpty())
                        Text("Tid från tryck till bild, senast först: " + se.aiptv.tv.player.Player.starts.joinToString(" · "), fontSize = 12.sp, color = C.Faint)
                }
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
                se.aiptv.tv.ui.components.ButtonRow {
                    PillButton("Hämta biblioteket på nytt", { scope.launch { Toast.show("Hämtar från leverantören…"); Library.loadAll(force = true); Toast.show("Biblioteket är uppdaterat") } })
                    PillButton("Sök i programguiden igen", { scope.launch { Sports.refreshBroadcasts(force = true) } })
                    PillButton("Rensa historik", { Store.edit { Store.d.hist.clear(); Store.d.resume.clear(); Store.d.watched.clear() }; Toast.show("Historiken är rensad") })
                }
                se.aiptv.tv.ui.components.ButtonRow {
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
