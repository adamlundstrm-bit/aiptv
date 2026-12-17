package se.aiptv.tv.ui.screens

import se.aiptv.tv.player.PlayRequest
import android.view.KeyEvent as AKeyEvent
import androidx.activity.compose.BackHandler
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
import org.videolan.libvlc.util.VLCVideoLayout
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

    // Video
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ctx -> VLCVideoLayout(ctx).also { Player.attach(it) } }, modifier = Modifier.fillMaxSize())
    }
    DisposableEffect(Unit) { onDispose { Player.detach() } }
    if (pip || r == null) return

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
    LaunchedEffect(showNext) { if (showNext) { overlay = false; panel = Panel.None; delay(120); try { nextFr.requestFocus() } catch (_: Exception) {} } }

    // Dölj kontrollerna efter 5 s utan knapptryck.
    LaunchedEffect(lastKey, overlay, panel) {
        if (overlay && panel == Panel.None && Player.msg != Msg.Countdown) {
            delay(5000)
            if (System.currentTimeMillis() - lastKey >= 4900) overlay = false
        }
    }
    LaunchedEffect(overlay, panel) {
        delay(80)
        try {
            when {
                panel != Panel.None -> panelFr.requestFocus()
                overlay -> firstBtn.requestFocus()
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
            showNext -> nextDismissed = true
            panel != Panel.None -> panel = Panel.None
            overlay && Player.msg == Msg.None -> overlay = false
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
            if (overlay || panel != Panel.None || showNext) return@onPreviewKeyEvent false
            // Kontrollerna är dolda: piltangenter gör snabbval.
            when (code) {
                AKeyEvent.KEYCODE_DPAD_CENTER, AKeyEvent.KEYCODE_ENTER -> { overlay = true; true }
                // Live: upp/ner byter kanal direkt (som en vanlig TV), vänster öppnar kanallistan man kom ifrån.
                AKeyEvent.KEYCODE_DPAD_UP -> { if (r.live) zap(-1) else overlay = true; true }
                AKeyEvent.KEYCODE_DPAD_DOWN -> { if (r.live) zap(1) else overlay = true; true }
                AKeyEvent.KEYCODE_DPAD_LEFT -> { if (!r.live) Player.seek(-seekStep(ev.nativeKeyEvent.repeatCount)) else { overlay = true; panel = Panel.Guide }; true }
                AKeyEvent.KEYCODE_DPAD_RIGHT -> { if (!r.live) Player.seek(seekStep(ev.nativeKeyEvent.repeatCount)) else overlay = true; true }
                else -> false
            }
        }
        .focusRequester(rootFr).focusable()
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
        if (showNext) NextEpisodeCard(r, nextFr, Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 40.dp)) { nextDismissed = true }

        Player.osd?.let { o ->
            Text(o, Modifier.align(Alignment.TopCenter).padding(top = 40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xD9141922)).padding(horizontal = 16.dp, vertical = 8.dp),
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }

        if (overlay) {
            // Överkant: titel och vad som går nu
            Box(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent))).padding(start = 40.dp, end = 40.dp, top = 24.dp, bottom = 40.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (r.live && !ch?.logo.isNullOrBlank()) {
                        AsyncImage(ch?.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(64.dp, 40.dp)); Spacer(Modifier.width(14.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(r.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = when {
                            r.timeshift -> "Från början: " + r.sub
                            curProg != null -> "Nu: ${curProg.title}  ·  ${hm(curProg.start)}–${hm(curProg.end)}"
                            else -> r.sub
                        }
                        if (sub.isNotBlank()) Text(sub, fontSize = 14.sp, color = C.Text.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(SimpleDateFormat("HH:mm", Locale("sv", "SE")).format(now), fontSize = 16.sp, color = C.Muted)
                }
            }
            // Nederkant: tid och knappar
            Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))).padding(start = 40.dp, end = 40.dp, top = 50.dp, bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!r.live) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val t = Player.displayTime
                        Text(Player.fmt(t), fontSize = 13.sp, color = C.Muted)
                        Spacer(Modifier.width(12.dp))
                        SeekTrack(if (Player.lengthMs > 0) t.toFloat() / Player.lengthMs else 0f, Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Text(if (Player.lengthMs > 0) "−" + Player.fmt(Player.lengthMs - t) else "", fontSize = 13.sp, color = C.Muted)
                    }
                } else if (curProg != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tag("LIVE", C.Live); Spacer(Modifier.width(12.dp))
                        ProgressBar((now - curProg.start).toFloat() / (curProg.end - curProg.start), Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillButton(if (Player.paused) "▶ Spela" else "❚❚ Paus", { Player.togglePause() }, focusRequester = firstBtn)
                    if (!r.live) { PillButton("−10 s", { Player.seek(-10) }); PillButton("+10 s", { Player.seek(10) }) }
                    if (r.live) PillButton("Kanaler", { panel = Panel.Guide })
                    PillButton("Undertexter", { panel = Panel.Subs })
                    PillButton("Ljud", { panel = Panel.Audio })
                    if (r.live && ch != null && ch.archive && curProg != null) PillButton("↺ Från början", { Actions.playFromStart(ch, curProg) })
                    if (r.live && ch != null && ch.variants.size > 1) PillButton("Källa", { Nav.push(Route.Sources(ch)) })
                    if (r.next != null) PillButton("Nästa avsnitt", { Player.playNextNow() })
                    if (r.favKey.isNotEmpty()) PillButton(if (Actions.isFav(r.favType, r.favKey)) "★" else "☆",
                        { Toast.show(if (Actions.toggleFav(r.favType, r.favKey)) "Tillagd i favoriter" else "Borttagen från favoriter") })
                    PillButton(if (SleepTimer.endsAt > 0) "Sovtimer · ${((SleepTimer.endsAt - now) / 60_000) + 1} min" else "Sovtimer", { panel = Panel.Sleep })
                }
            }
        }

        if (panel != Panel.None) {
            Box(Modifier.align(if (panel == Panel.Guide) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight().widthIn(min = 320.dp, max = 420.dp)
                .background(Color(0xF0141922)).padding(20.dp)) {
                when (panel) {
                    Panel.Subs -> SubsPanel(panelFr) { panel = Panel.None }
                    Panel.Audio -> OptionList("Ljudspår", Player.audioTracks().map { t -> Triple<String, Boolean, () -> Unit>(t.name, t.id == Player.currentAudio, { Player.chooseAudio(t); panel = Panel.None }) }, panelFr, "Inga ljudspår hittades än")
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
        Text("OK byter · håll in OK för källa · Bakåt stänger", color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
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
