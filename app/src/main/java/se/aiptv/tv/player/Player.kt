package se.aiptv.tv.player

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import se.aiptv.tv.data.Channel
import se.aiptv.tv.data.Log
import se.aiptv.tv.data.SrcStat
import se.aiptv.tv.data.Store
import se.aiptv.tv.data.USER_AGENT

class PlayRequest(
    val kind: String,                 // "live", "movie", "series"
    val title: String,
    var sub: String = "",
    val urls: List<String>,           // samma kanal i flera kvaliteter, bästa först
    val streamIds: List<Int> = emptyList(),
    val startAt: Double = 0.0,        // sekunder
    val rkey: String = "",            // nyckel för "fortsätt titta"
    val subKey: String = "",          // nyckel för sparat undertextval
    val channel: Channel? = null,
    val image: String? = null,
    val next: (() -> Unit)? = null,   // nästa avsnitt
    val timeshift: Boolean = false,   // catch-up: inspelad sändning
    val favKey: String = "",
    val favType: String = "",
    // För "Nästa avsnitt"-rutan: seriens TMDB-id och avsnittets nummer (eftertexternas tid hämtas från TheIntroDB).
    val tmdbId: String? = null,
    val season: Int = 0,
    val episode: Int = 0,
    val nextLabel: String = "",
) { val live get() = kind == "live" && !timeshift }

enum class Msg { None, Loading, Info, Error, Countdown, Finished }

class Track(val id: Int, val name: String, val info: String)

/** VLC-spelaren. En instans för hela appen. */
/** Förläsning för film/serier i KiB (VLC:s prefetch, standard 16 MiB). */
internal const val VOD_READ_AHEAD_KIB = 128 * 1024
/** Väntetid före varje nytt försök att återuppta en bruten film/serie. */
internal val VOD_RESUME_DELAYS = longArrayOf(1000, 2000, 4000, 6000, 8000, 10_000, 10_000)

/** Återuppta bara om vi kom en bit in och är mer än en minut från slutet (annars är det troligen ett riktigt slut). */
internal fun shouldResumeVod(atMs: Long, lengthMs: Long, tries: Int): Boolean =
    tries < VOD_RESUME_DELAYS.size && atMs > 5_000 && lengthMs > 0 && atMs < lengthMs - 60_000

/** Hur många anslutningar StreamProxy får använda, utifrån kontots gräns (0 = obegränsat, okänt = 2). */
internal fun proxyWorkers(maxCons: Int?): Int = when {
    maxCons == null -> 2
    maxCons <= 0 -> StreamProxy.MAX_WORKERS
    else -> maxCons.coerceAtMost(StreamProxy.MAX_WORKERS)
}

/** Medelbithastighet (bit/s) som filmen kräver. */
internal fun neededBps(bytes: Long, lengthMs: Long): Long = if (bytes > 0 && lengthMs > 0) bytes * 8000 / lengthMs else 0

object Player {
    // VLC-motorn är tung att starta (laddar stora inbyggda bibliotek). Den startas därför i bakgrunden
    // efter att appen visats, och skapas direkt bara om man hinner trycka på Spela innan dess.
    private lateinit var appCtx: Context
    @Volatile private var _vlc: LibVLC? = null
    private var _mp: MediaPlayer? = null
    private val vlc: LibVLC get() = _vlc ?: createVlc()
    val mp: MediaPlayer get() = _mp ?: createMp()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watchdog: Job? = null
    private val subJobs = mutableListOf<Job>()

    var req by mutableStateOf<PlayRequest?>(null); private set
    var msg by mutableStateOf(Msg.None); private set
    var msgText by mutableStateOf(""); private set
    var timeMs by mutableLongStateOf(0L); private set
    var lengthMs by mutableLongStateOf(0L); private set
    var paused by mutableStateOf(false); private set
    var srcIdx by mutableIntStateOf(0); private set
    var buffering by mutableFloatStateOf(100f); private set
    var osd by mutableStateOf<String?>(null); private set
    var countdown by mutableIntStateOf(0); private set

    /** Anropas av appen för att spara "fortsätt titta". */
    var onProgress: ((PlayRequest, Double, Double) -> Unit)? = null
    var onEnded: ((PlayRequest) -> Unit)? = null

    /** När eftertexterna börjar (ms) enligt TheIntroDB, -1 om okänt. */
    var creditsMs by mutableLongStateOf(-1L); private set

    /** När "Nästa avsnitt"-rutan ska visas: vid eftertexterna om de är kända, annars 60 s före slutet. */
    val nextPromptAt: Long get() {
        val len = lengthMs
        if (creditsMs > 0 && (len <= 0 || creditsMs < len)) return creditsMs
        return if (len > 10 * 60_000L) len - 60_000L else Long.MAX_VALUE
    }

    private var started = false
    private var retries = 0
    /** Gånger en film/serie återupptagits i rad efter att strömmen brutits mitt i. */
    private var vodResumes = 0
    private var vodResumeAt = 0L
    /** Spelas via StreamProxy (flera anslutningar). */
    private var proxied = false
    /** Inget startade: servern kan neka vår identitet (User-Agent). Prova nästa; den som fungerar sparas. */
    private fun tryNextUa(): Boolean {
        val r = req ?: return false
        if (started || reconnecting) return reconnecting
        if (uaTried >= se.aiptv.tv.data.USER_AGENTS.size - 1) return false
        uaTried++
        Store.edit { settings.uaIdx = (settings.uaIdx + 1).mod(se.aiptv.tv.data.USER_AGENTS.size) }
        Log.i("Strömmen: startade inte, provar identitet ${Store.settings.uaIdx}")
        srcIdx = 0; reconnecting = true
        setMsg(Msg.Loading, "Försöker igen…")
        scope.launch { delay(300); if (req === r) start(if (r.live) 0.0 else r.startAt) else reconnecting = false }
        return true
    }

    /** Filmen startade inte via StreamProxy: kör den direkt mot servern i stället (gäller den här filmen). */
    private var directOnly = false
    /** Hur många andra identiteter som provats för den här uppspelningen. */
    private var uaTried = 0
    private var stall = 0
    private var lastTime = -1L
    // Avkodning: upptäck att bilden står still medan ljudet går (TV:n hinner inte avkoda, t.ex. 4K HEVC).
    var decodeIssue by mutableStateOf<String?>(null)
    private var forceHw = false
    private var lastShown = -1; private var lastAudio = -1; private var frozen = 0
    private var playStart = 0L
    private var startedAt = 0L
    private var lastSwitch = 0L
    private var lastProgress = 0L
    private var userSub = false
    private var reconnecting = false
    private var osdJob: Job? = null
    private var cdJob: Job? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        Thread({
            try { createVlc() } catch (e: Throwable) { Log.e(e); return@Thread }
            android.os.Handler(android.os.Looper.getMainLooper()).post { try { createMp() } catch (e: Throwable) { Log.e(e) } }
        }, "vlc-init").start()
    }

    @Synchronized private fun createVlc(): LibVLC =
        _vlc ?: LibVLC(appCtx, arrayListOf("--http-reconnect", "--avcodec-threads=0")).also { _vlc = it }

    @Synchronized private fun createMp(): MediaPlayer {
        _mp?.let { return it }
        val p = MediaPlayer(vlc)
        p.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.Playing -> onPlaying()
                MediaPlayer.Event.Paused -> { paused = true; saveProgress(true) }
                MediaPlayer.Event.EndReached -> onEndOrError(false)
                MediaPlayer.Event.EncounteredError -> onEndOrError(true)
                MediaPlayer.Event.Buffering -> onBuffering(e.buffering)
                MediaPlayer.Event.ESAdded -> scheduleSubs(400)
                MediaPlayer.Event.TimeChanged -> { timeMs = e.timeChanged; tickProgress() }
                MediaPlayer.Event.LengthChanged -> lengthMs = e.lengthChanged
            }
        }
        _mp = p
        return p
    }

    fun attach(layout: VLCVideoLayout) {
        try { mp.attachViews(layout, null, true, false) } catch (e: Exception) { Log.e(e) }
    }

    fun detach() {
        try { _mp?.detachViews() } catch (e: Exception) { Log.e(e) }
    }

    // ---------- Uppspelning ----------
    fun play(r: PlayRequest) {
        saveProgress(true)
        cdJob?.cancel(); countdown = 0
        req = r
        subDelaySec = 0f
        creditsMs = -1L
        decodeIssue = null; forceHw = false
        if (r.next != null && !r.tmdbId.isNullOrBlank() && r.season > 0 && r.episode > 0) scope.launch {
            val c = se.aiptv.tv.data.IntroDb.creditsStart(r.tmdbId, r.season, r.episode)
            if (req === r && c != null) creditsMs = c
        }
        srcIdx = 0; retries = 0; reconnecting = false; vodResumes = 0; vodResumeAt = 0; directOnly = false; uaTried = 0
        StreamProxy.workers = proxyWorkers(se.aiptv.tv.data.Xtream.maxConnections)
        timeMs = 0; lengthMs = 0; paused = false
        setMsg(Msg.Loading, "Laddar…")
        start(r.startAt)
        startWatchdog()
    }

    private fun start(startAt: Double) {
        val r = req ?: return
        started = false; stall = 0; lastTime = -1; reconnecting = false; userSub = false
        lastShown = -1; lastAudio = -1; frozen = 0
        playStart = System.currentTimeMillis()
        subJobs.forEach { it.cancel() }; subJobs.clear()
        val src = r.urls.getOrNull(srcIdx) ?: r.urls.first()
        proxied = r.kind != "live" && Store.settings.multiConn && !directOnly
        val url = if (proxied) StreamProxy.wrap(src) else src
        proxied = proxied && url != src
        try {
            val m = Media(vlc, Uri.parse(url))
            m.setHWDecoderEnabled(true, forceHw)
            // Om TV:n ändå avkodar i mjukvara: hoppa över det tyngsta steget så att bilden hänger med bättre.
            m.addOption(":avcodec-skiploopfilter=4")
            m.addOption(":avcodec-hurry-up")
            m.addOption(":avcodec-fast")
            m.addOption(":network-caching=" + if (r.live) Store.settings.liveCaching else 5000)
            // Film/serier: läs i förväg så mycket nätet hinner (128 MiB ≈ 1–2 min HD) så att korta avbrott inte märks.
            // Startar inte långsammare – start väntar bara på network-caching, resten fylls på i bakgrunden.
            if (!r.live) m.addOption(":prefetch-buffer-size=$VOD_READ_AHEAD_KIB")
            m.addOption(":http-user-agent=$USER_AGENT")
            m.addOption(":http-reconnect")
            if (startAt > 1) m.addOption(":start-time=" + String.format(java.util.Locale.US, "%.1f", startAt))
            mp.media = m
            m.release()
            mp.play()
        } catch (e: Exception) {
            Log.e(e); fail("Det gick inte att starta uppspelningen.")
        }
    }

    fun stop() {
        saveProgress(true)
        cdJob?.cancel(); countdown = 0
        watchdog?.cancel()
        subJobs.forEach { it.cancel() }; subJobs.clear()
        req = null
        try { _mp?.stop() } catch (e: Exception) { Log.e(e) }
        setMsg(Msg.None, "")
    }

    fun togglePause() {
        val r = req ?: return
        if (msg == Msg.Error) { retry(); return }
        if (mp.isPlaying) mp.pause() else { mp.play(); paused = false }
        if (!r.live) showOsd(if (mp.isPlaying) "Paus" else "Spelar")
    }

    /** När man senast spolade – spelaren visar då tidslinjen längst ner i några sekunder. */
    var seekAt by mutableLongStateOf(0L); private set
    /** Hur långt man hoppat i den pågående spolningen (t.ex. +90 s när man håller inne höger). */
    var seekTotal by mutableIntStateOf(0); private set
    private var seekBase = -1L

    /** Tiden att visa: under spolning målet (VLC hinner inte rapportera ny tid direkt), annars aktuell tid. */
    val displayTime: Long get() = if (System.currentTimeMillis() - seekAt < 1500 && seekBase >= 0) seekBase else timeMs

    fun seek(sec: Int) {
        val r = req ?: return
        if (r.live) return
        val len = mp.length
        val now = System.currentTimeMillis()
        val chained = now - seekAt < 1500 && seekBase >= 0
        var t = ((if (chained) seekBase else mp.time) + sec * 1000L).coerceAtLeast(0)
        if (len > 0) t = t.coerceAtMost(len - 2000)
        seekTotal = if (chained) seekTotal + sec else sec
        seekBase = t; seekAt = now
        mp.setTime(t)
        timeMs = t
    }

    fun seekTo(fraction: Float) {
        val len = mp.length
        if (len > 0) { val t = (len * fraction).toLong(); mp.setTime(t); timeMs = t }
    }

    fun retry() {
        val r = req ?: return
        retries = 0
        setMsg(Msg.Loading, "Laddar…")
        start(if (r.live) 0.0 else timeMs / 1000.0)
    }

    private fun onPlaying() {
        if (req == null) return
        started = true
        paused = false
        startedAt = System.currentTimeMillis()
        if (msg == Msg.Loading || msg == Msg.Info) setMsg(Msg.None, "")
        // Undertextspåren (text-TV/DVB) dyker ofta upp en stund efter bilden – kolla flera gånger.
        listOf(300L, 1500L, 4000L, 9000L).forEach { scheduleSubs(it) }
        if (req?.live == true) measureSize(0)
    }

    private fun onBuffering(cache: Float) {
        buffering = cache
        if (req == null) return
        if (cache < 100f) {
            if (msg == Msg.None || msg == Msg.Info || msg == Msg.Loading)
                setMsg(if (started) Msg.Info else Msg.Loading, (if (started) "Buffrar… " else "Laddar… ") + cache.toInt() + " %" + netInfo())
        } else if (msg == Msg.Info || (started && msg == Msg.Loading)) setMsg(Msg.None, "")
    }

    /** " · nätet 12 Mbit/s, filmen behöver 25" – visar om nätet hänger med (bara via StreamProxy). */
    private fun netInfo(): String {
        if (!proxied) return ""
        val speed = StreamProxy.speedBps
        if (speed <= 0) return ""
        val need = neededBps(StreamProxy.totalBytes, lengthMs)
        return " · nätet ${speed / 1_000_000} Mbit/s" + (if (need > 0) ", filmen behöver ${(need + 999_999) / 1_000_000}" else "") +
            " (${StreamProxy.activeWorkers} anslutn.)"
    }

    private fun onEndOrError(error: Boolean) {
        val r = req ?: return
        if (r.live) {
            if (!started && tryNextSource()) return
            if (!started && tryNextUa()) return
            reconnect(); return
        }
        // Nätet föll bort mitt i: VLC ser det som slut/fel när bufferten tagit slut. Fortsätt där vi var i stället.
        if (resumeVod()) return
        // Gick inte att starta via flera anslutningar: försök en gång direkt mot servern, som före StreamProxy.
        if (error && tryDirect()) return
        if (!started && tryNextUa()) return
        if (error) { fail("Det gick inte att spela upp. Filen kan saknas på servern just nu."); return }
        saveProgress(true, ended = true)
        onEnded?.invoke(r)
        if (r.next != null && Store.settings.autoNext) startCountdown(r.next) else setMsg(Msg.Finished, "Slut.")
    }

    /** Filmen startade inte via StreamProxy: starta om den direkt mot servern (en gång per film). */
    private fun tryDirect(): Boolean {
        val r = req ?: return false
        if (r.live || started || !proxied || directOnly) return false
        Log.i("Strömmen: start via StreamProxy misslyckades, provar direkt")
        directOnly = true; reconnecting = true
        scope.launch { delay(300); if (req === r) start(r.startAt) else reconnecting = false }
        return true
    }

    /** Återupptar film/serie från senaste tid om den bröts långt före slutet. Väntar längre för varje försök (≈ 40 s totalt). */
    private fun resumeVod(): Boolean {
        val r = req ?: return false
        if (r.live) return false
        if (reconnecting) return true // fel + slut kommer ofta i par: ett försök räcker
        // VLC kan rapportera tid 0 innan ett nytt försök hunnit spola fram, så minns var vi skulle fortsätta.
        val at = maxOf(timeMs, vodResumeAt); val len = lengthMs
        if (!shouldResumeVod(at, len, vodResumes)) return false
        vodResumes++; vodResumeAt = at
        reconnecting = true
        setMsg(Msg.Loading, "Nätet bröts – återansluter…")
        scope.launch {
            delay(VOD_RESUME_DELAYS[vodResumes - 1])
            if (req === r) start(at / 1000.0) else reconnecting = false
        }
        return true
    }

    private fun startCountdown(next: () -> Unit) {
        cdJob?.cancel()
        cdJob = scope.launch {
            for (n in 8 downTo 1) { countdown = n; setMsg(Msg.Countdown, "Nästa avsnitt startar om $n s"); delay(1000) }
            countdown = 0; setMsg(Msg.None, ""); next()
        }
    }

    fun cancelCountdown() { cdJob?.cancel(); countdown = 0; setMsg(Msg.Finished, "Slut.") }
    fun playNextNow() { val n = req?.next ?: return; cdJob?.cancel(); countdown = 0; n() }

    // ---------- Reservkällor och återanslutning ----------
    private fun tryNextSource(): Boolean {
        val r = req ?: return false
        if (!r.live) return false
        if (System.currentTimeMillis() - lastSwitch < 2000) return true // fel + slut kommer ofta i par
        if (srcIdx + 1 >= r.urls.size) return false
        lastSwitch = System.currentTimeMillis()
        statFor(srcIdx)?.let { st ->
            st.fails = (if (System.currentTimeMillis() - st.at < 3 * 86_400_000L) st.fails else 0) + 1
            st.at = System.currentTimeMillis()
            Store.touch()
        }
        srcIdx++
        showOsd("Bytte till reservkälla")
        setMsg(Msg.Loading, "Byter till reservkälla…")
        start(0.0)
        return true
    }

    private fun reconnect() {
        val r = req ?: return
        if (reconnecting) return
        retries++
        if (r.live && retries >= 3 && tryNextSource()) { retries = 0; return }
        if (retries > 8) {
            fail("Strömmen bröts flera gånger i rad. Kanalen kan vara nere just nu.")
            try { mp.stop() } catch (_: Exception) {}
            return
        }
        reconnecting = true
        setMsg(Msg.Loading, if (started) "Återansluter…" else "Försöker igen…")
        started = false
        scope.launch {
            delay(if (retries <= 2) 800 else 2000)
            if (req === r) start(0.0) else reconnecting = false
        }
    }

    private fun startWatchdog() {
        watchdog?.cancel()
        watchdog = scope.launch {
            while (isActive) {
                delay(3000)
                val r = req ?: continue
                if (!started) {
                    val limit = if (r.live && srcIdx + 1 < r.urls.size) 12_000 else 25_000
                    if (System.currentTimeMillis() - playStart > limit && msg != Msg.Error) {
                        if (r.live) { if (!tryNextSource()) reconnect() }
                        else if (!resumeVod() && !tryDirect() && !tryNextUa()) fail("Det tar ovanligt lång tid att starta. Servern kan vara överbelastad.")
                    }
                    continue
                }
                checkDecoding()
                if (!r.live) { if (System.currentTimeMillis() - startedAt > 60_000) { vodResumes = 0; vodResumeAt = 0 }; continue }
                // Fryst bild i 15 s: anslut om.
                if (mp.isPlaying) {
                    val t = mp.time
                    if (t > 0 && t == lastTime) { if (++stall >= 5) { stall = 0; reconnect() } } else { stall = 0; lastTime = t }
                    if (System.currentTimeMillis() - startedAt > 30_000) retries = 0
                }
            }
        }
    }

    /** Ljudet går men inga nya bilder visas i ~9 s: TV:n hinner inte avkoda videon. */
    private fun checkDecoding() {
        if (decodeIssue != null || !mp.isPlaying) return
        val st = try { mp.media?.stats } catch (_: Exception) { null } ?: return
        val shown = st.displayedPictures; val audio = st.decodedAudio
        if (lastShown >= 0 && shown <= lastShown + 1 && audio > lastAudio) {
            if (++frozen >= 3) decodeIssue = describeDecode()
        } else frozen = 0
        lastShown = shown; lastAudio = audio
    }

    private fun describeDecode(): String {
        val v = try { mp.currentVideoTrack } catch (_: Exception) { null }
        val h = v?.height ?: 0; val w = v?.width ?: 0
        val codec = (v?.codec ?: "").trim()
        val q = if (h >= 2000) "4K" else if (h > 0) "${h}p" else "videon"
        val mime = Decode.mimeOf(codec)
        val ok = mime != null && w > 0 && Decode.supports(mime, w, h)
        return if (!ok && mime != null) "TV:n saknar stöd för att visa $q i formatet ${codec.uppercase()}. Ljudet hinner med men bilden gör det inte."
        else "Bilden hänger inte med – TV:n hinner inte avkoda $q (${codec.uppercase().ifBlank { "okänt format" }})."
    }

    /** Starta om på samma ställe och tvinga TV:ns inbyggda videoavkodare. */
    fun retryForceHw() {
        val r = req ?: return
        forceHw = true; decodeIssue = null
        val t = mp.time
        start(if (t > 0) t / 1000.0 else r.startAt)
    }

    fun ignoreDecodeIssue() { decodeIssue = "" }

    private fun statFor(idx: Int): SrcStat? {
        val id = req?.streamIds?.getOrNull(idx) ?: return null
        return Store.state.srcStats.getOrPut(id.toString()) { SrcStat() }
    }

    /** Läser av verklig upplösning så att appen lär sig vilken källa som faktiskt är bäst. */
    private fun measureSize(tries: Int) {
        val r = req; val idx = srcIdx
        scope.launch {
            delay(3000)
            if (req !== r || srcIdx != idx) return@launch
            val v = try { mp.currentVideoTrack } catch (_: Exception) { null }
            if (v != null && v.height > 0) {
                statFor(idx)?.let { st -> st.h = v.height; if (st.fails > 0) st.fails--; Store.touch() }
            } else if (tries < 3) measureSize(tries + 1)
        }
    }

    // ---------- Fortsätt titta ----------
    private fun tickProgress() {
        if (System.currentTimeMillis() - lastProgress > 5000) { lastProgress = System.currentTimeMillis(); saveProgress(false) }
    }

    private fun saveProgress(force: Boolean, ended: Boolean = false) {
        val r = req ?: return
        if (r.kind == "live" || r.rkey.isEmpty()) return
        val d = (if (lengthMs > 0) lengthMs else mp.length).toDouble() / 1000.0
        val t = if (ended) d else timeMs / 1000.0
        if (d <= 0 || t <= 0) return
        if (force || !paused) onProgress?.invoke(r, t, d)
    }

    // ---------- Undertexter ----------
    private val aliases = mapOf(
        "sv" to listOf("sv", "swe", "sve", "swedish", "svenska", "svensk"),
        "en" to listOf("en", "eng", "english", "engelska"),
        "no" to listOf("no", "nor", "nob", "nno", "norwegian", "norsk", "norska"),
        "da" to listOf("da", "dan", "danish", "dansk", "danska"),
        "fi" to listOf("fi", "fin", "finnish", "suomi", "finska"),
        "de" to listOf("de", "ger", "deu", "german", "deutsch", "tyska"),
        "fr" to listOf("fr", "fre", "fra", "french", "franska"),
        "es" to listOf("es", "spa", "spanish", "spanska", "español"),
    )
    private fun aliasesFor(code: String) = aliases[code.lowercase()] ?: aliases.values.firstOrNull { code.lowercase() in it } ?: listOf(code.lowercase())
    private val wordSplit = Regex("[^\\p{L}]+")
    private fun matches(text: String, al: List<String>) = text.lowercase().split(wordSplit).any { it.isNotEmpty() && it in al }

    fun subTracks(): List<Track> {
        val info = HashMap<Int, String>()
        try {
            val m = mp.media
            if (m != null) for (i in 0 until m.trackCount) {
                val t = m.getTrack(i) ?: continue
                if (t.type == IMedia.Track.Type.Text) info[t.id] = "${t.language ?: ""} ${t.description ?: ""}"
            }
        } catch (e: Exception) { Log.e(e) }
        return (mp.spuTracks ?: emptyArray()).filter { it.id >= 0 }.map { Track(it.id, it.name ?: "Spår ${it.id}", info[it.id] ?: "") }
    }

    fun audioTracks(): List<Track> = (mp.audioTracks ?: emptyArray()).filter { it.id >= 0 }.map { Track(it.id, it.name ?: "Spår ${it.id}", "") }
    val currentSpu get() = try { mp.spuTrack } catch (_: Exception) { -1 }
    val currentAudio get() = try { mp.audioTrack } catch (_: Exception) { -1 }

    private fun isPlainTeletext(t: Track): Boolean {
        val s = (t.name + " " + t.info).lowercase()
        return "teletext" in s && "sub" !in s && "undertext" !in s
    }

    private fun scheduleSubs(ms: Long) {
        val r = req
        subJobs += scope.launch { delay(ms); if (req === r) applySubs() }
    }

    /** Väljer undertext automatiskt på ditt språk – samma beteende som på TV:n. */
    private fun applySubs() {
        val r = req ?: return
        if (userSub) return
        val tracks = subTracks()
        if (tracks.isEmpty()) return
        // Live-TV (och "från början"): ingen automatisk text-TV-text – bara om man själv väljer den.
        if (r.live || r.timeshift) { if (currentSpu >= 0) mp.setSpuTrack(-1); return }
        val pref = Store.d.subPref[r.subKey]
        val s = Store.settings
        if (pref == "off" || (pref == null && s.subMode == "off")) { if (currentSpu >= 0) mp.setSpuTrack(-1); return }
        val order = listOfNotNull(pref) + s.subLangs.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val usable = tracks.filter { !isPlainTeletext(it) }
        for (code in order) {
            val al = aliasesFor(code)
            val hit = usable.firstOrNull { matches(it.name + " " + it.info, al) }
            if (hit != null) { if (currentSpu != hit.id) mp.setSpuTrack(hit.id); return }
        }
    }

    fun chooseSub(t: Track?) {
        val r = req ?: return
        userSub = true
        mp.setSpuTrack(t?.id ?: -1)
        val pref = if (t == null) "off" else aliases.entries.firstOrNull { matches(t.name + " " + t.info, it.value) }?.key
        // På live-TV gäller valet bara just nu, det sparas inte.
        if (!r.live && !r.timeshift) Store.edit {
            if (pref == null) { Store.d.subPref.remove(r.subKey) } else { Store.d.subPref[r.subKey] = pref }
        }
        showOsd(if (t == null) "Undertexter av" else "Undertext: ${t.name}")
    }

    fun chooseAudio(t: Track) { mp.setAudioTrack(t.id); showOsd("Ljud: ${t.name}") }

    /** Undertextens förskjutning i sekunder (visas i menyn). */
    var subDelaySec by mutableFloatStateOf(0f); private set

    fun subDelay(delta: Double, reset: Boolean = false) {
        if (req == null) return
        val nv = if (reset) 0L else mp.spuDelay + (delta * 1_000_000).toLong()
        mp.setSpuDelay(nv)
        subDelaySec = (nv / 1_000_000.0).toFloat()
        showOsd(if (nv == 0L) "Undertext: ingen förskjutning" else "Undertext " + (if (nv > 0) "+" else "−") + String.format("%.1f", kotlin.math.abs(nv / 1_000_000.0)).replace('.', ',') + " s")
    }

    // ---------- Hjälp ----------
    private fun setMsg(m: Msg, t: String) { msg = m; msgText = t }

    /** Visar felet och lägger sedan till vad servern faktiskt svarar (felsökning, utan inloggningsuppgifter). */
    private fun fail(t: String) {
        setMsg(Msg.Error, t)
        val r = req ?: return
        val src = r.urls.getOrNull(srcIdx) ?: r.urls.firstOrNull() ?: return
        scope.launch {
            val d = try { PlayDiag.describe(src) } catch (e: Exception) { e.javaClass.simpleName }
            Log.i("Felsökning: $d")
            if (req === r && msg == Msg.Error && msgText == t) msgText = "$t\n$d"
        }
    }

    fun showOsd(t: String) {
        osd = t
        osdJob?.cancel()
        osdJob = scope.launch { delay(1800); osd = null }
    }

    fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val x = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, x) else String.format("%d:%02d", m, x)
    }
}


/** Vad TV:ns inbyggda videoavkodare klarar (via Android MediaCodecList). */
object Decode {
    fun mimeOf(codec: String): String? = when (codec.lowercase().trim()) {
        "hevc", "h265", "hev1", "hvc1", "x265" -> "video/hevc"
        "h264", "avc1", "avc", "x264" -> "video/avc"
        "vp9", "vp09" -> "video/x-vnd.on2.vp9"
        "av01", "av1" -> "video/av01"
        "mpgv", "mp2v" -> "video/mpeg2"
        else -> null
    }

    fun supports(mime: String, w: Int, h: Int): Boolean = try {
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
            !ci.isEncoder && ci.supportedTypes.any { it.equals(mime, true) } &&
                (ci.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(w, h) ?: false)
        }
    } catch (_: Exception) { true }

    /** Kort text till Inställningar: klarar TV:n 4K i HEVC? */
    fun summary(): String {
        fun yn(b: Boolean) = if (b) "ja" else "nej"
        return "4K HEVC: " + yn(supports("video/hevc", 3840, 2160)) + " · 4K H.264: " + yn(supports("video/avc", 3840, 2160)) +
            " · 4K AV1: " + yn(supports("video/av01", 3840, 2160))
    }
}


/** "Track 4 - [Swedish]" -> "Svenska". Okända namn visas som de är, utan "Track N -". */
fun niceTrackName(raw: String): String {
    val lang = Regex("\\[([^\\]]+)]").find(raw)?.groupValues?.get(1) ?: raw.substringAfter(" - ", raw)
    val map = mapOf("swedish" to "Svenska", "danish" to "Danska", "finnish" to "Finska", "norwegian" to "Norska", "english" to "Engelska",
        "german" to "Tyska", "french" to "Franska", "spanish" to "Spanska", "italian" to "Italienska", "dutch" to "Nederländska",
        "polish" to "Polska", "arabic" to "Arabiska", "turkish" to "Turkiska", "russian" to "Ryska", "icelandic" to "Isländska")
    val key = lang.lowercase().trim()
    val name = map.entries.firstOrNull { key.startsWith(it.key) }?.value ?: lang.replace(Regex("^Track \\d+\\s*-?\\s*", RegexOption.IGNORE_CASE), "").trim()
    val extra = Regex("(?i)\\b(sdh|forced|commentary|5\\.1|7\\.1|stereo|ac3|eac3|dts)\\b").findAll(raw).map { it.value.uppercase() }.distinct().joinToString(" ")
    return (name.ifBlank { raw } + if (extra.isNotBlank()) " · $extra" else "")
}
