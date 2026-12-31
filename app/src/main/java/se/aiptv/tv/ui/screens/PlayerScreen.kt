package se.aiptv.tv.ui.screens

import se.aiptv.tv.ui.Ui
import se.aiptv.tv.player.niceTrackName
import androidx.compose.foundation.lazy.itemsIndexed
import se.aiptv.tv.data.MetaRepo
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.ImageVector
import se.aiptv.tv.player.PlayRequest
import android.view.KeyEvent as AKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.aiptv.tv.player.VideoLayout
import se.aiptv.tv.data.Channel
import se.aiptv.tv.data.Dedupe
import se.aiptv.tv.data.EpgItem
import se.aiptv.tv.data.Library
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.Xtream
import se.aiptv.tv.player.Actions
import se.aiptv.tv.player.Msg
import se.aiptv.tv.player.Player
import se.aiptv.tv.ui.C
import se.aiptv.tv.ui.Nav
import se.aiptv.tv.ui.Route
import se.aiptv.tv.ui.Toast
import se.aiptv.tv.ui.components.Focusable
import se.aiptv.tv.ui.components.PillButton
import se.aiptv.tv.ui.components.ProgressBar
import se.aiptv.tv.ui.components.Tag
import java.text.SimpleDateFormat
import java.util.Locale

private enum class Panel { None, Subs, Audio, Sleep, Guide }

/** Sovtimer: stänger av efter vald tid. */
object SleepTimer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    var endsAt by mutableLongStateOf(0L); private set
    fun set(minutes: Int) {
        job?.cancel(); endsAt = 0
        if (minutes <= 0) { Toast.show("Sovtimer av"); return }
        endsAt = System.currentTimeMillis() + minutes * 60_000L
        Toast.show("Stänger av om $minutes min")
        job = scope.launch {
            delay(minutes * 60_000L)
            Player.stop(); endsAt = 0
            if (Nav.top == Route.Player) Nav.pop()
            Toast.show("Sovtimern stängde av")
        }
    }
}

@Composable
fun PlayerScreen(pip: Boolean) {
    val r = Player.req
    var overlay by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(Panel.None) }
    var lastKey by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var digits by remember { mutableStateOf("") }
    var digitSeq by remember { mutableIntStateOf(0) }
    val rootFr = remember { FocusRequester() }
    val firstBtn = remember { FocusRequester() }
    val panelFr = remember { FocusRequester() }
    val progressFr = remember { FocusRequester() }   // film/serie: tidslinjen
    val stripFr = remember { FocusRequester() }      // live: aktuell kanal i kanalremsan
    var tabsOpen by remember { mutableStateOf(false) }

    // Video
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ctx -> VideoLayout(ctx).also { Player.attach(it) } }, modifier = Modifier.fillMaxSize())
    }
    DisposableEffect(Unit) { onDispose { Player.detach() } }
    if (pip || r == null) return
    val phone = Ui.phone
    val desktop = Ui.desktop
    // Mobil: spelaren vrids till liggande och tar hela skärmen (statusrad och navigeringsfält döljs).
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(phone) {
        val act = view.context as? android.app.Activity
        val ctl = act?.let { androidx.core.view.WindowCompat.getInsetsController(it.window, view) }
        if (phone && act != null && ctl != null) {
            act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (phone && act != null && ctl != null) {
                act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Guide för live: vad som går nu.
    val ch = r.channel
    val epg by produceState<List<EpgItem>>(emptyList(), ch?.key) {
        val a = Store.account
        if (ch != null && a != null) value = Xtream.shortEpg(a, Dedupe.ordered(ch).first().id, 4)
    }
    val now = System.currentTimeMillis()
    val curProg = if (r.timeshift) null else epg.firstOrNull { it.start <= now && now < it.end }

    // "Nästa avsnitt": visas när eftertexterna börjar (TheIntroDB) eller 60 s före slutet.
    var nextDismissed by remember(r) { mutableStateOf(false) }
    val showNext = r.next != null && !r.live && !nextDismissed && Player.lengthMs > 0 &&
        Player.displayTime >= Player.nextPromptAt && Player.msg != Msg.Countdown && Player.msg != Msg.Finished
    val nextFr = remember { FocusRequester() }
    // Bilden står still men ljudet går (avkodningen hinner inte): visa en ruta med vad man kan göra.
    val showDecode = !Player.decodeIssue.isNullOrEmpty()
    val decodeFr = remember { FocusRequester() }
    LaunchedEffect(showDecode) { if (showDecode) { overlay = false; panel = Panel.None; delay(120); try { decodeFr.requestFocus() } catch (_: Exception) {} } }
    val hdAlt = remember(r, showDecode) {
        if (!showDecode) null else r.rkey.takeIf { it.startsWith("m") }?.drop(1)?.toIntOrNull()?.let { id ->
            Library.vod?.let { lib -> lib.byId[id]?.let { cur ->
                val key = MetaRepo.cleanTitle(cur.name).lowercase()
                val uhd = Regex("(?<![a-z0-9])(4k|uhd|2160p?)(?![a-z0-9])", RegexOption.IGNORE_CASE)
                lib.items.firstOrNull { it.id != cur.id && !uhd.containsMatchIn(it.name) && MetaRepo.cleanTitle(it.name).lowercase() == key }
            } }
        }
    }
    LaunchedEffect(showNext) { if (showNext) { overlay = false; panel = Panel.None; delay(120); try { nextFr.requestFocus() } catch (_: Exception) {} } }

    // Dölj kontrollerna efter 5 s utan knapptryck.
    LaunchedEffect(lastKey, overlay, panel) {
        if (overlay && panel == Panel.None && Player.msg != Msg.Countdown) {
            // Döljs av sig själv när man inte tryckt på något en stund (nedräkningen börjar om vid varje knapptryck).
            val wait = if (tabsOpen) 7_000L else if (r?.live == true) 7_000L else 4_000L
            delay(wait)
            if (System.currentTimeMillis() - lastKey >= wait - 100) overlay = false
        }
    }
    LaunchedEffect(overlay) { if (!overlay) tabsOpen = false }
    LaunchedEffect(overlay, panel) {
        delay(80)
        try {
            when {
                panel != Panel.None -> panelFr.requestFocus()
                overlay && tabsOpen -> {}   // flikarna tar fokus själva
                overlay -> if (r?.live == true) stripFr.requestFocus() else progressFr.requestFocus()
                else -> rootFr.requestFocus()
            }
        } catch (_: Exception) {}
    }
    // Fel: visa knapparna direkt så att "Försök igen" har fokus.
    LaunchedEffect(Player.msg) {
        if (Player.msg == Msg.Error) { overlay = false; panel = Panel.None; delay(120); try { firstBtn.requestFocus() } catch (_: Exception) {} }
    }
    // Sifferzapp: "1", "12"… startar kanalen efter en kort paus.
    LaunchedEffect(digitSeq) {
        if (digits.isEmpty()) return@LaunchedEffect
        delay(1200)
        val n = digits.toIntOrNull(); digits = ""
        val target = Library.live?.channels?.firstOrNull { it.num == n }
        if (target != null) Actions.playChannel(target) else Toast.show("Kanal $n finns inte")
    }

    fun zap(delta: Int) {
        val cur = Player.req?.channel ?: return
        val list = se.aiptv.tv.player.Zap.listFor(cur)
        val i = list.indexOfFirst { it.key == cur.key }
        if (list.isEmpty()) return
        val next = list[((if (i < 0) 0 else i + delta) % list.size + list.size) % list.size]
        Actions.playChannel(next)
        Player.showOsd((if (next.num > 0) "${next.num}  " else "") + next.name + "   ·   " + se.aiptv.tv.player.Zap.title)
    }

    BackHandler(enabled = true) {
        when {
            showDecode -> Player.ignoreDecodeIssue()
            showNext -> nextDismissed = true
            panel != Panel.None -> panel = Panel.None
            tabsOpen -> { tabsOpen = false; overlay = false }
            overlay && Player.msg == Msg.None -> overlay = false
            // Dator: från förhandsrutan i Live-TV fortsätter kanalen i rutan när man lämnar helskärm.
            LivePreview.keepsPlaying(r) -> Nav.pop()
            else -> { Player.stop(); Nav.pop() }
        }
    }

    Box(Modifier.fillMaxSize()
        .onPreviewKeyEvent { ev ->
            lastKey = System.currentTimeMillis()
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val code = ev.nativeKeyEvent.keyCode
            // Mediaknappar fungerar alltid.
            when (code) {
                AKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AKeyEvent.KEYCODE_MEDIA_PLAY, AKeyEvent.KEYCODE_MEDIA_PAUSE -> { Player.togglePause(); return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { Player.seek(30); return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_MEDIA_REWIND -> { Player.seek(-30); return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_CAPTIONS -> { overlay = true; panel = Panel.Subs; return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_LAST_CHANNEL -> { Actions.prevChannel?.let { Actions.playChannel(it) }; return@onPreviewKeyEvent true }
                AKeyEvent.KEYCODE_MEDIA_STOP -> { Player.stop(); Nav.pop(); return@onPreviewKeyEvent true }
            }
            if (code in AKeyEvent.KEYCODE_0..AKeyEvent.KEYCODE_9 && r.live) {
                digits = (digits + (code - AKeyEvent.KEYCODE_0)).takeLast(4); digitSeq++
                Player.showOsd("Kanal ${digits}_"); return@onPreviewKeyEvent true
            }
            if (overlay || panel != Panel.None || showNext || showDecode) return@onPreviewKeyEvent false
            // Kontrollerna är dolda: piltangenter gör snabbval.
            when (code) {
                AKeyEvent.KEYCODE_DPAD_CENTER, AKeyEvent.KEYCODE_ENTER -> { overlay = true; true }
                // Live: upp/ner byter kanal direkt (som en vanlig TV), vänster öppnar kanallistan man kom ifrån.
                // Live: upp/ner byter kanal, vänster/höger visar kanalremsan. Film/serie: upp öppnar flikarna.
                AKeyEvent.KEYCODE_DPAD_UP -> { if (r.live) zap(-1) else { tabsOpen = true; overlay = true }; true }
                AKeyEvent.KEYCODE_DPAD_DOWN -> { if (r.live) zap(1) else overlay = true; true }
                AKeyEvent.KEYCODE_DPAD_LEFT -> { if (!r.live) Player.seek(-seekStep(ev.nativeKeyEvent.repeatCount)) else overlay = true; true }
                AKeyEvent.KEYCODE_DPAD_RIGHT -> { if (!r.live) Player.seek(seekStep(ev.nativeKeyEvent.repeatCount)) else overlay = true; true }
                else -> false
            }
        }
        .focusRequester(rootFr).focusable()
        // Dator: när musen rör sig visas kontrollerna (och tillbaka-pilen), som på streamingsajterna.
        .then(if (desktop) Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent().type == androidx.compose.ui.input.pointer.PointerEventType.Move) {
                        lastKey = System.currentTimeMillis(); if (!overlay && panel == Panel.None) overlay = true
                    }
                }
            }
        } else Modifier)
        // Pekskärm: tryck visar/döljer kontrollerna, dubbeltryck till vänster/höger spolar 10 s (film och serie).
        .pointerInput(r.live) {
            detectTapGestures(
                onTap = {
                    lastKey = System.currentTimeMillis()
                    if (panel != Panel.None) panel = Panel.None else overlay = !overlay
                },
                onDoubleTap = { off ->
                    lastKey = System.currentTimeMillis()
                    if (!r.live) Player.seek(if (off.x < size.width / 2) -10 else 10) else overlay = !overlay
                },
            )
        }
        // Live: svep uppåt/nedåt byter kanal, som att zappa med fjärrkontrollen.
        .pointerInput(r.live) {
            if (!r.live) return@pointerInput
            var dy = 0f
            detectVerticalDragGestures(onDragStart = { dy = 0f }, onVerticalDrag = { _, d -> dy += d },
                onDragEnd = { if (kotlin.math.abs(dy) > 120f) zap(if (dy < 0) 1 else -1) })
        }
    ) {
        // Meddelanden mitt på bilden
        if (Player.msg != Msg.None) Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color(0xE0000000)).padding(horizontal = 26.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(Player.msgText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            when (Player.msg) {
                Msg.Error -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Försök igen", { Player.retry() }, primary = true, focusRequester = if (overlay) null else firstBtn)
                    if (r.live && (r.channel?.variants?.size ?: 0) > 1) PillButton("Välj källa", { Nav.push(Route.Sources(r.channel!!)) })
                    PillButton("Stäng", { Player.stop(); Nav.pop() })
                }
                Msg.Countdown -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Spela nu", { Player.playNextNow() }, primary = true)
                    PillButton("Avbryt", { Player.cancelCountdown() })
                }
                Msg.Finished -> PillButton("Stäng", { Player.stop(); Nav.pop() }, primary = true)
                else -> {}
            }
        }
        // Spolning: tidslinje längst ner i några sekunder (när knapparna är dolda).
        var seekVisible by remember { mutableStateOf(false) }
        LaunchedEffect(Player.seekAt) {
            if (Player.seekAt == 0L) return@LaunchedEffect
            seekVisible = true; delay(2800); seekVisible = false
        }
        if (seekVisible && !overlay && !r.live && !showNext) SeekOverlay(r.title, Modifier.align(Alignment.BottomCenter))
        if (showDecode) Column(Modifier.align(Alignment.Center).widthIn(max = 620.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xF0141922)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Bilden står still", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(Player.decodeIssue ?: "", fontSize = 15.sp, color = C.Text.copy(alpha = 0.85f))
            Text("Det beror inte på internet – då stannar även ljudet. TV:n hinner inte packa upp bilden.", fontSize = 13.sp, color = C.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hdAlt != null) PillButton("Spela i HD istället", { Actions.playMovie(hdAlt, hdAlt.ext, false) }, primary = true, focusRequester = decodeFr)
                PillButton("Prova TV:ns avkodare", { Player.retryForceHw() }, primary = hdAlt == null, focusRequester = if (hdAlt == null) decodeFr else null)
                PillButton("Fortsätt ändå", { Player.ignoreDecodeIssue() })
            }
        }
        if (showNext) NextEpisodeCard(r, nextFr, Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 40.dp)) { nextDismissed = true }

        Player.osd?.let { o ->
            if (!tabsOpen) Text(o, Modifier.align(Alignment.TopCenter).padding(top = 40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xD9141922)).padding(horizontal = 16.dp, vertical = 8.dp),
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }

        if (overlay) {
            if (r.live && phone) PhoneLiveOverlay(r, ch, epg, curProg, now, onPanel = { panel = it })
            else if (r.live) LiveOverlay(r, ch, epg, curProg, now, stripFr, onPanel = { panel = it })
            else VodOverlay(r, progressFr, tabsOpen, setTabs = { tabsOpen = it }, onTouch = { lastKey = System.currentTimeMillis() })
            if (phone) PhoneControls(r, onTouch = { lastKey = System.currentTimeMillis() }, openTabs = { tabsOpen = true },
                openSubs = { panel = Panel.Subs })
            // Dator: tillbaka-pil uppe till vänster, så att man inte behöver Esc.
            if (desktop) Box(Modifier.align(Alignment.TopStart).padding(24.dp)) {
                RoundIconBtn(Icons.AutoMirrored.Filled.ArrowBack) { if (LivePreview.keepsPlaying(r)) Nav.pop() else { Player.stop(); Nav.pop() } }
            }
        }

        if (panel != Panel.None) {
            Box(Modifier.align(if (panel == Panel.Guide) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight().widthIn(min = 320.dp, max = 420.dp)
                .background(Color(0xF0141922)).padding(20.dp)) {
                when (panel) {
                    Panel.Subs -> SubsPanel(panelFr) { panel = Panel.None }
                    Panel.Audio -> OptionList("Ljudspår", Player.audioTracks().map { t -> Triple<String, Boolean, () -> Unit>(t.name, t.id == Player.currentAudio, { Player.chooseAudio(t); panel = Panel.None }) } + vlcOption { panel = Panel.None }, panelFr, "Inga ljudspår hittades än")
                    Panel.Sleep -> OptionList("Sovtimer", listOf(0, 15, 30, 60, 90, 120).map { m ->
                        Triple<String, Boolean, () -> Unit>(if (m == 0) "Av" else "$m minuter", (m == 0 && SleepTimer.endsAt == 0L), { SleepTimer.set(m); panel = Panel.None })
                    }, panelFr, "")
                    Panel.Guide -> GuidePanel(r.channel, panelFr)
                    Panel.None -> {}
                }
            }
        }
    }
}

@Composable
private fun OptionList(title: String, options: List<Triple<String, Boolean, () -> Unit>>, fr: FocusRequester, empty: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 8.dp))
        if (options.isEmpty()) Text(empty, color = C.Muted)
        options.forEachIndexed { i, (name, checked, act) ->
            Focusable(onClick = act, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), scale = 1.02f, border = false,
                focusRequester = if (i == 0) fr else null, bg = Color.Transparent, focusedBg = C.Text) { f ->
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(if (checked) "✓" else "", Modifier.width(22.dp), color = if (f) Color(0xFF0A0B0F) else C.Accent, fontWeight = FontWeight.Bold)
                    Text(name, color = if (f) Color(0xFF0A0B0F) else C.Text, fontSize = 15.sp, maxLines = 2)
                }
            }
        }
    }
}

/** Testet av ExoPlayer: saknas text-TV-undertexter eller ljud kan man byta till VLC direkt. */
private fun vlcOption(close: () -> Unit): List<Triple<String, Boolean, () -> Unit>> =
    if (Player.canSwitchToVlc) listOf(Triple("Byt till VLC (fler text- och ljudformat)", false, { Player.switchToVlc(); close() })) else emptyList()

@Composable
private fun SubsPanel(fr: FocusRequester, close: () -> Unit) {
    val tracks = Player.subTracks()
    val cur = Player.currentSpu
    val opts = mutableListOf<Triple<String, Boolean, () -> Unit>>()
    opts += Triple("Av", cur < 0, { Player.chooseSub(null); close() })
    tracks.forEach { t -> opts += Triple("${t.name}", t.id == cur, { Player.chooseSub(t); close() }) }
    opts += Triple("Visa texten tidigare (−0,1 s)", false, { Player.subDelay(-0.1) })
    opts += Triple("Visa texten senare (+0,1 s)", false, { Player.subDelay(0.1) })
    opts += Triple("Nollställ synk", false, { Player.subDelay(0.0, reset = true) })
    opts += vlcOption(close)
    LazyColumn {
        item {
            OptionList("Undertexter", opts, fr, "")
            if (tracks.isEmpty()) Text("Strömmen har inga undertexter just nu. Text-TV-undertexter kan dyka upp efter några sekunder.", color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            Text("Undertexter på ditt språk väljs automatiskt. Ditt val sparas för kanalen eller serien.", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** Mini-guiden: kanallistan ovanpå bilden. OK byter kanal. */
@Composable
private fun GuidePanel(cur: Channel?, fr: FocusRequester) {
    val list = remember(cur?.key) { se.aiptv.tv.player.Zap.listFor(cur) }
    val idx = list.indexOfFirst { it.key == cur?.key }.coerceAtLeast(0)
    val st = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, idx - 3))
    Column {
        Text(se.aiptv.tv.player.Zap.title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (Ui.phone) "Tryck för att byta · håll in för källa" else "OK byter · håll in OK för källa · Bakåt stänger", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        LazyColumn(state = st, contentPadding = PaddingValues(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(list, key = { it.key }) { ch ->
                ChannelRow(ch, onFocus = {}, compact = true, focusRequester = if (ch.key == cur?.key) fr else null)
            }
        }
    }
    LaunchedEffect(Unit) { delay(120); try { fr.requestFocus() } catch (_: Exception) {} }
}


/** Håller man in vänster/höger går spolningen fortare: 10 s, sedan 30 s, sedan 60 s per steg. */
private fun seekStep(repeat: Int) = when { repeat < 6 -> 10; repeat < 18 -> 30; else -> 60 }

/** Tidslinjen: spelad del, markör där man är. */
@Composable
private fun SeekTrack(fraction: Float, modifier: Modifier = Modifier) {
    val f = fraction.coerceIn(0f, 1f)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.height(16.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x40FFFFFF)))
        Box(Modifier.fillMaxWidth(f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(C.Accent))
        Box(Modifier.padding(start = (maxWidth - 16.dp) * f).size(16.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White))
    }
}

/** Visas medan man spolar: titel, hopp (+30 s), tid, tidslinje och tid kvar. */
@Composable
private fun SeekOverlay(title: String, modifier: Modifier) {
    val t = Player.displayTime
    val len = Player.lengthMs
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
        .padding(start = 40.dp, end = 40.dp, top = 60.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, Modifier.weight(1f), fontSize = 16.sp, color = C.Text.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val d = Player.seekTotal
            Text((if (d >= 0) "+" else "−") + Player.fmt(kotlin.math.abs(d) * 1000L), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.Accent)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Player.fmt(t), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(16.dp))
            SeekTrack(if (len > 0) t.toFloat() / len else 0f, Modifier.weight(1f))
            Spacer(Modifier.width(16.dp))
            Text(if (len > 0) "−" + Player.fmt(len - t) else "", fontSize = 15.sp, color = C.Muted)
        }
    }
}


/**
 * Rutan "Nästa avsnitt" (som Netflix). Är eftertexternas tid känd och "spela nästa automatiskt" på,
 * startar nästa avsnitt själv efter 10 s. Bakåt eller "Se eftertexterna" stänger rutan.
 */
@Composable
private fun NextEpisodeCard(r: PlayRequest, fr: FocusRequester, modifier: Modifier, onDismiss: () -> Unit) {
    val auto = Player.creditsMs > 0 && Store.settings.autoNext
    var left by remember(r) { mutableIntStateOf(10) }
    if (auto) LaunchedEffect(r) {
        while (left > 0) { delay(1000); left-- }
        Player.playNextNow()
    }
    Column(modifier.widthIn(max = 440.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xF0141922)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("NÄSTA AVSNITT", fontSize = 11.sp, color = C.Muted, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        if (r.nextLabel.isNotBlank()) Text(r.nextLabel, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(if (auto) "▶ Spela nästa ($left)" else "▶ Spela nästa avsnitt", { Player.playNextNow() }, primary = true, focusRequester = fr)
            PillButton("Se eftertexterna", onDismiss)
        }
    }
}


// =============================================================================================
// Nya spelarmenyer: A (filmer och serier, Apple TV-stil) och D (live-TV).
// =============================================================================================
private fun strokeIcon(name: String, vararg paths: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    paths.forEach { addPath(addPathNodes(it), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
}.build()

private object PIcons {
    val cc = strokeIcon("cc", "M6 5h12a3 3 0 0 1 3 3v8a3 3 0 0 1 -3 3H6a3 3 0 0 1 -3 -3V8a3 3 0 0 1 3 -3z", "M10.5 10.2a2.2 2.2 0 1 0 0 3.6M17 10.2a2.2 2.2 0 1 0 0 3.6")
    val audio = strokeIcon("audio", "M4 9.5h3.5L12 5.5v13l-4.5-4H4z", "M15.5 9a4.2 4.2 0 0 1 0 6M18.3 6.5a8 8 0 0 1 0 11")
    val layers = strokeIcon("layers", "M12 3.5l9 4.8-9 4.8-9-4.8z", "M3 13.2l9 4.8 9-4.8")
    val restart = strokeIcon("restart", "M3.5 12a8.5 8.5 0 1 0 2.6-6.1", "M3.5 4.5V9H8")
    val moon = strokeIcon("moon", "M20 14.6A8 8 0 1 1 9.4 4a6.4 6.4 0 0 0 10.6 10.6z")
    val star = strokeIcon("star", "M12 3.8l2.5 5.2 5.7.8-4.1 4 1 5.7L12 16.8l-5.1 2.7 1-5.7-4.1-4 5.7-.8z")
    val next = strokeIcon("next", "M5 5.5v13l10-6.5z", "M19 5.5v13")
    val info = strokeIcon("info", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M12 11v5M12 7.5v.5")
    val check = strokeIcon("check", "M5 12.5l4.5 4.5L19 7.5")
    val pause = strokeIcon("pause", "M8 5v14M16 5v14")
    val play = strokeIcon("play", "M7 4.5v15l13-7.5z")
    val list = strokeIcon("list", "M8 6.5h12M8 12h12M8 17.5h12", "M4 6.5h.5M4 12h.5M4 17.5h.5")
}

@Composable
private fun PIcon(v: ImageVector, tint: Color, size: Int = 20) = Icon(v, null, tint = tint, modifier = Modifier.size(size.dp))

/** Liten valknapp i menyerna (vit när den är markerad, bock när den är vald). */
@Composable
private fun OptPill(text: String, selected: Boolean, onClick: () -> Unit, fr: FocusRequester? = null, down: FocusRequester? = null, icon: ImageVector? = null) {
    Focusable(onClick = onClick, shape = RoundedCornerShape(16.dp), scale = 1.06f, border = false,
        bg = if (selected) Color(0x33FFFFFF) else Color(0x14FFFFFF), focusedBg = C.Text, focusRequester = fr, focusDown = down) { f ->
        Row(Modifier.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tint = if (f) Color(0xFF0A0B0F) else C.Text
            if (selected) PIcon(PIcons.check, tint, 18) else if (icon != null) PIcon(icon, tint, 18)
            Text(text, fontSize = 15.sp, fontWeight = if (selected || f) FontWeight.Bold else FontWeight.Medium, color = tint)
        }
    }
}

/** A: filmer och serier. Ren tidslinje nere, pil upp öppnar flikarna Info · Undertexter · Ljud. */
@Composable
private fun VodOverlay(r: PlayRequest, progressFr: FocusRequester, tabsOpen: Boolean, setTabs: (Boolean) -> Unit, onTouch: () -> Unit = {}) {
    var tab by remember { mutableIntStateOf(1) }
    val tabFrs = remember { List(3) { FocusRequester() } }
    val optFr = remember { FocusRequester() }
    val syncFr = remember { FocusRequester() }
    // Undertexter med synk-rad: nedåt från valen går till synk-raden, därifrån till tidslinjen.
    val subDown = if (tab == 1 && Player.currentSpu >= 0) syncFr else progressFr
    LaunchedEffect(tabsOpen) { if (tabsOpen) { delay(90); try { tabFrs[tab].requestFocus() } catch (_: Exception) {} } }
    var progFocused by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (Ui.phone) 170.dp else 300.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))
        if (tabsOpen) {
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(220.dp).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
            Column(Modifier.align(Alignment.TopCenter).padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.clip(RoundedCornerShape(30.dp)).background(Color(0x8C1E222C)).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(Triple("Info", PIcons.info, 0), Triple("Undertexter", PIcons.cc, 1), Triple("Ljud", PIcons.audio, 2)).forEach { (t, ic, i) ->
                        Focusable(onClick = { try { optFr.requestFocus() } catch (_: Exception) {} }, onFocus = { tab = i }, shape = RoundedCornerShape(24.dp), scale = 1.04f, border = false,
                            bg = if (tab == i) Color(0x33FFFFFF) else Color.Transparent, focusedBg = C.Text, focusRequester = tabFrs[i], focusDown = optFr) { f ->
                            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PIcon(ic, if (f) Color(0xFF0A0B0F) else C.Text, 18)
                                Text(t, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (f) Color(0xFF0A0B0F) else C.Text)
                            }
                        }
                    }
                }
                // Valen rullar i sidled om de inte får plats.
                LazyRow(Modifier.widthIn(max = 900.dp).clip(RoundedCornerShape(22.dp)).background(Color(0x9E1E222C)),
                    contentPadding = PaddingValues(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (tab) {
                        0 -> {
                            item { OptPill("Börja om", false, { Player.seekTo(0f); setTabs(false) }, fr = optFr, down = progressFr, icon = PIcons.restart) }
                            if (r.favKey.isNotEmpty()) item {
                                val fav = Actions.isFav(r.favType, r.favKey)
                                OptPill(if (fav) "Favorit" else "Lägg till favorit", fav, { Toast.show(if (Actions.toggleFav(r.favType, r.favKey)) "Tillagd i favoriter" else "Borttagen från favoriter") }, down = progressFr, icon = PIcons.star)
                            }
                            item {
                                val sleepMin = if (SleepTimer.endsAt > 0) ((SleepTimer.endsAt - System.currentTimeMillis()) / 60_000 + 1).toInt() else 0
                                OptPill(if (sleepMin > 0) "Sovtimer · $sleepMin min" else "Sovtimer", sleepMin > 0, {
                                    val steps = listOf(0, 15, 30, 60, 90, 120); val cur = steps.indexOfFirst { it >= sleepMin }.coerceAtLeast(0)
                                    val nxt = steps[(cur + 1) % steps.size]; SleepTimer.set(nxt); Toast.show(if (nxt == 0) "Sovtimer av" else "Sovtimer: $nxt min")
                                }, down = progressFr, icon = PIcons.moon)
                            }
                        }
                        1 -> {
                            val tracks = Player.subTracks(); val cur = Player.currentSpu
                            item { OptPill("Av", cur < 0, { Player.chooseSub(null) }, fr = optFr, down = subDown) }
                            items(tracks) { t -> OptPill(niceTrackName(t.name), t.id == cur, { Player.chooseSub(t) }, down = subDown) }
                            if (tracks.isEmpty()) item { Text("Inga undertexter i strömmen", Modifier.padding(horizontal = 10.dp, vertical = 11.dp), fontSize = 15.sp, color = C.Muted) }
                            if (Player.canSwitchToVlc) item { OptPill("Byt till VLC", false, { Player.switchToVlc(); setTabs(false) }, down = subDown) }
                        }
                        else -> {
                            val tracks = Player.audioTracks(); val cur = Player.currentAudio
                            if (tracks.isEmpty()) item { Text("Inga ljudspår hittades än", Modifier.focusRequester(optFr).focusable().padding(horizontal = 10.dp, vertical = 11.dp), fontSize = 15.sp, color = C.Muted) }
                            itemsIndexed(tracks) { i, t -> OptPill(niceTrackName(t.name), t.id == cur, { Player.chooseAudio(t) }, fr = if (i == 0) optFr else null, down = progressFr) }
                            if (Player.canSwitchToVlc) item { OptPill("Byt till VLC", false, { Player.switchToVlc(); setTabs(false) }, down = progressFr) }
                        }
                    }
                }
                // Synka undertexten: egen liten rad med värdet i mitten (bara när en undertext är vald).
                if (tab == 1 && Player.currentSpu >= 0) Row(Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0x9E1E222C)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Synka text", Modifier.padding(start = 10.dp), fontSize = 14.sp, color = C.Muted)
                    OptPill("− 0,1 s", false, { Player.subDelay(-0.1) }, fr = syncFr, down = progressFr)
                    val d = Player.subDelaySec
                    Text((if (d > 0) "+" else if (d < 0) "−" else "") + String.format("%.1f", kotlin.math.abs(d)).replace('.', ',') + " s",
                        Modifier.widthIn(min = 64.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    OptPill("+ 0,1 s", false, { Player.subDelay(0.1) }, down = progressFr)
                    if (d != 0f) OptPill("Nollställ", false, { Player.subDelay(0.0, reset = true) }, down = progressFr)
                }
            }
        }
        // Nederkant: titel, avsnitt, tidslinje
        val phone = Ui.phone
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = Ui.edge, end = Ui.edge, bottom = if (phone) 10.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(if (phone) 4.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val parts = r.sub.split(" · ", limit = 2)
                    val ep = parts.getOrNull(0)?.takeIf { Regex("^S\\d+E\\d+$").matches(it) }
                    if (ep != null) Text(ep.replace("E", " · E"), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = C.Text.copy(alpha = 0.65f))
                    Text(MetaRepo.cleanTitle(r.title).ifBlank { r.title }, fontSize = if (phone) 20.sp else 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val rest = if (ep != null) parts.getOrNull(1) else r.sub
                    if (!rest.isNullOrBlank() && !phone) Text(rest, fontSize = 15.sp, color = C.Text.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (r.next != null) PillButton("Nästa avsnitt", { Player.playNextNow() }, leading = { PIcon(PIcons.next, C.Text, 18) })
            }
            // Tidslinjen: markerad = OK pausar, vänster/höger spolar, upp öppnar flikarna.
            val t = Player.displayTime; val len = Player.lengthMs
            Box(Modifier.fillMaxWidth().focusRequester(progressFr)
                .onFocusChanged { progFocused = it.isFocused }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.nativeKeyEvent.keyCode) {
                        AKeyEvent.KEYCODE_DPAD_LEFT -> { Player.seek(-seekStep(ev.nativeKeyEvent.repeatCount)); true }
                        AKeyEvent.KEYCODE_DPAD_RIGHT -> { Player.seek(seekStep(ev.nativeKeyEvent.repeatCount)); true }
                        AKeyEvent.KEYCODE_DPAD_CENTER, AKeyEvent.KEYCODE_ENTER -> { Player.togglePause(); true }
                        AKeyEvent.KEYCODE_DPAD_UP -> { setTabs(true); true }
                        else -> false
                    }
                }.focusable()
                // Pekskärm/mus: tryck eller dra på tidslinjen för att hoppa dit.
                .pointerInput(Unit) { detectTapGestures { off -> Player.seekTo((off.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) {
                    var x = 0f
                    detectHorizontalDragGestures(onDragStart = { x = it.x }, onHorizontalDrag = { _, d -> x += d },
                        onDragEnd = { Player.seekTo((x / size.width).coerceIn(0f, 1f)) })
                }
                .clip(RoundedCornerShape(10.dp)).background(if (progFocused) Color(0x24FFFFFF) else Color.Transparent)
                .padding(horizontal = 8.dp, vertical = if (phone) 10.dp else 6.dp)) {
                SeekTrack(if (len > 0) t.toFloat() / len else 0f, Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (phone) PhonePlayButtons(onTouch) else PIcon(if (Player.paused) PIcons.play else PIcons.pause, C.Muted, 16)
                Text("  " + Player.fmt(t), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.Text.copy(alpha = 0.85f))
                Spacer(Modifier.weight(1f))
                Text(if (progFocused && !phone) "OK pausar · ◀ ▶ spolar · ▲ undertexter och ljud" else "", fontSize = 12.sp, color = C.Faint)
                Spacer(Modifier.weight(1f))
                Text(if (len > 0) "−" + Player.fmt(len - t) else "", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.Text.copy(alpha = 0.85f))
            }
        }
    }
}

/** Rund ikonknapp uppe till höger (live). */
@Composable
private fun RoundIconBtn(icon: ImageVector, onClick: () -> Unit) {
    Focusable(onClick = onClick, shape = CircleShape, scale = 1.1f, border = false, bg = Color(0x99141820), focusedBg = C.Text) { f ->
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { PIcon(icon, if (f) Color(0xFF0A0B0F) else C.Text, 22) }
    }
}

/** D: live-TV. Nu/sen-kort, knappar och en kanalremsa med listan man kom ifrån. */
@Composable
private fun LiveOverlay(r: PlayRequest, ch: Channel?, epg: List<EpgItem>, curProg: EpgItem?, now: Long, stripFr: FocusRequester, onPanel: (Panel) -> Unit) {
    val list = remember(ch?.key) { se.aiptv.tv.player.Zap.listFor(ch) }
    val idx = list.indexOfFirst { it.key == ch?.key }.coerceAtLeast(0)
    val st = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, idx - 2))
    val nextProg = curProg?.let { c -> epg.firstOrNull { it.start >= c.end - 60_000 } }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(420.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEB000000)))))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))))
        // Uppe till höger: undertext, ljud, källa och klocka
        Row(Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundIconBtn(PIcons.cc) { onPanel(Panel.Subs) }
            RoundIconBtn(PIcons.audio) { onPanel(Panel.Audio) }
            if (ch != null && ch.variants.size > 1) RoundIconBtn(PIcons.layers) { Nav.push(Route.Sources(ch)) }
            Text(SimpleDateFormat("HH:mm", Locale("sv", "SE")).format(now), Modifier.padding(start = 10.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Nu/sen
            Row(Modifier.padding(start = Ui.edge, end = Ui.edge).widthIn(max = 760.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.size(96.dp, 64.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x26FFFFFF)).padding(8.dp), contentAlignment = Alignment.Center) {
                    if (!ch?.logo.isNullOrBlank()) AsyncImage(ch?.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else Text((ch?.name ?: r.title).take(4), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tag(if (r.timeshift) "FRÅN BÖRJAN" else "LIVE", C.Live)
                        Text((if ((ch?.num ?: 0) > 0) "${ch!!.num} · " else "") + (ch?.name ?: r.title), fontSize = 14.sp, color = C.Text.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(curProg?.title ?: r.sub.ifBlank { ch?.name ?: r.title }, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (curProg != null) {
                        ProgressBar(((now - curProg.start).toFloat() / (curProg.end - curProg.start)).coerceIn(0f, 1f), Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = C.Text)
                        Text("${hm(curProg.start)}–${hm(curProg.end)}" + (nextProg?.let { " · Sedan: ${it.title} ${hm(it.start)}" } ?: ""), fontSize = 13.sp, color = C.Text.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            // Knappar
            Row(Modifier.padding(start = Ui.edge), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (ch != null && ch.archive && curProg != null && !r.timeshift) PillButton("Från början", { Actions.playFromStart(ch, curProg) }, primary = true, leading = { PIcon(PIcons.restart, Color(0xFF0A0B0F), 18) })
                if (r.favKey.isNotEmpty()) PillButton(if (Actions.isFav(r.favType, r.favKey)) "Favorit" else "Lägg till favorit",
                    { Toast.show(if (Actions.toggleFav(r.favType, r.favKey)) "Tillagd i favoriter" else "Borttagen från favoriter") }, leading = { PIcon(PIcons.star, C.Text, 18) })
                PillButton(if (SleepTimer.endsAt > 0) "Sovtimer · ${((SleepTimer.endsAt - now) / 60_000) + 1} min" else "Sovtimer", { onPanel(Panel.Sleep) }, leading = { PIcon(PIcons.moon, C.Text, 18) })
            }
            // Kanalremsa
            Text(se.aiptv.tv.player.Zap.title, Modifier.padding(start = Ui.edge, top = 4.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.Text.copy(alpha = 0.8f))
            LazyRow(state = st, contentPadding = PaddingValues(horizontal = Ui.edge), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(list, key = { it.key }) { c -> StripCard(c, c.key == ch?.key, if (c.key == ch?.key) stripFr else null) }
            }
        }
    }
}

/**
 * Live-TV på mobilen: samma innehåll som på TV men hopträngt till en låg rad nertill och ikoner uppe till höger,
 * så att bilden syns. Kanallistan öppnas som en panel från sidan (svep upp/ner byter kanal som förut).
 */
@Composable
private fun PhoneLiveOverlay(r: PlayRequest, ch: Channel?, epg: List<EpgItem>, curProg: EpgItem?, now: Long, onPanel: (Panel) -> Unit) {
    val nextProg = curProg?.let { c -> epg.firstOrNull { it.start >= c.end - 60_000 } }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))))
        Row(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundIconBtn(PIcons.list) { onPanel(Panel.Guide) }
            RoundIconBtn(PIcons.cc) { onPanel(Panel.Subs) }
            RoundIconBtn(PIcons.audio) { onPanel(Panel.Audio) }
            if (ch != null && ch.variants.size > 1) RoundIconBtn(PIcons.layers) { Nav.push(Route.Sources(ch)) }
            if (r.favKey.isNotEmpty()) RoundIconBtn(PIcons.star) { Toast.show(if (Actions.toggleFav(r.favType, r.favKey)) "Tillagd i favoriter" else "Borttagen från favoriter") }
            RoundIconBtn(PIcons.moon) { onPanel(Panel.Sleep) }
            Text(SimpleDateFormat("HH:mm", Locale("sv", "SE")).format(now), Modifier.padding(start = 6.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(64.dp, 42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x26FFFFFF)).padding(6.dp), contentAlignment = Alignment.Center) {
                if (!ch?.logo.isNullOrBlank()) AsyncImage(ch?.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                else Text((ch?.name ?: r.title).take(4), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tag(if (r.timeshift) "FRÅN BÖRJAN" else "LIVE", C.Live)
                    Text((if ((ch?.num ?: 0) > 0) "${ch!!.num} · " else "") + (ch?.name ?: r.title), fontSize = 12.sp, color = C.Text.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(curProg?.title ?: r.sub.ifBlank { ch?.name ?: r.title }, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (curProg != null) {
                    ProgressBar(((now - curProg.start).toFloat() / (curProg.end - curProg.start)).coerceIn(0f, 1f), Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = C.Text)
                    Text("${hm(curProg.start)}–${hm(curProg.end)}" + (nextProg?.let { " · Sedan: ${it.title} ${hm(it.start)}" } ?: ""), fontSize = 12.sp, color = C.Text.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (ch != null && ch.archive && curProg != null && !r.timeshift) PillButton("Från början", { Actions.playFromStart(ch, curProg) }, primary = true, leading = { PIcon(PIcons.restart, Color(0xFF0A0B0F), 18) })
            Focusable(onClick = { Player.togglePause() }, shape = CircleShape, scale = 1f, border = false, bg = Color(0x99141820)) { _ ->
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { PIcon(if (Player.paused) PIcons.play else PIcons.pause, C.Text, 24) }
            }
        }
    }
}

@Composable
private fun StripCard(c: Channel, current: Boolean, fr: FocusRequester?) {
    val now by produceState<String?>(null, c.key) {
        val a = Store.account ?: return@produceState
        value = try { Xtream.shortEpg(a, Dedupe.ordered(c).first().id, 2).firstOrNull { it.start <= System.currentTimeMillis() && System.currentTimeMillis() < it.end }?.title } catch (_: Exception) { null }
    }
    Column(Modifier.width(170.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Focusable(onClick = { if (!current) Actions.playChannel(c) }, onLongClick = { Nav.push(Route.Sources(c)) }, modifier = Modifier.fillMaxWidth().height(96.dp),
            shape = RoundedCornerShape(14.dp), bg = if (current) Color(0x40FFFFFF) else Color(0x26FFFFFF), focusedBg = Color(0x59FFFFFF), focusRequester = fr) {
            Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
                if (!c.logo.isNullOrBlank()) AsyncImage(c.logo, c.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                else Text(c.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (current) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(8.dp).clip(CircleShape).background(C.Live))
        }
        Text(c.name, fontSize = 12.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now ?: " ", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


/** Mobil: tillbaka uppe till vänster, ljud och text uppe till höger, och stora knappar i mitten för spola och paus. */
@Composable
private fun PhoneControls(r: PlayRequest, onTouch: () -> Unit, openTabs: () -> Unit, openSubs: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.TopStart).padding(16.dp)) {
            RoundIconBtn(Icons.AutoMirrored.Filled.ArrowBack) { Player.stop(); Nav.pop() }
        }
        // Live har redan sina knappar uppe till höger.
        if (!r.live) Box(Modifier.align(Alignment.TopEnd).padding(16.dp)) {
            RoundIconBtn(Icons.Filled.Subtitles) { onTouch(); openTabs() }
        }
    }
}

/** Mobil: spola och paus nere vid tidslinjen, så att mitten av bilden (och undertexterna) får vara fria. */
@Composable
private fun PhonePlayButtons(onTouch: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallIconBtn(Icons.Filled.Replay10, 40) { onTouch(); Player.seek(-10) }
        Focusable(onClick = { onTouch(); Player.togglePause() }, shape = CircleShape, scale = 1f, border = false, bg = Color(0x99141820)) { _ ->
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { PIcon(if (Player.paused) PIcons.play else PIcons.pause, C.Text, 22) }
        }
        SmallIconBtn(Icons.Filled.Forward10, 40) { onTouch(); Player.seek(10) }
    }
}

@Composable
private fun SmallIconBtn(icon: ImageVector, size: Int, onClick: () -> Unit) {
    Focusable(onClick = onClick, shape = CircleShape, scale = 1f, border = false, bg = Color.Transparent, focusedBg = Color(0x33FFFFFF)) { _ ->
        Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) { PIcon(icon, C.Text, (size * 0.55f).toInt()) }
    }
}
